package com.example.engine

data class CandidateItem(
    val text: String,
    val matchedInput: String = "",
    val isAutoFixed: Boolean = false,
    val fixHint: String? = null,
    val isCustomShortcut: Boolean = false,
    val isPrediction: Boolean = false,
    val score: Float = 0f,
)

data class TypingPreferences(
    val fuzzyPinyin: Boolean = true,
    val neighborTypoFix: Boolean = true,
    val smartSpace: Boolean = true,
    val hapticFeedback: Boolean = true,
    val keyPopup: Boolean = true,
    val showNumberRow: Boolean = false,
    val keyHeightScale: Float = 1.0f, // 0.88f..1.18f
)

/**
 * Core deterministic on-device engine shared by both the in-app Compose Typing Lab
 * and the real Android system InputMethodService.
 *
 * Key guarantee: valid standard Mandarin Pinyin syllables (e.g. "mao", "xiao", "gou")
 * ALWAYS return their real Chinese characters first and NEVER trigger false-positive
 * fat-finger typo warnings.
 */
object SmartTypingEngine {

    private fun normalizeFuzzy(s: String): String {
        return s.lowercase()
            .replace("zh", "z")
            .replace("ch", "c")
            .replace("sh", "s")
            .replace("ing", "in")
            .replace("eng", "en")
            .replace("ang", "an")
            .replace("l", "n")
            .replace("f", "h")
    }

    /**
     * Suggest Chinese Pinyin candidates (supports 26-key letters and 9-key T9 digits).
     */
    fun getChineseCandidates(
        rawBuffer: String,
        customShortcuts: Map<String, String>,
        prefs: TypingPreferences,
        isT9: Boolean = false,
        maxResults: Int = 18,
    ): List<CandidateItem> {
        val raw = rawBuffer.trim().lowercase()
        if (raw.isEmpty()) return emptyList()

        val results = mutableListOf<CandidateItem>()
        val seenTexts = HashSet<String>()

        fun addCandidate(item: CandidateItem) {
            if (seenTexts.add(item.text)) {
                results.add(item)
            }
        }

        // 1. Custom shortcuts take highest priority
        customShortcuts.forEach { (shortcut, expansion) ->
            val sc = shortcut.lowercase()
            if (sc == raw) {
                addCandidate(
                    CandidateItem(
                        text = expansion,
                        matchedInput = shortcut,
                        isCustomShortcut = true,
                        fixHint = "短语",
                        score = -10f,
                    ),
                )
            } else if (isT9 && QwertyAdjacency.toT9Digits(sc) == raw) {
                addCandidate(
                    CandidateItem(
                        text = expansion,
                        matchedInput = shortcut,
                        isCustomShortcut = true,
                        fixHint = "短语",
                        score = -8f,
                    ),
                )
            } else if (sc.startsWith(raw) && raw.length >= 2) {
                addCandidate(
                    CandidateItem(
                        text = expansion,
                        matchedInput = shortcut,
                        isCustomShortcut = true,
                        fixHint = shortcut,
                        score = -2f,
                    ),
                )
            }
        }

        // 2. T9 9-key numeric matching
        if (isT9 && raw.all { it in '2'..'9' }) {
            for (entry in PinyinLexicon.entries) {
                val baseScore = when {
                    entry.t9 == raw -> 0f
                    entry.t9.startsWith(raw) && raw.length >= 2 -> 0.9f + (entry.t9.length - raw.length) * 0.18f
                    else -> continue
                }
                entry.words.take(4).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = entry.pinyin,
                            score = baseScore + idx * 0.08f,
                        ),
                    )
                }
            }
            return results.sortedBy { it.score }.take(maxResults)
        }

        // 3. Exact Pinyin match — absolute priority, zero fake typo warnings!
        val exactWords = PinyinLexicon.exactMap[raw]
        val hasExactMatch = !exactWords.isNullOrEmpty()
        if (hasExactMatch) {
            exactWords.forEachIndexed { idx, w ->
                addCandidate(
                    CandidateItem(
                        text = w,
                        matchedInput = raw,
                        isAutoFixed = false,
                        score = idx * 0.05f,
                    ),
                )
            }
            // Add clean multi-character prefix completions (e.g. "mao" -> "猫咪", "毛衣", "帽子")
            for (entry in PinyinLexicon.entries) {
                val py = entry.pinyin
                if (py != raw && py.startsWith(raw) && raw.length >= 2 && py.length <= raw.length + 5) {
                    val penalty = 0.55f + (py.length - raw.length) * 0.12f
                    entry.words.take(2).forEachIndexed { idx, w ->
                        if (w.length >= 2) {
                            addCandidate(
                                CandidateItem(
                                    text = w,
                                    matchedInput = py,
                                    isAutoFixed = false,
                                    score = penalty + idx * 0.08f,
                                ),
                            )
                        }
                    }
                }
            }
            // Keep raw English buffer at very end in case user meant Latin letters
            addCandidate(CandidateItem(text = rawBuffer, matchedInput = rawBuffer, score = 99f))
            return results.sortedBy { it.score }.take(maxResults)
        }

        val normalizedRawFuzzy = if (prefs.fuzzyPinyin) normalizeFuzzy(raw) else raw
        val isValidPrefix = PinyinLexicon.entries.any { it.pinyin.startsWith(raw) } ||
            FullPinyinSyllables.map.keys.any { it.startsWith(raw) }

        // 4. Multi-syllable exact segmentation (e.g. "xiaomaohenkeai" -> "小猫很可爱")
        if (raw.length >= 4) {
            val exactSegmented = greedySegment(raw, prefs, allowTypo = false)
            if (exactSegmented != null && exactSegmented.text.length >= 2 && !exactSegmented.hadFix) {
                addCandidate(
                    CandidateItem(
                        text = exactSegmented.text,
                        matchedInput = exactSegmented.pinyinDisplay,
                        isAutoFixed = false,
                        score = 0.12f,
                    ),
                )
            }
        }

        // 5. Shorthand initials, prefix completions, and real typo recovery ONLY when not a valid prefix
        for (entry in PinyinLexicon.entries) {
            val py = entry.pinyin

            // Shorthand initials (e.g., "xm" -> "小猫", "jt" -> "今天", "srf" -> "输入法")
            if (raw.length >= 2 && entry.initials == raw) {
                entry.words.take(2).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = py,
                            fixHint = "简拼",
                            score = 0.25f + idx * 0.1f,
                        ),
                    )
                }
                continue
            }

            // Prefix completions (e.g. "xia" -> "xiao" / "xiaomao" / "xiexie")
            if (py.startsWith(raw) && raw.length >= 1 && py.length <= raw.length + 4) {
                val penalty = 0.52f + (py.length - raw.length) * 0.14f
                entry.words.take(2).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = py,
                            score = penalty + idx * 0.1f,
                        ),
                    )
                }
                continue
            }

            // Do NOT fire fuzzy/typo correction while user is still mid-way typing a valid Pinyin prefix!
            if (isValidPrefix) continue

            // Fuzzy Pinyin match (only for length >= 3 and non-prefix buffers like "zinen" -> "智能")
            if (prefs.fuzzyPinyin && raw.length >= 3 && normalizeFuzzy(py) == normalizedRawFuzzy) {
                entry.words.take(2).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = py,
                            isAutoFixed = true,
                            fixHint = "模糊音 · $py",
                            score = 0.42f + idx * 0.1f,
                        ),
                    )
                }
                continue
            }

            // Real typo correction (ONLY runs when raw is neither valid Pinyin nor a valid prefix)
            if (prefs.neighborTypoFix && raw.length >= 3 && py.length >= 3) {
                val maxAllowed = when {
                    raw.length <= 4 -> 1.15f
                    raw.length <= 7 -> 1.75f
                    else -> 2.35f
                }
                val dist = QwertyAdjacency.weightedDistance(raw, py, maxAllowed)
                if (dist < maxAllowed) {
                    val doubleTap = hasDoubleTap(raw, py)
                    val transposed = isTransposition(raw, py)
                    val hint = when {
                        transposed -> "颠倒 · $py"
                        doubleTap -> "去重 · $py"
                        raw.length < py.length -> "补全 · $py"
                        else -> "纠错 · $py"
                    }
                    val baseBoost = if (doubleTap || transposed) 0.28f else 0.50f
                    entry.words.take(2).forEachIndexed { idx, w ->
                        addCandidate(
                            CandidateItem(
                                text = w,
                                matchedInput = py,
                                isAutoFixed = true,
                                fixHint = hint,
                                score = baseBoost + dist * 0.65f + idx * 0.15f,
                            ),
                        )
                    }
                }
            }
        }

        // 6. Fallback fuzzy segmentation if nothing exact matched
        if (results.none { !it.isAutoFixed } && raw.length >= 4) {
            val segmented = greedySegment(raw, prefs, allowTypo = true)
            if (segmented != null && segmented.text.length >= 2) {
                addCandidate(
                    CandidateItem(
                        text = segmented.text,
                        matchedInput = segmented.pinyinDisplay,
                        isAutoFixed = segmented.hadFix,
                        fixHint = if (segmented.hadFix) "连拼纠错" else null,
                        score = if (segmented.hadFix) 1.35f else 0.22f,
                    ),
                )
            }
        }

        // Offer raw Latin buffer as final choice
        addCandidate(CandidateItem(text = rawBuffer, matchedInput = rawBuffer, score = 99f))

        return results.sortedBy { it.score }.take(maxResults)
    }

    /**
     * Suggest English completions & fast-typing spellcheck fixes.
     */
    fun getEnglishCandidates(
        currentWord: String,
        customShortcuts: Map<String, String>,
        prefs: TypingPreferences,
        maxResults: Int = 10,
    ): List<CandidateItem> {
        val raw = currentWord.trim()
        if (raw.isEmpty()) return emptyList()
        val lower = raw.lowercase()
        val preserveCap = raw.first().isUpperCase()

        fun matchCase(word: String): String =
            if (preserveCap && word.isNotEmpty()) word.replaceFirstChar { it.uppercaseChar() } else word

        val results = mutableListOf<CandidateItem>()
        val seen = HashSet<String>()

        fun addCandidate(item: CandidateItem) {
            if (seen.add(item.text)) results.add(item)
        }

        customShortcuts[lower]?.let {
            addCandidate(
                CandidateItem(
                    text = it,
                    matchedInput = lower,
                    isCustomShortcut = true,
                    fixHint = "短语",
                    score = -10f,
                ),
            )
        }

        val exactExists = PinyinLexicon.englishWords.any { it.lowercase() == lower }
        if (exactExists) {
            addCandidate(CandidateItem(text = raw, matchedInput = lower, score = 0.05f))
        }

        for (word in PinyinLexicon.englishWords) {
            val lw = word.lowercase()
            if (lw == lower) continue
            if (lw.startsWith(lower) && lower.length >= 2) {
                addCandidate(
                    CandidateItem(
                        text = matchCase(word),
                        matchedInput = lw,
                        score = 0.35f + (lw.length - lower.length) * 0.08f,
                    ),
                )
            } else if (!exactExists && prefs.neighborTypoFix && lower.length >= 2 && lw.length >= 2) {
                val maxAllowed = if (lower.length <= 4) 1.15f else 1.9f
                val dist = QwertyAdjacency.weightedDistance(lower, lw, maxAllowed)
                if (dist < maxAllowed) {
                    val hint = if (isTransposition(lower, lw)) "颠倒 · $lw" else "拼写 · $lw"
                    addCandidate(
                        CandidateItem(
                            text = matchCase(word),
                            matchedInput = lw,
                            isAutoFixed = true,
                            fixHint = hint,
                            score = 0.22f + dist * 0.65f,
                        ),
                    )
                }
            }
        }

        if (!exactExists) {
            addCandidate(CandidateItem(text = raw, matchedInput = lower, score = 2.4f))
        }

        return results.sortedBy { it.score }.take(maxResults)
    }

    /**
     * Local instant next-word predictions after committing a word or phrase.
     */
    fun getLocalPredictions(lastCommittedText: String, isChinese: Boolean): List<CandidateItem> {
        val text = lastCommittedText.trim()
        if (text.isEmpty()) return emptyList()

        val suggestions = if (isChinese) {
            val match = PinyinLexicon.nextWordMap.entries
                .sortedByDescending { it.key.length }
                .firstOrNull { text.endsWith(it.key) }
            match?.value ?: emptyList()
        } else {
            val lastWord = text.split(Regex("\\s+")).lastOrNull()?.lowercase().orEmpty()
            PinyinLexicon.englishNextWord[lastWord] ?: emptyList()
        }

        return suggestions.mapIndexed { idx, s ->
            CandidateItem(
                text = s,
                isPrediction = true,
                score = idx.toFloat(),
            )
        }
    }

    private data class SegmentedResult(val text: String, val pinyinDisplay: String, val hadFix: Boolean)

    private fun greedySegment(raw: String, prefs: TypingPreferences, allowTypo: Boolean): SegmentedResult? {
        val outWords = StringBuilder()
        val outPy = mutableListOf<String>()
        var idx = 0
        var hadFix = false
        val maxKeyLen = 10

        while (idx < raw.length) {
            var matched = false
            val endMax = minOf(raw.length, idx + maxKeyLen)
            for (end in endMax downTo idx + 1) {
                val slice = raw.substring(idx, end)
                val exact = PinyinLexicon.exactMap[slice]?.firstOrNull()
                if (exact != null) {
                    outWords.append(exact)
                    outPy.add(slice)
                    idx = end
                    matched = true
                    break
                }
                if (allowTypo && prefs.fuzzyPinyin && slice.length >= 2) {
                    val norm = normalizeFuzzy(slice)
                    val fuzzy = PinyinLexicon.entries.firstOrNull {
                        it.pinyin.length in (slice.length - 1)..(slice.length + 1) &&
                            normalizeFuzzy(it.pinyin) == norm
                    }
                    if (fuzzy != null) {
                        outWords.append(fuzzy.words.first())
                        outPy.add(fuzzy.pinyin)
                        idx = end
                        hadFix = true
                        matched = true
                        break
                    }
                }
            }
            if (!matched) {
                if (allowTypo && prefs.neighborTypoFix && raw.length - idx >= 3) {
                    val chunkEnd = minOf(raw.length, idx + 4)
                    val slice = raw.substring(idx, chunkEnd)
                    val bestEntry = PinyinLexicon.entries
                        .filter { it.pinyin.length in 3..5 }
                        .map { it to QwertyAdjacency.weightedDistance(slice, it.pinyin, 1.0f) }
                        .minByOrNull { it.second }
                    if (bestEntry != null && bestEntry.second <= 0.95f) {
                        outWords.append(bestEntry.first.words.first())
                        outPy.add(bestEntry.first.pinyin)
                        idx = chunkEnd
                        hadFix = true
                        continue
                    }
                }
                return null
            }
        }
        return if (outWords.isNotEmpty()) {
            SegmentedResult(outWords.toString(), outPy.joinToString("'"), hadFix)
        } else null
    }

    private fun isTransposition(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        val diffs = a.indices.filter { a[it] != b[it] }
        return diffs.size == 2 && diffs[1] == diffs[0] + 1 &&
            a[diffs[0]] == b[diffs[1]] && a[diffs[1]] == b[diffs[0]]
    }

    private fun hasDoubleTap(input: String, target: String): Boolean {
        if (input.length <= target.length) return false
        val dedup = buildString {
            for (c in input) {
                if (isEmpty() || last() != c) append(c)
            }
        }
        return dedup == target || QwertyAdjacency.weightedDistance(dedup, target, 0.5f) < 0.45f
    }
}

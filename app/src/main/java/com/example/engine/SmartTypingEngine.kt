package com.example.engine

data class CandidateItem(
    val text: String,
    val matchedInput: String = "",
    val isAutoFixed: Boolean = false,
    val fixHint: String? = null,
    val isCustomShortcut: Boolean = false,
    val isPrediction: Boolean = false,
    val score: Float = 0f,
    /**
     * Number of characters consumed from rawBuffer when selected.
     * 0 or >= rawBuffer.length means consume the entire composing buffer.
     * 1 until rawBuffer.length means keep the remaining suffix in composingBuffer
     * so users can pick phrases or single characters step by step.
     */
    val consumedLength: Int = 0,
    val isBuzzword: Boolean = false,
)

data class TypingPreferences(
    val fuzzyPinyin: Boolean = true,
    val neighborTypoFix: Boolean = true,
    val smartSpace: Boolean = true,
    val hapticFeedback: Boolean = true,
    val keyPopup: Boolean = true,
    val showNumberRow: Boolean = false,
    val keyHeightScale: Float = 1.0f, // 0.85f..1.30f (base 50dp, letter 53dp)
    val keyWidthScale: Float = 1.12f, // 0.90f..1.30f; redistributes row width toward typing keys
    val keySpacingScale: Float = 1.0f, // 0.60f..1.60f
)

/**
 * Core deterministic on-device engine used by the real Android system InputMethodService.
 * The in-app Compose Typing Lab is a temporary test surface, not a second keyboard product.
 *
 * Uses top-K dynamic programming (Viterbi) Pinyin segmentation over ~415 standard Mandarin
 * syllables + multi-character phrases, with step-by-step partial prefix selection (`consumedLength`),
 * apostrophe disambiguation (`xi'an`), and zero false-positive typo warnings on valid Pinyin.
 */
object SmartTypingEngine {

    private val allSyllables: Set<String> by lazy { FullPinyinSyllables.map.keys }

    /**
     * Maps "<firstFullSyllable><secondSyllableInitial>" -> matching 2+ char phrase words
     * (e.g. "nany" -> ["难用"], "haoy" -> ["好用"], "henn" -> ["很难"]) for natural mixed typing.
     */
    private val phraseBySyllablePlusInitial: Map<String, List<String>> by lazy {
        val map = linkedMapOf<String, MutableList<String>>()
        for ((py, words) in PinyinLexicon.phraseMap) {
            val primaryWord = words.firstOrNull() ?: continue
            if (primaryWord.length != 2) continue
            val firstMatch = FullPinyinSyllables.allSyllablesSorted.firstOrNull { py.startsWith(it) }
                ?: continue
            val rest = py.substring(firstMatch.length)
            if (rest.length < 2 || !FullPinyinSyllables.map.containsKey(rest)) continue
            val mixedKey = firstMatch + rest[0]
            val list = map.getOrPut(mixedKey) { mutableListOf() }
            for (w in words) {
                if (w.length == 2 && w !in list) list.add(w)
            }
        }
        map.mapValues { (_, v) -> v.toList() }
    }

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
     * Resolves normalized Pinyin/input keys to record user selection frequency under.
     */
    fun resolveFrequencyKeys(rawBuffer: String, candidate: CandidateItem): List<String> {
        val raw = rawBuffer.trim().lowercase()
        if (raw.isEmpty() || candidate.isPrediction || candidate.score >= 90f) return emptyList()
        val consumed = candidate.consumedLength
        val portionRaw = if (consumed in 1 until raw.length) raw.substring(0, consumed) else raw
        if (portionRaw.contains('\'') && PinyinLexicon.apostrophePhraseMap.containsKey(portionRaw)) {
            return listOf(portionRaw)
        }
        val cleanPortion = portionRaw.replace("'", "")
        val cleanMatched = candidate.matchedInput.trim().lowercase().replace("'", "")
        return buildList {
            if (cleanPortion.isNotEmpty() && cleanPortion.all { it in 'a'..'z' }) {
                add(cleanPortion)
            }
            if (cleanMatched.isNotEmpty() && cleanMatched.all { it in 'a'..'z' }) {
                add(cleanMatched)
            }
        }.distinct()
    }

    /**
     * Suggest Chinese Pinyin candidates (supports 26-key letters, apostrophe `'`, and 9-key T9 digits).
     */
    fun getChineseCandidates(
        rawBuffer: String,
        customShortcuts: Map<String, String>,
        prefs: TypingPreferences,
        isT9: Boolean = false,
        maxResults: Int = 36,
        wordFrequencies: WordFrequencyTable = emptyMap(),
        importedLexicon: ImportedLexiconIndex = ImportedLexiconIndex.EMPTY,
    ): List<CandidateItem> {
        val raw = rawBuffer.trim().lowercase()
        if (raw.isEmpty()) return emptyList()

        val results = mutableListOf<CandidateItem>()
        val bestIndexByText = HashMap<String, Int>()

        fun addCandidate(item: CandidateItem) {
            val isBuzz = !item.isCustomShortcut && (item.isBuzzword || item.text in PinyinLexicon.buzzwordSet)
            val normalizedItem = if (isBuzz != item.isBuzzword) item.copy(isBuzzword = isBuzz) else item
            val existingIdx = bestIndexByText[normalizedItem.text]
            if (existingIdx == null) {
                bestIndexByText[normalizedItem.text] = results.size
                results.add(normalizedItem)
            } else if (normalizedItem.score < results[existingIdx].score) {
                results[existingIdx] = normalizedItem
            }
        }

        // Common elongated-key typo for the crying interjection "呜呜呜".
        // Keep this narrowly scoped so ordinary Pinyin parsing is unaffected.
        if (!isT9 && raw == "wwwwwu") {
            addCandidate(
                CandidateItem(
                    text = "呜呜呜",
                    matchedInput = "wuwuwu",
                    isAutoFixed = true,
                    fixHint = "呜呜呜",
                    score = -9f,
                ),
            )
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

        // Offer one-key Chinese candidates before exact-syllable early returns.
        // Zero-initial vowels (a/e/o) also have exact syllable entries, so the
        // later fallback would otherwise never run for those keys.
        val isSingleInitialLookup = !isT9 && raw.length == 1 && raw[0] in 'a'..'z'
        if (isSingleInitialLookup) {
            val initial = raw[0]
            PinyinLexicon.singleInitialChars[initial].orEmpty().forEachIndexed { idx, ch ->
                addCandidate(
                    CandidateItem(
                        text = ch,
                        matchedInput = raw,
                        fixHint = "声母",
                        score = 0.72f + idx * 0.04f,
                    ),
                )
            }

            // Expand beyond the small hand-picked starter list: collect every
            // distinct first Chinese character found in lexicon entries whose
            // Pinyin syllable starts with this letter.
            var expandedIndex = 0
            for (entry in PinyinLexicon.entries) {
                if (!entry.pinyin.startsWith(initial)) continue
                for (word in entry.words) {
                    val firstChar = word.firstOrNull() ?: continue
                    if (firstChar !in '\u4e00'..'\u9fff') continue
                    addCandidate(
                        CandidateItem(
                            text = firstChar.toString(),
                            matchedInput = raw,
                            fixHint = "首字母",
                            score = 1.05f + expandedIndex++ * 0.0005f,
                        ),
                    )
                }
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
                val entryFreq = wordFrequencies[entry.pinyin].orEmpty()
                val prioritizedWords = (entry.words.filter { it in entryFreq } + entry.words.take(6)).distinct()
                prioritizedWords.forEachIndexed { idx, w ->
                    val isBuzz = w in PinyinLexicon.buzzwordSet
                    val buzzPenalty = if (isBuzz) 1.25f else 0f
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = entry.pinyin,
                            isBuzzword = isBuzz,
                            score = baseScore + buzzPenalty + idx * 0.06f,
                        ),
                    )
                }
                if (entry.t9 == raw && entryFreq.isNotEmpty()) {
                    entryFreq.forEach { (learnedWord, _) ->
                        if (learnedWord !in prioritizedWords) {
                            addCandidate(
                                CandidateItem(
                                    text = learnedWord,
                                    matchedInput = entry.pinyin,
                                    isBuzzword = learnedWord in PinyinLexicon.buzzwordSet,
                                    score = 0.25f,
                                ),
                            )
                        }
                    }
                }
            }
            if (importedLexicon.size > 0) {
                importedLexicon.byT9[raw].orEmpty().take(8).forEachIndexed { idx, imp ->
                    addCandidate(
                        CandidateItem(
                            text = imp.word,
                            matchedInput = imp.pinyin,
                            fixHint = imp.sourceTag,
                            score = 0.03f + idx * 0.04f,
                        ),
                    )
                }
            }
            return finalizeChineseCandidates(rawBuffer, results, wordFrequencies, isT9 = true, maxResults = if (isSingleInitialLookup || raw.contains('\'')) maxOf(maxResults, if (raw.contains('\'')) 480 else 240) else maxResults)
        }

        val dp = computeDpPaths(raw, importedLexicon)
        val fullPaths = dp[raw.length]

        // 3. Exact match (single syllable or exact lexicon phrase or apostrophe phrase or imported dict)
        val apostropheExact = if (raw.contains('\'')) PinyinLexicon.apostrophePhraseMap[raw] else null
        val exactWords = when {
            apostropheExact != null -> apostropheExact
            !raw.contains('\'') -> PinyinLexicon.exactMap[raw]
            else -> null
        }
        val compactExactKey = raw.replace("'", "")
        val importedExact = if (!raw.contains('\'') || apostropheExact == null) {
            importedLexicon.byPinyin[compactExactKey].orEmpty()
        } else emptyList()
        val hasExactMatch = !exactWords.isNullOrEmpty() || importedExact.isNotEmpty()
        if (hasExactMatch) {
            exactWords.orEmpty().forEachIndexed { idx, w ->
                val isBuzz = w in PinyinLexicon.buzzwordSet
                val buzzPenalty = if (isBuzz) 1.25f else 0f
                addCandidate(
                    CandidateItem(
                        text = w,
                        matchedInput = raw,
                        isAutoFixed = false,
                        isBuzzword = isBuzz,
                        score = buzzPenalty + idx * 0.04f,
                    ),
                )
            }

            importedExact.take(16).forEachIndexed { idx, imp ->
                val isBuzz = imp.word in PinyinLexicon.buzzwordSet
                val baseRank = if (imp.word.length == 1) 0.28f else 0.03f
                addCandidate(
                    CandidateItem(
                        text = imp.word,
                        matchedInput = imp.pinyin,
                        isAutoFixed = false,
                        fixHint = imp.sourceTag,
                        isBuzzword = isBuzz,
                        score = (if (isBuzz) 1.25f else baseRank) + idx * 0.025f,
                    ),
                )
            }

            // Multi-char prefix completions (e.g. "mao" -> "猫咪", "毛衣", "帽子")
            val compactRaw = raw.replace("'", "")
            for (entry in PinyinLexicon.entries) {
                val py = entry.pinyin
                if (py != compactRaw && py.startsWith(compactRaw) && compactRaw.length >= 2 && py.length <= compactRaw.length + 5) {
                    val penalty = 0.85f + (py.length - compactRaw.length) * 0.10f
                    entry.words.take(2).forEachIndexed { idx, w ->
                        if (w.length >= 2) {
                            val isBuzz = w in PinyinLexicon.buzzwordSet
                            addCandidate(
                                CandidateItem(
                                    text = w,
                                    matchedInput = py,
                                    isAutoFixed = false,
                                    isBuzzword = isBuzz,
                                    score = penalty + (if (isBuzz) 1.25f else 0f) + idx * 0.07f,
                                ),
                            )
                        }
                    }
                }
            }

            // Imported dictionary phrases also participate in live full-Pinyin prefix completion.
            // The prefix index avoids scanning tens of thousands of imported entries per keystroke.
            if (compactRaw.length >= 2) {
                importedLexicon.byPinyinPrefix[compactRaw].orEmpty().take(8).forEachIndexed { idx, imp ->
                    addCandidate(
                        CandidateItem(
                            text = imp.word,
                            matchedInput = imp.pinyin,
                            fixHint = imp.sourceTag,
                            score = 0.88f + (imp.pinyin.length - compactRaw.length) * 0.08f + idx * 0.025f,
                        ),
                    )
                }
            }

            // If this exact match is a multi-syllable phrase (or apostrophe phrase), also offer
            // DP alternative homophones & first-syllable characters for step-by-step selection.
            if (raw.contains('\'') || !FullPinyinSyllables.map.containsKey(raw)) {
                emitDpCandidates(raw, dp, fullPaths, baseOffset = 0.55f, importedLexicon = importedLexicon, addCandidate = ::addCandidate)
            }

            addCandidate(CandidateItem(text = rawBuffer, matchedInput = rawBuffer, score = 99f))
            return finalizeChineseCandidates(rawBuffer, results, wordFrequencies, isT9 = false, maxResults = if (isSingleInitialLookup || raw.contains('\'')) maxOf(maxResults, if (raw.contains('\'')) 480 else 240) else maxResults)
        }

        val compactRaw = raw.replace("'", "")

        // Explicitly segmented initials (for example n'h'm) must still use the
        // shorthand dictionary. Apostrophes are boundaries, not a reason to
        // disable initial matching.
        if (raw.contains('\'')) {
            val chunks = raw.split('\'')
            val completedInitials = if (chunks.all { it.length == 1 && it[0] in 'a'..'z' }) {
                chunks
            } else {
                // Keep the final unfinished chunk editable (e.g. x'c'mmm):
                // completed one-letter chunks before it can already produce shorthand candidates.
                chunks.dropLast(1).takeWhile { it.length == 1 && it[0] in 'a'..'z' }
            }
            if (completedInitials.size >= 2) {
                val initialsKey = completedInitials.joinToString("")
                val consumedLength = completedInitials.sumOf { it.length } + completedInitials.size - 1
                PinyinLexicon.initialsMap[initialsKey].orEmpty().take(24)
                    .forEachIndexed { idx, word ->
                        addCandidate(
                            CandidateItem(
                                text = word,
                                matchedInput = raw.substring(0, consumedLength),
                                fixHint = "分词简拼",
                                score = 0.12f + idx * 0.025f,
                                consumedLength = consumedLength,
                            ),
                        )
                    }
            }

            // Every completed initial segment remains independently selectable,
            // including the single remaining segment after a previous selection.
            // For x'c'mmm, selecting an x-initial character leaves c'mmm,
            // which must still expose the c-initial character candidates.
            completedInitials.forEachIndexed { index, chunk ->
                val chunkConsumedLength = completedInitials.take(index + 1).sumOf { it.length } + index
                val segmentInput = raw.substring(0, chunkConsumedLength)
                PinyinLexicon.singleInitialChars[chunk[0]].orEmpty()
                    .forEachIndexed { charIndex, character ->
                        addCandidate(
                            CandidateItem(
                                text = character,
                                matchedInput = segmentInput,
                                fixHint = "分词声母",
                                score = 0.34f + index * 0.08f + charIndex * 0.012f,
                                consumedLength = chunkConsumedLength,
                            ),
                        )
                    }

                // Mirror one-key initial lookup: discover all first characters
                // from the full lexicon, not only the ten starter characters.
                var expandedIndex = 0
                for (entry in PinyinLexicon.entries) {
                    if (!entry.pinyin.startsWith(chunk[0])) continue
                    for (word in entry.words) {
                        val firstChar = word.firstOrNull() ?: continue
                        if (firstChar !in '\u4e00'..'\u9fff') continue
                        addCandidate(
                            CandidateItem(
                                text = firstChar.toString(),
                                matchedInput = segmentInput,
                                fixHint = "分词声母",
                                score = 0.65f + index * 0.08f + expandedIndex++ * 0.0005f,
                                consumedLength = chunkConsumedLength,
                            ),
                        )
                    }
                }
            }
        }

        // Partial full-Pinyin lookup against imported dictionaries (including long phrases).
        if (!raw.contains('\'') && compactRaw.length in 2..12) {
            importedLexicon.byPinyinPrefix[compactRaw].orEmpty().take(8).forEachIndexed { idx, imp ->
                addCandidate(
                    CandidateItem(
                        text = imp.word,
                        matchedInput = imp.pinyin,
                        fixHint = imp.sourceTag,
                        score = 0.88f + (imp.pinyin.length - compactRaw.length) * 0.08f + idx * 0.025f,
                    ),
                )
            }
        }

        val normalizedRawFuzzy = if (prefs.fuzzyPinyin) normalizeFuzzy(compactRaw) else compactRaw
        val importedShorthand = if (!raw.contains('\'') && compactRaw.length >= 2) {
            importedLexicon.byInitials[compactRaw].orEmpty()
        } else emptyList()

        // Resolve built-in phrase initials directly before DP/full-Pinyin fallbacks.
        // This keeps short initial input (for example "nhm" -> "你好吗") usable
        // even when the current buffer cannot be segmented as full Pinyin.
        if (!raw.contains('\'') && compactRaw.length in 2..6) {
            PinyinLexicon.initialsMap[compactRaw].orEmpty().take(12)
                .forEachIndexed { idx, word ->
                    addCandidate(
                        CandidateItem(
                            text = word,
                            matchedInput = compactRaw,
                            fixHint = "简拼",
                            score = 0.10f + idx * 0.035f,
                        ),
                    )
                }
        }

        // Imported lexicon shorthand initials ("打首字母秒出") & learned UserDB multi-char phrase initials
        if (importedShorthand.isNotEmpty()) {
            importedShorthand.take(8).forEachIndexed { idx, imp ->
                val isBundled = imp.sourceTag.startsWith("内置")
                addCandidate(
                    CandidateItem(
                        text = imp.word,
                        matchedInput = imp.pinyin,
                        fixHint = if (isBundled) "简拼" else imp.sourceTag,
                        score = (if (isBundled) 0.32f else 0.16f) + idx * 0.04f,
                    ),
                )
            }
        }
        if (!raw.contains('\'') && compactRaw.length >= 2 && wordFrequencies.isNotEmpty()) {
            var learnedShorthandIdx = 0
            for ((learnedPy, wordMap) in wordFrequencies) {
                if (learnedPy.length <= compactRaw.length) continue
                for ((word, stat) in wordMap) {
                    if (stat.count < 2 || word.length != compactRaw.length) continue
                    val initials = RimeDictParser.inferInitialsForChinese(word)
                    if (initials == compactRaw) {
                        addCandidate(
                            CandidateItem(
                                text = word,
                                matchedInput = learnedPy,
                                fixHint = "记忆简拼",
                                score = 0.14f + learnedShorthandIdx * 0.03f,
                            ),
                        )
                        learnedShorthandIdx++
                        if (learnedShorthandIdx >= 4) break
                    }
                }
                if (learnedShorthandIdx >= 4) break
            }
        }

        val isValidLexiconPrefix = !raw.contains('\'') && (
            PinyinLexicon.entries.any { it.pinyin.startsWith(raw) } ||
                allSyllables.any { it.startsWith(raw) }
            )

        // Check partial valid prefix (e.g. "wox" = valid "wo" + prefix "x", or "shijiehenm")
        val partialReachEnd = findPartialReachableEnd(raw, dp)
        val isPartialValidPinyin = partialReachEnd > 0
        val hasValidSegmentation = fullPaths.isNotEmpty()
        val hasShorthandMatch = !raw.contains('\'') && raw.length >= 2 && (
            PinyinLexicon.entries.any { it.initials == raw } ||
                importedShorthand.isNotEmpty()
            )

        // 4. Full DP Pinyin segmentation + partial prefix words + mixed shorthand fallback
        if (hasValidSegmentation) {
            emitDpCandidates(raw, dp, fullPaths, baseOffset = 0.08f, importedLexicon = importedLexicon, addCandidate = ::addCandidate)
        } else {
            if (!raw.contains('\'') && raw.length >= 3) {
                val mixedPaths = computeMixedDpPaths(raw, importedLexicon)
                val mixedBaseScore = if (raw.length >= 7) 0.18f else 1.45f
                mixedPaths.forEachIndexed { pathIdx, path ->
                    val rendered = renderPathText(path.tokens)
                    if (rendered.isNotEmpty()) {
                        addCandidate(
                            CandidateItem(
                                text = rendered,
                                matchedInput = path.displayPinyin,
                                isAutoFixed = false,
                                fixHint = "混拼",
                                score = mixedBaseScore + pathIdx * 0.14f,
                                consumedLength = 0,
                            ),
                        )
                    }
                }
            }
            // Single Mandarin initial fallback (e.g. "m" -> "吗/没/嘛/们", "n" -> "你/那/能/呢")
            if (raw.length == 1 && !raw.contains('\'') && raw[0] in PinyinLexicon.singleInitialChars) {
                PinyinLexicon.singleInitialChars[raw[0]].orEmpty().forEachIndexed { idx, ch ->
                    addCandidate(
                        CandidateItem(
                            text = ch,
                            matchedInput = raw,
                            isAutoFixed = false,
                            fixHint = "声母",
                            score = 0.72f + idx * 0.04f,
                        ),
                    )
                }
            }

            if (isPartialValidPinyin) {
                emitPartialPrefixCandidates(raw, dp, partialReachEnd, importedLexicon = importedLexicon, addCandidate = ::addCandidate)
            }

            // Step-by-step partial shorthand prefix (e.g. "nhm" -> "你好" consumes 2 so "m" stays for "吗")
            if (!raw.contains('\'') && raw.length >= 3 && !hasShorthandMatch && !isValidLexiconPrefix) {
                for (end in (raw.length - 1) downTo 2) {
                    val head = raw.substring(0, end)
                    val headWords = PinyinLexicon.initialsMap[head] ?: continue
                    headWords.take(2).forEachIndexed { idx, w ->
                        addCandidate(
                            CandidateItem(
                                text = w,
                                matchedInput = head,
                                isAutoFixed = false,
                                fixHint = "简拼",
                                score = 1.55f + (raw.length - end) * 0.08f + idx * 0.05f,
                                consumedLength = end,
                            ),
                        )
                    }
                    break
                }
            }
        }

        // 5. Shorthand initials, lexicon prefix completions, fuzzy Pinyin, and real typo recovery
        for (entry in PinyinLexicon.entries) {
            val py = entry.pinyin

            // Shorthand initials (e.g. "xm" -> "小猫", "jt" -> "今天", "nhm" -> "你好吗", "srf" -> "输入法")
            if (!raw.contains('\'') && raw.length >= 2 && entry.initials == raw) {
                entry.words.take(2).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = py,
                            fixHint = "简拼",
                            score = 0.25f + idx * 0.10f,
                        ),
                    )
                }
                continue
            }

            // Lexicon prefix completions (e.g. "xia" -> "小猫", "shur" -> "输入法")
            if (!raw.contains('\'') && py.startsWith(raw) && raw.isNotEmpty() && py.length <= raw.length + 4) {
                val penalty = 0.52f + (py.length - raw.length) * 0.12f
                entry.words.take(2).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = py,
                            score = penalty + idx * 0.09f,
                        ),
                    )
                }
                continue
            }

            // Never fire fuzzy/typo correction while user is typing a valid single-word/syllable prefix
            if (isValidLexiconPrefix) continue

            // Fuzzy Pinyin (e.g. "zinen" -> "智能" even though "zi"+"nen" also segments)
            if (prefs.fuzzyPinyin && compactRaw.length >= 3 && normalizeFuzzy(py) == normalizedRawFuzzy) {
                entry.words.take(2).forEachIndexed { idx, w ->
                    addCandidate(
                        CandidateItem(
                            text = w,
                            matchedInput = py,
                            isAutoFixed = true,
                            fixHint = "模糊音 · $py",
                            score = (if (hasValidSegmentation) 0.42f else 0.35f) + idx * 0.09f,
                        ),
                    )
                }
                continue
            }

            // Real fat-finger typo correction: NEVER runs when input is completely valid Pinyin or valid shorthand!
            if (hasValidSegmentation || hasShorthandMatch) continue

            if (prefs.neighborTypoFix && !raw.contains('\'') && raw.length >= 3 && py.length >= 3) {
                val doubleTap = hasDoubleTap(raw, py)
                val transposed = isTransposition(raw, py)
                val isHighConfidencePhraseEdit = raw.length >= 4 &&
                    PinyinLexicon.phraseMap.containsKey(py) &&
                    (doubleTap || transposed || QwertyAdjacency.weightedDistance(raw, py, 0.85f) <= 0.82f)
                // If partial Pinyin prefix (e.g. "wox" or "jintain" or "niho"), only fix high-confidence
                // full-word edits against real phrases (never hijack valid mid-typing prefixes).
                if (isPartialValidPinyin && !isHighConfidencePhraseEdit) continue

                val maxAllowed = when {
                    raw.length <= 4 -> 1.15f
                    raw.length <= 7 -> 1.75f
                    else -> 2.35f
                }
                val dist = QwertyAdjacency.weightedDistance(raw, py, maxAllowed)
                if (dist < maxAllowed) {
                    val hint = when {
                        transposed -> "颠倒 · $py"
                        doubleTap -> "去重 · $py"
                        raw.length < py.length -> "补全 · $py"
                        else -> "纠错 · $py"
                    }
                    val baseBoost = when {
                        transposed || doubleTap -> 0.08f
                        isPartialValidPinyin -> 0.12f
                        else -> 0.48f
                    }
                    val distWeight = when {
                        transposed || doubleTap -> 0.12f
                        isPartialValidPinyin -> 0.10f
                        else -> 0.65f
                    }
                    entry.words.take(2).forEachIndexed { idx, w ->
                        addCandidate(
                            CandidateItem(
                                text = w,
                                matchedInput = py,
                                isAutoFixed = true,
                                fixHint = hint,
                                score = baseBoost + dist * distWeight + idx * 0.14f,
                            ),
                        )
                    }
                }
            }
        }

        // 6. Fallback fuzzy/typo segmentation if no clean Chinese candidates matched yet
        if (results.none { !it.isAutoFixed } && !raw.contains('\'') && raw.length >= 4) {
            val segmented = fallbackTypoSegment(raw, prefs)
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

        return finalizeChineseCandidates(rawBuffer, results, wordFrequencies, isT9 = false, maxResults = if (isSingleInitialLookup || raw.contains('\'')) maxOf(maxResults, if (raw.contains('\'')) 480 else 240) else maxResults)
    }

    private fun primaryFrequencyKey(rawBuffer: String): String {
        val raw = rawBuffer.trim().lowercase()
        if (raw.isEmpty()) return ""
        return if (raw.contains('\'') && PinyinLexicon.apostrophePhraseMap.containsKey(raw)) {
            raw
        } else {
            raw.replace("'", "")
        }
    }

    private fun lookupStat(
        item: CandidateItem,
        primaryKey: String,
        isT9: Boolean,
        wordFrequencies: WordFrequencyTable,
    ): WordFreqEntry? {
        if (wordFrequencies.isEmpty()) return null
        val isPartial = item.consumedLength in 1 until primaryKey.length
        if (isPartial) {
            val partialKey = item.matchedInput.trim().lowercase().replace("'", "")
            return if (partialKey.isNotEmpty()) wordFrequencies[partialKey]?.get(item.text) else null
        }
        val direct = if (primaryKey.isNotEmpty()) wordFrequencies[primaryKey]?.get(item.text) else null
        if (direct != null) return direct
        val matchedKey = item.matchedInput.trim().lowercase().replace("'", "")
        if (matchedKey.isNotEmpty() && (isT9 || matchedKey == primaryKey || item.isAutoFixed)) {
            return wordFrequencies[matchedKey]?.get(item.text)
        }
        return null
    }

    private fun finalizeChineseCandidates(
        rawBuffer: String,
        results: MutableList<CandidateItem>,
        wordFrequencies: WordFrequencyTable,
        isT9: Boolean,
        maxResults: Int,
    ): List<CandidateItem> {
        val rawTrim = rawBuffer.trim()
        val primaryKey = primaryFrequencyKey(rawBuffer)

        if (!isT9 && primaryKey.isNotEmpty() && wordFrequencies.isNotEmpty()) {
            val existingTexts = results.mapTo(HashSet()) { it.text }
            wordFrequencies[primaryKey].orEmpty().forEach { (word, stat) ->
                if (!stat.isSuppressed && stat.count > 0 && word !in existingTexts) {
                    val isBuzz = word in PinyinLexicon.buzzwordSet
                    results.add(
                        CandidateItem(
                            text = word,
                            matchedInput = primaryKey,
                            isBuzzword = isBuzz,
                            score = if (isBuzz) 1.35f else 0.25f,
                            consumedLength = 0,
                        ),
                    )
                }
            }
        }

        val visibleResults = results.filter { item ->
            if (item.score >= 90f || item.isCustomShortcut) return@filter true
            val stat = lookupStat(item, primaryKey, isT9, wordFrequencies)
            if (stat?.isSuppressed == true) return@filter false
            val matchedKey = item.matchedInput.trim().lowercase().replace("'", "")
            if (matchedKey.isNotEmpty() && wordFrequencies[matchedKey]?.get(item.text)?.isSuppressed == true) {
                return@filter false
            }
            true
        }

        val comparator = Comparator<CandidateItem> { a, b ->
            val aRaw = if (a.text == rawBuffer && a.score >= 90f) 1 else 0
            val bRaw = if (b.text == rawBuffer && b.score >= 90f) 1 else 0
            if (aRaw != bRaw) return@Comparator aRaw.compareTo(bRaw)

            val aShortcut = if (a.isCustomShortcut && a.score <= -5f) 0 else 1
            val bShortcut = if (b.isCustomShortcut && b.score <= -5f) 0 else 1
            if (aShortcut != bShortcut) return@Comparator aShortcut.compareTo(bShortcut)

            val aPartial = if (a.consumedLength in 1 until rawTrim.length) 1 else 0
            val bPartial = if (b.consumedLength in 1 until rawTrim.length) 1 else 0
            if (aPartial != bPartial) return@Comparator aPartial.compareTo(bPartial)

            val aStat = lookupStat(a, primaryKey, isT9, wordFrequencies)
            val bStat = lookupStat(b, primaryKey, isT9, wordFrequencies)
            val aCount = aStat?.count ?: 0
            val bCount = bStat?.count ?: 0
            val aSeq = aStat?.lastUsedSeq ?: 0L
            val bSeq = bStat?.lastUsedSeq ?: 0L

            val aTier = when {
                aCount >= 2 -> 0
                !a.isBuzzword -> 1
                else -> 2
            }
            val bTier = when {
                bCount >= 2 -> 0
                !b.isBuzzword -> 1
                else -> 2
            }
            if (aTier != bTier) return@Comparator aTier.compareTo(bTier)

            if (aTier == 0) {
                if (aCount != bCount) return@Comparator bCount.compareTo(aCount)
                if (a.isBuzzword != b.isBuzzword) return@Comparator a.isBuzzword.compareTo(b.isBuzzword)
                if (aSeq != bSeq) return@Comparator bSeq.compareTo(aSeq)
                return@Comparator a.score.compareTo(b.score)
            }

            if (aTier == 1) {
                val aEff = if (aCount == 1 && a.score > 0.001f) maxOf(0.005f, a.score - 0.14f) else a.score
                val bEff = if (bCount == 1 && b.score > 0.001f) maxOf(0.005f, b.score - 0.14f) else b.score
                val cmp = aEff.compareTo(bEff)
                if (cmp != 0) return@Comparator cmp
                if (aCount != bCount) return@Comparator bCount.compareTo(aCount)
                return@Comparator bSeq.compareTo(aSeq)
            }

            // Tier 2: unpromoted buzzwords (count < 2)
            if (aCount != bCount) return@Comparator bCount.compareTo(aCount)
            return@Comparator a.score.compareTo(b.score)
        }

        return visibleResults.sortedWith(comparator).take(maxResults)
    }

    /**
     * Suggest English completions & fast-typing spellcheck fixes.
     */
    fun getEnglishCandidates(
        currentWord: String,
        customShortcuts: Map<String, String>,
        prefs: TypingPreferences,
        maxResults: Int = 12,
        wordFrequencies: WordFrequencyTable = emptyMap(),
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

        val freqMap = wordFrequencies[lower].orEmpty()
        val visible = results.filter { item ->
            if (item.isCustomShortcut || item.text == raw) return@filter true
            val stat = freqMap[item.text] ?: wordFrequencies[item.matchedInput]?.get(item.text)
            stat?.isSuppressed != true
        }
        return visible.sortedWith(
            Comparator { a, b ->
                val aShortcut = if (a.isCustomShortcut) 0 else 1
                val bShortcut = if (b.isCustomShortcut) 0 else 1
                if (aShortcut != bShortcut) return@Comparator aShortcut.compareTo(bShortcut)

                val aStat = freqMap[a.text] ?: wordFrequencies[a.matchedInput]?.get(a.text)
                val bStat = freqMap[b.text] ?: wordFrequencies[b.matchedInput]?.get(b.text)
                val aCount = aStat?.count ?: 0
                val bCount = bStat?.count ?: 0
                val aTier = if (aCount >= 2) 0 else 1
                val bTier = if (bCount >= 2) 0 else 1
                if (aTier != bTier) return@Comparator aTier.compareTo(bTier)
                if (aTier == 0) {
                    if (aCount != bCount) return@Comparator bCount.compareTo(aCount)
                    val seqCmp = (bStat?.lastUsedSeq ?: 0L).compareTo(aStat?.lastUsedSeq ?: 0L)
                    if (seqCmp != 0) return@Comparator seqCmp
                }
                val aEff = if (aCount == 1 && a.score > 0.001f) maxOf(0.005f, a.score - 0.14f) else a.score
                val bEff = if (bCount == 1 && b.score > 0.001f) maxOf(0.005f, b.score - 0.14f) else b.score
                aEff.compareTo(bEff)
            },
        ).take(maxResults)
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

    val commonEmailDomains: List<String> = listOf(
        "qq.com",
        "163.com",
        "gmail.com",
        "126.com",
        "outlook.com",
        "icloud.com",
        "foxmail.com",
        "sina.com",
        "hotmail.com",
        "yahoo.com",
    )

    /**
     * When [textBeforeCursor] ends with `@` or `@<domainPrefix>` (with no whitespace after `@`),
     * returns matching email suffix candidates (`@qq.com`, `@163.com`, `@gmail.com`, ...).
     * [CandidateItem.matchedInput] holds the exact suffix to append so tapping never duplicates `@`
     * or already-typed domain characters.
     */
    fun getEmailDomainCandidates(textBeforeCursor: String): List<CandidateItem> {
        val atIdx = textBeforeCursor.lastIndexOf('@')
        if (atIdx < 0) return emptyList()
        val afterAt = textBeforeCursor.substring(atIdx + 1)
        if (afterAt.any { !it.isLetterOrDigit() && it != '.' && it != '-' }) return emptyList()
        val lowerAfterAt = afterAt.lowercase()
        return commonEmailDomains
            .filter { domain ->
                lowerAfterAt.isEmpty() || (domain.startsWith(lowerAfterAt) && domain != lowerAfterAt)
            }
            .mapIndexed { idx, domain ->
                CandidateItem(
                    text = "@$domain",
                    matchedInput = domain.substring(lowerAfterAt.length),
                    isPrediction = true,
                    score = idx.toFloat(),
                )
            }
    }

    // ---- DP / Viterbi Pinyin Segmentation ----

    private data class SegmentToken(
        val pinyin: String,
        val words: List<String>,
        val start: Int,
        val end: Int,
        val isPhrase: Boolean,
        val cost: Float,
    )

    private data class DpPath(
        val tokens: List<SegmentToken>,
        val cost: Float,
    ) {
        val displayPinyin: String
            get() = tokens.joinToString("'") { it.pinyin }
    }

    private fun computeDpPaths(
        raw: String,
        importedLexicon: ImportedLexiconIndex = ImportedLexiconIndex.EMPTY,
    ): Array<MutableList<DpPath>> {
        val n = raw.length
        val dp = Array(n + 1) { mutableListOf<DpPath>() }
        dp[0].add(DpPath(emptyList(), 0f))

        val maxBeam = 6
        for (i in 0 until n) {
            if (dp[i].isEmpty()) continue
            if (dp[i].size > maxBeam) {
                val best = dp[i]
                    .sortedBy { it.cost }
                    .distinctBy { it.displayPinyin }
                    .take(maxBeam)
                dp[i].clear()
                dp[i].addAll(best)
            }

            if (raw[i] == '\'') {
                dp[i + 1].addAll(dp[i])
                continue
            }

            // 1. Apostrophe-explicit phrases crossing `'` (e.g. "xi'an" -> "西安")
            val apostropheEndMax = minOf(n, i + 16)
            for (j in (i + 2)..apostropheEndMax) {
                val sub = raw.substring(i, j)
                if (!sub.contains('\'') || raw[j - 1] == '\'') continue
                val aphrases = PinyinLexicon.apostrophePhraseMap[sub] ?: continue
                val token = SegmentToken(
                    pinyin = sub,
                    words = aphrases,
                    start = i,
                    end = j,
                    isPhrase = true,
                    cost = 0.75f + aphrases.first().length * 0.20f,
                )
                for (path in dp[i]) {
                    dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                }
            }

            // 2. Contiguous letter spans without crossing `'`
            var chunkEnd = i
            while (chunkEnd < n && raw[chunkEnd] != '\'') {
                chunkEnd++
            }
            val maxEnd = minOf(chunkEnd, i + 20)
            for (j in (i + 1)..maxEnd) {
                val slice = raw.substring(i, j)

                val phrases = PinyinLexicon.phraseMap[slice]?.filter { it.length >= 2 }
                val importedWords = if (slice.length >= 3 && importedLexicon.size > 0) {
                    importedLexicon.byPinyin[slice]?.map { it.word }?.filter { it.length >= 2 }
                } else null
                val mergedPhrases = when {
                    !phrases.isNullOrEmpty() && !importedWords.isNullOrEmpty() -> (phrases + importedWords).distinct()
                    !phrases.isNullOrEmpty() -> phrases
                    !importedWords.isNullOrEmpty() -> importedWords
                    else -> null
                }
                if (!mergedPhrases.isNullOrEmpty()) {
                    val token = SegmentToken(
                        pinyin = slice,
                        words = mergedPhrases,
                        start = i,
                        end = j,
                        isPhrase = true,
                        cost = 0.85f + mergedPhrases.first().length * 0.20f,
                    )
                    for (path in dp[i]) {
                        dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                    }
                }

                val isIsolatedN = slice == "n" &&
                    (i == 0 || raw[i - 1] == '\'') &&
                    (j == n || raw[j] == '\'')
                val syllableChars = if (slice == "n" && !isIsolatedN) null else FullPinyinSyllables.map[slice]
                if (!syllableChars.isNullOrEmpty()) {
                    val extraPenalty = if (slice.length == 1) 0.35f else 0f
                    val token = SegmentToken(
                        pinyin = slice,
                        words = syllableChars,
                        start = i,
                        end = j,
                        isPhrase = false,
                        cost = 2.10f + extraPenalty,
                    )
                    for (path in dp[i]) {
                        dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                    }
                }
            }
        }

        if (dp[n].size > maxBeam) {
            val best = dp[n]
                .sortedBy { it.cost }
                .distinctBy { it.displayPinyin }
                .take(maxBeam)
            dp[n].clear()
            dp[n].addAll(best)
        } else {
            dp[n].sortBy { it.cost }
        }
        return dp
    }

    /**
     * Secondary DP pass allowing mixed full pinyin + phrase initials + syllable+initial prefixes
     * (e.g. "pyzdhennany" -> "py"+"zd"+"hen"+"nany" -> "拼音真的很难用").
     */
    private fun computeMixedDpPaths(
        raw: String,
        importedLexicon: ImportedLexiconIndex = ImportedLexiconIndex.EMPTY,
    ): List<DpPath> {
        val n = raw.length
        val dp = Array(n + 1) { mutableListOf<DpPath>() }
        dp[0].add(DpPath(emptyList(), 0f))
        val maxBeam = 8

        for (i in 0 until n) {
            if (dp[i].isEmpty()) continue
            if (dp[i].size > maxBeam) {
                val best = dp[i]
                    .sortedBy { it.cost }
                    .distinctBy { it.displayPinyin }
                    .take(maxBeam)
                dp[i].clear()
                dp[i].addAll(best)
            }

            val maxEnd = minOf(n, i + 16)
            for (j in (i + 1)..maxEnd) {
                val slice = raw.substring(i, j)

                // Full multi-char phrase
                val phrases = PinyinLexicon.phraseMap[slice]?.filter { it.length >= 2 }
                if (!phrases.isNullOrEmpty()) {
                    val token = SegmentToken(
                        pinyin = slice,
                        words = phrases,
                        start = i,
                        end = j,
                        isPhrase = true,
                        cost = 0.85f + phrases.first().length * 0.20f,
                    )
                    for (path in dp[i]) {
                        dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                    }
                }

                // Full single syllable (skip isolated 'n' inside longer tokens)
                val syllableChars = if (slice == "n" && n > 1) null else FullPinyinSyllables.map[slice]
                if (!syllableChars.isNullOrEmpty()) {
                    val extraPenalty = if (slice.length == 1) 0.45f else 0f
                    val token = SegmentToken(
                        pinyin = slice,
                        words = syllableChars,
                        start = i,
                        end = j,
                        isPhrase = false,
                        cost = 2.10f + extraPenalty,
                    )
                    for (path in dp[i]) {
                        dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                    }
                }

                // Syllable + next-syllable initial (e.g. "nany" -> "难用", "henn" -> "很难")
                if (slice.length in 2..7) {
                    val mixedWords = phraseBySyllablePlusInitial[slice]
                    if (!mixedWords.isNullOrEmpty()) {
                        val token = SegmentToken(
                            pinyin = slice,
                            words = mixedWords,
                            start = i,
                            end = j,
                            isPhrase = true,
                            cost = 1.65f,
                        )
                        for (path in dp[i]) {
                            dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                        }
                    }
                }

                // Multi-letter phrase initials (e.g. "py" -> "拼音", "zd" -> "真的", "srf" -> "输入法")
                if (slice.length in 2..5) {
                    val initWords = PinyinLexicon.initialsMap[slice]
                    if (!initWords.isNullOrEmpty()) {
                        val token = SegmentToken(
                            pinyin = slice,
                            words = initWords,
                            start = i,
                            end = j,
                            isPhrase = true,
                            cost = 2.55f + (slice.length - 2) * 0.15f,
                        )
                        for (path in dp[i]) {
                            dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                        }
                    }
                    val impInit = if (importedLexicon.size > 0) importedLexicon.byInitials[slice] else null
                    if (!impInit.isNullOrEmpty()) {
                        val token = SegmentToken(
                            pinyin = slice,
                            words = impInit.map { it.word },
                            start = i,
                            end = j,
                            isPhrase = true,
                            cost = 2.65f + (slice.length - 2) * 0.15f,
                        )
                        for (path in dp[i]) {
                            dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                        }
                    }
                }

                // Single-letter initial fallback (e.g. trailing "m" -> "吗" in "jtm" or "nhm")
                if (slice.length == 1 && slice[0] in PinyinLexicon.singleInitialChars && j == n) {
                    val chars = PinyinLexicon.singleInitialChars[slice[0]].orEmpty()
                    if (chars.isNotEmpty()) {
                        val token = SegmentToken(
                            pinyin = slice,
                            words = chars,
                            start = i,
                            end = j,
                            isPhrase = false,
                            cost = 3.25f,
                        )
                        for (path in dp[i]) {
                            dp[j].add(DpPath(path.tokens + token, path.cost + token.cost))
                        }
                    }
                }
            }
        }

        // Only return paths that actually mixed at least one shorthand token or full match
        return dp[n]
            .sortedBy { it.cost }
            .distinctBy { renderPathText(it.tokens) }
            .take(5)
    }

    /**
     * Checks if some prefix `0 until end` has valid DP segmentation AND the remaining suffix
     * is a valid syllable prefix (so the user is mid-typing a multi-syllable word/sentence).
     */
    private fun findPartialReachableEnd(raw: String, dp: Array<MutableList<DpPath>>): Int {
        val n = raw.length
        for (end in (n - 1) downTo 1) {
            if (dp[end].isEmpty()) continue
            val tail = raw.substring(end).trimStart('\'')
            if (tail.isEmpty()) return end
            if (!tail.contains('\'') && allSyllables.any { it.startsWith(tail) }) {
                return end
            }
        }
        return 0
    }

    private fun renderPathText(tokens: List<SegmentToken>): String {
        if (tokens.isEmpty()) return ""
        val sb = StringBuilder()
        var idx = 0
        while (idx < tokens.size) {
            // Collapse 2 or 3 consecutive single syllables if they form an exact N-char phrase
            // (e.g. "xi"+"an" -> "西安", "tian"+"an"+"men" -> "天安门")
            if (idx + 2 < tokens.size &&
                !tokens[idx].isPhrase && !tokens[idx + 1].isPhrase && !tokens[idx + 2].isPhrase
            ) {
                val joined3 = tokens[idx].pinyin + tokens[idx + 1].pinyin + tokens[idx + 2].pinyin
                val tri = PinyinLexicon.phraseMap[joined3]?.firstOrNull { it.length == 3 }
                if (tri != null) {
                    sb.append(tri)
                    idx += 3
                    continue
                }
            }
            if (idx + 1 < tokens.size && !tokens[idx].isPhrase && !tokens[idx + 1].isPhrase) {
                val joined2 = tokens[idx].pinyin + tokens[idx + 1].pinyin
                val bi = PinyinLexicon.phraseMap[joined2]?.firstOrNull { it.length == 2 }
                    ?: PinyinLexicon.apostrophePhraseMap["${tokens[idx].pinyin}'${tokens[idx + 1].pinyin}"]
                        ?.firstOrNull { it.length == 2 }
                if (bi != null) {
                    sb.append(bi)
                    idx += 2
                    continue
                }
            }
            sb.append(tokens[idx].words.first())
            idx++
        }
        return sb.toString()
    }

    private fun emitDpCandidates(
        raw: String,
        dp: Array<MutableList<DpPath>>,
        fullPaths: List<DpPath>,
        baseOffset: Float,
        importedLexicon: ImportedLexiconIndex,
        addCandidate: (CandidateItem) -> Unit,
    ) {
        // A. Full-buffer segmented sentences across top DP paths
        fullPaths.forEachIndexed { pathIdx, path ->
            val rendered = renderPathText(path.tokens)
            if (rendered.isNotEmpty()) {
                addCandidate(
                    CandidateItem(
                        text = rendered,
                        matchedInput = path.displayPinyin,
                        isAutoFixed = false,
                        score = baseOffset + pathIdx * 0.14f,
                        consumedLength = 0,
                    ),
                )
            }
        }

        // B. Character variations on top multi-syllable path (e.g. "xiangei" -> 先给/现给/献给)
        val comboPath = fullPaths.firstOrNull { it.tokens.size in 2..3 }
        if (comboPath != null) {
            val tokens = comboPath.tokens
            if (tokens.size == 2) {
                val w0 = tokens[0].words.take(5)
                val w1 = tokens[1].words.take(3)
                var comboIdx = 0
                for (a in w0) {
                    for (b in w1) {
                        if (comboIdx >= 8) break
                        addCandidate(
                            CandidateItem(
                                text = a + b,
                                matchedInput = comboPath.displayPinyin,
                                score = baseOffset + 0.18f + comboIdx * 0.05f,
                                consumedLength = 0,
                            ),
                        )
                        comboIdx++
                    }
                }
            } else if (tokens.size == 3) {
                val w0 = tokens[0].words.take(3)
                val w1 = tokens[1].words.take(2)
                val w2 = tokens[2].words.take(2)
                var comboIdx = 0
                for (a in w0) {
                    for (b in w1) {
                        for (c in w2) {
                            if (comboIdx >= 6) break
                            addCandidate(
                                CandidateItem(
                                    text = a + b + c,
                                    matchedInput = comboPath.displayPinyin,
                                    score = baseOffset + 0.22f + comboIdx * 0.06f,
                                    consumedLength = 0,
                                ),
                            )
                            comboIdx++
                        }
                    }
                }
            }
        }

        // C. Step-by-step partial prefix words (e.g. "shijiehenmeihao" -> "世界" consumes 6)
        emitPrefixWordsFromStart(raw, dp, fullPaths.isNotEmpty(), baseOffset + 0.36f, importedLexicon, addCandidate)

        // D. Step-by-step first-syllable single characters (so any exact character can always be picked!)
        val seenFirstTokens = HashSet<Pair<Int, Int>>()
        fullPaths.forEachIndexed { pathIdx, path ->
            val first = path.tokens.firstOrNull() ?: return@forEachIndexed
            val singleEnd = findLeadingSyllableEnd(raw, first)

            if (first.isPhrase && first.end < raw.length) {
                if (seenFirstTokens.add(first.start to first.end)) {
                    first.words.take(4).forEachIndexed { idx, w ->
                        addCandidate(
                            CandidateItem(
                                text = w,
                                matchedInput = first.pinyin,
                                score = baseOffset + 0.35f + idx * 0.05f,
                                consumedLength = first.end,
                            ),
                        )
                    }
                }
            }

            if (singleEnd < raw.length && seenFirstTokens.add(0 to singleEnd)) {
                val py = raw.substring(0, singleEnd)
                val chars = FullPinyinSyllables.map[py].orEmpty()
                chars.take(16).forEachIndexed { idx, ch ->
                    addCandidate(
                        CandidateItem(
                            text = ch,
                            matchedInput = py,
                            score = baseOffset + 0.58f + pathIdx * 0.12f + idx * 0.03f,
                            consumedLength = singleEnd,
                        ),
                    )
                }
            }
        }
    }

    private fun findLeadingSyllableEnd(raw: String, firstToken: SegmentToken): Int {
        if (!firstToken.isPhrase) return firstToken.end
        val py = firstToken.pinyin
        if (py.contains('\'')) {
            val sub = py.substringBefore('\'')
            if (FullPinyinSyllables.map.containsKey(sub)) return sub.length
        }
        val splitCandidates = (1 until py.length).filter { len ->
            val head = py.substring(0, len)
            val tail = py.substring(len)
            FullPinyinSyllables.map.containsKey(head) &&
                FullPinyinSyllables.allSyllablesSorted.any { tail.startsWith(it) }
        }
        if (splitCandidates.isNotEmpty()) {
            val cleanSplit = splitCandidates.firstOrNull { len ->
                val tail = py.substring(len)
                FullPinyinSyllables.map.containsKey(tail) || computeDpPaths(tail)[tail.length].isNotEmpty()
            }
            if (cleanSplit != null) return cleanSplit
        }
        return FullPinyinSyllables.allSyllablesSorted
            .firstOrNull { raw.startsWith(it) && py.startsWith(it) }
            ?.length ?: firstToken.end
    }

    private fun emitPartialPrefixCandidates(
        raw: String,
        dp: Array<MutableList<DpPath>>,
        reachEnd: Int,
        importedLexicon: ImportedLexiconIndex,
        addCandidate: (CandidateItem) -> Unit,
    ) {
        val prefixPaths = dp[reachEnd]
        prefixPaths.forEachIndexed { pathIdx, path ->
            val text = renderPathText(path.tokens)
            if (text.isNotEmpty()) {
                addCandidate(
                    CandidateItem(
                        text = text,
                        matchedInput = path.displayPinyin,
                        score = 0.22f + pathIdx * 0.12f,
                        consumedLength = reachEnd,
                    ),
                )
            }
        }

        emitPrefixWordsFromStart(raw, dp, requireFullTail = false, baseScore = 0.34f, importedLexicon = importedLexicon, addCandidate = addCandidate)

        val firstToken = prefixPaths.firstOrNull()?.tokens?.firstOrNull()
        if (firstToken != null) {
            val singleEnd = findLeadingSyllableEnd(raw, firstToken)
            if (singleEnd in 1 until raw.length) {
                val py = raw.substring(0, singleEnd)
                FullPinyinSyllables.map[py].orEmpty().take(12).forEachIndexed { idx, ch ->
                    addCandidate(
                        CandidateItem(
                            text = ch,
                            matchedInput = py,
                            score = 0.68f + idx * 0.03f,
                            consumedLength = singleEnd,
                        ),
                    )
                }
            }
        }
    }

    private fun emitPrefixWordsFromStart(
        raw: String,
        dp: Array<MutableList<DpPath>>,
        requireFullTail: Boolean,
        baseScore: Float,
        importedLexicon: ImportedLexiconIndex,
        addCandidate: (CandidateItem) -> Unit,
    ) {
        val n = raw.length
        for (end in (n - 1) downTo 2) {
            val slice = raw.substring(0, end)
            if (slice.contains('\'')) continue
            val corePhrases = PinyinLexicon.phraseMap[slice]?.filter { it.length >= 2 }.orEmpty()
            val impPhrases = if (slice.length >= 3 && importedLexicon.size > 0) {
                importedLexicon.byPinyin[slice]?.map { it.word }?.filter { it.length >= 2 }.orEmpty()
            } else emptyList()
            val phrases = (corePhrases + impPhrases).distinct()
            if (phrases.isEmpty()) continue
            val tail = raw.substring(end).trimStart('\'')
            if (tail.isEmpty()) continue

            val tailValid = if (requireFullTail) {
                // Verify remaining suffix can be segmented (at least starts with a valid syllable)
                FullPinyinSyllables.allSyllablesSorted.any { tail.startsWith(it) }
            } else {
                dp[end].isNotEmpty() && allSyllables.any { it.startsWith(tail) || tail.startsWith(it) }
            }
            if (!tailValid) continue

            phrases.take(4).forEachIndexed { idx, w ->
                addCandidate(
                    CandidateItem(
                        text = w,
                        matchedInput = slice,
                        score = baseScore + (n - end) * 0.008f + idx * 0.05f,
                        consumedLength = end,
                    ),
                )
            }
        }
    }

    private data class SegmentedResult(val text: String, val pinyinDisplay: String, val hadFix: Boolean)

    private fun fallbackTypoSegment(raw: String, prefs: TypingPreferences): SegmentedResult? {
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
                if (prefs.fuzzyPinyin && slice.length >= 2) {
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
                if (prefs.neighborTypoFix && raw.length - idx >= 3) {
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

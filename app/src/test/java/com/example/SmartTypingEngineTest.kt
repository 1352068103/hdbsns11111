package com.example

import com.example.data.DomesticAiRepository
import com.example.engine.SmartTypingEngine
import com.example.engine.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTypingEngineTest {
    private val prefs = TypingPreferences(fuzzyPinyin = true, neighborTypoFix = true)

    @Test
    fun chineseFastTypingDemosProduceExpectedTopFixes() {
        val jintain = SmartTypingEngine.getChineseCandidates("jintain", emptyMap(), prefs)
        assertEquals("今天", jintain.first().text)

        val nihsp = SmartTypingEngine.getChineseCandidates("nihsp", emptyMap(), prefs)
        assertEquals("你好", nihsp.first().text)

        val shurfa = SmartTypingEngine.getChineseCandidates("shurfa", emptyMap(), prefs)
        assertEquals("输入法", shurfa.first().text)

        val zzhende = SmartTypingEngine.getChineseCandidates("zzhende", emptyMap(), prefs)
        assertEquals("真的", zzhende.first().text)

        val zinen = SmartTypingEngine.getChineseCandidates("zinen", emptyMap(), prefs)
        assertTrue(zinen.any { it.text == "智能" })
    }

    @Test
    fun elongatedWInputCorrectsToCryingInterjection() {
        val candidates = SmartTypingEngine.getChineseCandidates("wwwwwu", emptyMap(), prefs)
        assertEquals("呜呜呜", candidates.first().text)
        assertTrue(candidates.first().isAutoFixed)
    }

    @Test
    fun builtInInitialsProduceChineseCandidatesForShortInput() {
        val cases = mapOf(
            "nhm" to "你好吗",
            "srf" to "输入法",
            "py" to "拼音",
            "zd" to "真的",
            "jt" to "今天",
        )
        for ((input, expected) in cases) {
            val candidates = SmartTypingEngine.getChineseCandidates(input, emptyMap(), prefs)
            assertTrue(
                "Expected '$expected' among candidates for initials '$input'",
                candidates.any { it.text == expected },
            )
            assertTrue(
                "Initial input '$input' must not be marked as a typo",
                candidates.none { it.isAutoFixed },
            )
        }
    }

    @Test
    fun fixedLexiconPinyinEntriesMatchAccurateSpelling() {
        assertEquals("太烦了", SmartTypingEngine.getChineseCandidates("taifanle", emptyMap(), prefs).first().text)
        assertEquals("麻烦你", SmartTypingEngine.getChineseCandidates("mafanni", emptyMap(), prefs).first().text)
        assertEquals("那边", SmartTypingEngine.getChineseCandidates("nabian", emptyMap(), prefs).first().text)
        assertEquals("手速", SmartTypingEngine.getChineseCandidates("shousu", emptyMap(), prefs).first().text)
        assertEquals("手术", SmartTypingEngine.getChineseCandidates("shoushu", emptyMap(), prefs).first().text)
        assertEquals("可恶", SmartTypingEngine.getChineseCandidates("kewu", emptyMap(), prefs).first().text)
    }

    @Test
    fun t9AndEnglishCorrectionWork() {
        val t9 = SmartTypingEngine.getChineseCandidates("64426", emptyMap(), prefs, isT9 = true)
        assertTrue(t9.any { it.text == "你好" })

        val teh = SmartTypingEngine.getEnglishCandidates("teh", emptyMap(), prefs)
        assertEquals("the", teh.first().text)

        val keybord = SmartTypingEngine.getEnglishCandidates("keybord", emptyMap(), prefs)
        assertEquals("keyboard", keybord.first().text)
    }

    @Test
    fun customShortcutTakesPriority() {
        val candidates = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "dz",
            customShortcuts = mapOf("dz" to "北京市朝阳区"),
            prefs = prefs,
        )
        assertEquals("北京市朝阳区", candidates.first().text)
        assertTrue(candidates.first().isCustomShortcut)
    }

    @Test
    fun exactValidSyllablesNeverTriggerFakeTypoFixes() {
        val mao = SmartTypingEngine.getChineseCandidates("mao", emptyMap(), prefs)
        assertEquals("猫", mao.first().text)
        assertTrue("mao should never be marked auto-fixed", mao.none { it.isAutoFixed })
        assertTrue("mao should not suggest 考 or 靠", mao.none { it.text == "考" || it.text == "靠" })

        val xiaomao = SmartTypingEngine.getChineseCandidates("xiaomao", emptyMap(), prefs)
        assertEquals("小猫", xiaomao.first().text)

        val gou = SmartTypingEngine.getChineseCandidates("gou", emptyMap(), prefs)
        assertTrue(gou.any { it.text == "狗" } && gou.any { it.text == "够" })
        assertTrue(gou.none { it.isAutoFixed })

        val segmented = SmartTypingEngine.getChineseCandidates("xiaomaohenkeai", emptyMap(), prefs)
        assertEquals("小猫很可爱", segmented.first().text)
    }

    @Test
    fun validPrefixesNeverShowAutoFixBadge() {
        for (input in listOf("ch", "sh", "zh", "li", "fa", "ti", "xi", "tia", "shur", "jint")) {
            val candidates = SmartTypingEngine.getChineseCandidates(input, emptyMap(), prefs)
            assertTrue(
                "Input '$input' must not trigger auto-fix while mid-typing",
                candidates.none { it.isAutoFixed },
            )
        }
    }

    @Test
    fun aiRepositoryStripsThinkTagsAndExtractsJson() {
        val raw = """
            <think>
            Let me analyze the sentence carefully.
            </think>
            Here is the result:
            ```json
            {"correctedText": "今天打字太快了", "hasChanges": true, "explanation": "修正同音字"}
            ```
        """.trimIndent()

        val extracted = DomesticAiRepository.extractJsonCandidate(raw)
        assertTrue(extracted.startsWith("{") && extracted.endsWith("}"))
        assertTrue(extracted.contains("\"correctedText\": \"今天打字太快了\""))
        assertFalse(extracted.contains("<think>"))

        assertEquals(
            "你好，这里是最终回复。",
            DomesticAiRepository.stripThinkTags("<think>内部思考</think>\n你好，这里是最终回复。"),
        )
        assertTrue(DomesticAiRepository.isReasoningModel("deepseek-ai/DeepSeek-R1"))
        assertTrue(DomesticAiRepository.isReasoningModel("Qwen/QwQ-32B"))
        assertFalse(DomesticAiRepository.isReasoningModel("deepseek-ai/DeepSeek-V3"))
    }

    @Test
    fun expandedMandarinSyllablesHaveAccurateCharactersWithoutWrongPronunciations() {
        val han = SmartTypingEngine.getChineseCandidates("han", emptyMap(), prefs)
        assertTrue(han.any { it.text == "汉" } && han.any { it.text == "寒" })
        assertFalse("han must not suggest 看", han.any { it.text == "看" })
        assertTrue(han.none { it.isAutoFixed })

        val zhao = SmartTypingEngine.getChineseCandidates("zhao", emptyMap(), prefs)
        assertTrue(zhao.any { it.text == "找" } && zhao.any { it.text == "照" })
        assertFalse("zhao must not suggest 早", zhao.any { it.text == "早" })

        val lve = SmartTypingEngine.getChineseCandidates("lve", emptyMap(), prefs)
        assertTrue(lve.any { it.text == "略" })

        val nve = SmartTypingEngine.getChineseCandidates("nve", emptyMap(), prefs)
        assertTrue(nve.any { it.text == "虐" })
    }

    @Test
    fun dpSegmentationAndApostropheWorkWithoutFalseTypos() {
        val yishang = SmartTypingEngine.getChineseCandidates("yishang", emptyMap(), prefs)
        assertEquals("以上", yishang.first().text)
        assertTrue(yishang.none { it.isAutoFixed })

        val shijie = SmartTypingEngine.getChineseCandidates("shijie", emptyMap(), prefs)
        assertEquals("世界", shijie.first().text)
        assertTrue(shijie.none { it.isAutoFixed })

        val zhujue = SmartTypingEngine.getChineseCandidates("zhujue", emptyMap(), prefs)
        assertEquals("主角", zhujue.first().text)
        assertTrue(zhujue.none { it.isAutoFixed })

        val xiake = SmartTypingEngine.getChineseCandidates("xiake", emptyMap(), prefs)
        assertEquals("下课", xiake.first().text)
        assertTrue("Valid Pinyin xiake must never trigger typo fix", xiake.none { it.isAutoFixed })

        val xiangei = SmartTypingEngine.getChineseCandidates("xiangei", emptyMap(), prefs)
        assertTrue(xiangei.any { it.text == "先给" || it.text == "现给" || it.text == "献给" })
        assertTrue(xiangei.none { it.isAutoFixed })

        val xian = SmartTypingEngine.getChineseCandidates("xian", emptyMap(), prefs)
        assertTrue(xian.first().text in listOf("先", "现", "线", "显"))

        val xiAn = SmartTypingEngine.getChineseCandidates("xi'an", emptyMap(), prefs)
        assertEquals("西安", xiAn.first().text)
        assertTrue(xiAn.none { it.isAutoFixed })
    }

    @Test
    fun multiSyllableInputProducesStepByStepPartialPrefixCandidates() {
        val candidates = SmartTypingEngine.getChineseCandidates("shijiehenmeihao", emptyMap(), prefs)
        val phrasePrefix = candidates.firstOrNull { it.text == "世界" }
        assertTrue("Expected partial phrase '世界' in candidates", phrasePrefix != null)
        assertEquals(6, phrasePrefix?.consumedLength)

        val singlePrefix = candidates.firstOrNull { it.text == "世" }
        assertTrue("Expected first-syllable char '世' in candidates", singlePrefix != null)
        assertEquals(3, singlePrefix?.consumedLength)

        val fullSentence = candidates.firstOrNull { it.text == "世界很美好" }
        assertTrue("Expected full sentence '世界很美好' in candidates", fullSentence != null)
        assertEquals(0, fullSentence?.consumedLength)
    }

    @Test
    fun bugFixesForMissedLetterShorthandNoiseCombosAndBoundaries() {
        // Missed letter on partial-valid prefix: "niho" -> "你好"
        val niho = SmartTypingEngine.getChineseCandidates("niho", emptyMap(), prefs)
        assertTrue("Expected '你好' for missed-letter 'niho'", niho.any { it.text == "你好" && it.isAutoFixed })

        // Shorthand initials should not get corrupted by unrelated neighbor typo noise
        val srf = SmartTypingEngine.getChineseCandidates("srf", emptyMap(), prefs)
        assertEquals("输入法", srf.first().text)
        assertTrue("Shorthand 'srf' should not emit bogus auto-fix suggestions", srf.none { it.isAutoFixed })

        // Multi-syllable exact phrase still keeps alternative char combos
        val yishang = SmartTypingEngine.getChineseCandidates("yishang", emptyMap(), prefs)
        assertEquals("以上", yishang.first().text)
        assertTrue(
            "Expected multi-syllable alternative combos alongside '以上'",
            yishang.any { it.text.length == 2 && it.text != "以上" && it.consumedLength == 0 },
        )

        // Leading syllable boundary on "xinan" -> "西南" plus clean leading splits
        val xinan = SmartTypingEngine.getChineseCandidates("xinan", emptyMap(), prefs)
        assertEquals("西南", xinan.first().text)
        assertTrue(xinan.any { it.text == "西" && it.consumedLength == 2 })
    }

    @Test
    fun wordFrequencyTwoSelectionsPromoteToFirstAndBuzzwordsStayBehind() {
        // Rule 1: 1 click on "市" moves it up without dethroning #1; 2 clicks puts "市" at #1
        val onePick = mapOf("shi" to mapOf("市" to com.example.engine.WordFreqEntry(count = 1, lastUsedSeq = 10L)))
        val shiAfterOne = SmartTypingEngine.getChineseCandidates("shi", emptyMap(), prefs, wordFrequencies = onePick)
        assertEquals("是", shiAfterOne.first().text)
        assertTrue(shiAfterOne.indexOfFirst { it.text == "市" } in 1..2)

        val twoPicks = mapOf("shi" to mapOf("市" to com.example.engine.WordFreqEntry(count = 2, lastUsedSeq = 20L)))
        val shiAfterTwo = SmartTypingEngine.getChineseCandidates("shi", emptyMap(), prefs, wordFrequencies = twoPicks)
        assertEquals("市", shiAfterTwo.first().text)

        // Rule 3: Everyday words & user common words must always outrank internet buzzwords
        val defaultZhenxiang = SmartTypingEngine.getChineseCandidates("zhenxiang", emptyMap(), prefs)
        val idxNormal = defaultZhenxiang.indexOfFirst { it.text == "真相" }
        val idxBuzz = defaultZhenxiang.indexOfFirst { it.text == "真香" }
        assertTrue("Expected 真相 before 真香", idxNormal in 0 until idxBuzz)

        val tieFreq = mapOf(
            "zhenxiang" to mapOf(
                "真相" to com.example.engine.WordFreqEntry(count = 2, lastUsedSeq = 10L),
                "真香" to com.example.engine.WordFreqEntry(count = 2, lastUsedSeq = 99L),
            ),
        )
        val zhenxiangTie = SmartTypingEngine.getChineseCandidates("zhenxiang", emptyMap(), prefs, wordFrequencies = tieFreq)
        assertEquals("真相", zhenxiangTie.first().text)

        val moyuFreq = mapOf(
            "moyu" to mapOf(
                "魔域" to com.example.engine.WordFreqEntry(count = 2, lastUsedSeq = 30L),
                "摸鱼" to com.example.engine.WordFreqEntry(count = 1, lastUsedSeq = 40L),
            ),
        )
        val moyu = SmartTypingEngine.getChineseCandidates("moyu", emptyMap(), prefs, wordFrequencies = moyuFreq)
        assertEquals("魔域", moyu.first().text)
        assertTrue(moyu.indexOfFirst { it.text == "墨鱼" } < moyu.indexOfFirst { it.text == "摸鱼" })

        // Swipe-up punctuation map
        assertEquals("！", com.example.engine.KeySwipeSymbols.forKey("q", isChinese = true))
        assertEquals("。", com.example.engine.KeySwipeSymbols.forKey("n", isChinese = true))
        assertEquals("!", com.example.engine.KeySwipeSymbols.forKey("q", isChinese = false))
    }

    @Test
    fun rimeDictParserAndImportedLexiconSupportShorthandAndDpSegmentation() {
        val sampleRimeAndTxt = """
            # Rime header
            ---
            name: test_custom
            version: "1.0"
            sort: by_weight
            ...
            你好世界	ni hao shi jie	1200
            萧炎	xiao yan	1100
            jk=接口联调
            转身离开
        """.trimIndent()

        val parsed = com.example.engine.RimeDictParser.parse(sampleRimeAndTxt, sourceTag = "测试词库")
        assertEquals(4, parsed.size)
        val index = com.example.engine.ImportedLexiconIndex.fromEntries(parsed)
        assertEquals("你好世界", index.findPinyinPrefix("nihao").first().word)
        assertTrue(index.findPinyinPrefix("nihaoshijie").isEmpty())
        val rankedPrefixIndex = com.example.engine.ImportedLexiconIndex.fromEntries(
            listOf(
                com.example.engine.ImportedLexEntry("低权重词", "nihaodi", "nhd", "64423", 10),
                com.example.engine.ImportedLexEntry("高权重词", "nihaogao", "nhg", "64426", 900),
            ),
        )
        assertEquals("高权重词", rankedPrefixIndex.findPinyinPrefix("nihao").first().word)
        assertEquals(1, rankedPrefixIndex.findPinyinPrefix("nihao", limit = 1).size)

        // Full pinyin lookup
        val fullPy = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "nihaoshijie",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertEquals("你好世界", fullPy.first().text)

        // Imported multi-syllable phrases remain discoverable before the full Pinyin is typed.
        val importedPrefix = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "nihao",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertTrue(
            "Expected imported phrase completion for the Pinyin prefix 'nihao'",
            importedPrefix.any { it.text == "你好世界" && it.matchedInput == "nihaoshijie" },
        )

        // A longer unfinished prefix should use the same index rather than a full scan.
        val longerPrefix = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "nihaos",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertTrue(
            "Expected imported phrase completion for the longer prefix 'nihaos'",
            longerPrefix.any { it.text == "你好世界" && it.matchedInput == "nihaoshijie" },
        )

        // Shorthand initials lookup ("打首字母秒出") without bogus typo noise
        val nhsj = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "nhsj",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertEquals("你好世界", nhsj.first().text)
        assertTrue(nhsj.none { it.isAutoFixed })

        val xy = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "xy",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertTrue(xy.any { it.text == "萧炎" })

        val jk = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "jk",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertTrue(jk.any { it.text == "接口联调" })

        // DP sentence segmentation combines imported character name + plain Chinese word
        val sentence = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "xiaoyanzhuanshenlikai",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = index,
        )
        assertEquals("萧炎转身离开", sentence.first().text)

        // Export back to valid Rime YAML
        val exported = com.example.engine.RimeDictParser.toRimeYaml(parsed, "test_export")
        assertTrue(exported.contains("name: test_export"))
        assertTrue(exported.contains("你好世界\tnihaoshijie\t1200"))
    }

    @Test
    fun rimeIceStreamingParserRetainsTopWeightedEntriesAndMirrorsAreValid() {
        val raw = """
            # Rime dictionary
            ---
            name: base
            version: "2026-01-01"
            sort: by_weight
            ...
            阿门	a men	10
            安稳	an wen	20
            最棒	zui bang	9000
            中国	zhong guo	12000
        """.trimIndent()

        // Cap maxEntries = 2 -> min-heap streaming must keep top-2 weighted entries ("中国", "最棒") from the tail
        val topTwo = raw.reader().buffered().use { reader ->
            com.example.engine.RimeDictParser.parseReader(
                reader = reader,
                sourceTag = "雾凇基础",
                maxEntries = 2,
            )
        }
        assertEquals(listOf("中国", "最棒"), topTwo.map { it.word })

        val mirrors = com.example.data.RimeIceSyncRepository.mirrorUrlsFor("cn_dicts/base.dict.yaml")
        assertTrue(mirrors.any { it.second.contains("cdn.jsdelivr.net/gh/iDvel/rime-ice@main/cn_dicts/base.dict.yaml") })
        assertTrue(mirrors.any { it.second.contains("raw.githubusercontent.com/iDvel/rime-ice/main/cn_dicts/base.dict.yaml") })

        // Verify 8105 rare single chars do not override core top char "是" under "shi"
        val rimeChars = com.example.engine.RimeDictParser.parse("邿\tshi\t99999\n事实\tshi shi\t50000", "雾凇8105")
        val idx = com.example.engine.ImportedLexiconIndex.fromEntries(rimeChars)
        val shiCands = SmartTypingEngine.getChineseCandidates("shi", emptyMap(), prefs, importedLexicon = idx)
        assertEquals("是", shiCands.first().text)
        assertTrue(shiCands.any { it.text == "邿" })
    }

    @Test
    fun userDbTuningSuppressAndPinRulesWorkAcrossFullAndShorthand() {
        val suppressedMap = mapOf(
            "zhenxiang" to mapOf(
                "真香" to com.example.engine.WordFreqEntry(
                    count = com.example.engine.WordFreqEntry.SUPPRESSED_COUNT,
                    lastUsedSeq = 50L,
                ),
            ),
            "shi" to mapOf(
                "世" to com.example.engine.WordFreqEntry(count = 5, lastUsedSeq = 60L),
            ),
        )

        val fullCands = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "zhenxiang",
            customShortcuts = emptyMap(),
            prefs = prefs,
            wordFrequencies = suppressedMap,
        )
        assertFalse("Suppressed word '真香' must be hidden", fullCands.any { it.text == "真香" })

        val rimeIdx = com.example.engine.ImportedLexiconIndex.fromEntries(
            com.example.engine.RimeDictParser.parse("真香\tzhen xiang\t1000", "热词"),
        )
        val shortCands = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "zx",
            customShortcuts = emptyMap(),
            prefs = prefs,
            wordFrequencies = suppressedMap,
            importedLexicon = rimeIdx,
        )
        assertFalse("Suppressed word '真香' must also be hidden under shorthand 'zx'", shortCands.any { it.text == "真香" })

        val shiCands = SmartTypingEngine.getChineseCandidates(
            rawBuffer = "shi",
            customShortcuts = emptyMap(),
            prefs = prefs,
            wordFrequencies = suppressedMap,
        )
        assertEquals("世", shiCands.first().text)
    }

    @Test
    fun autoPairBracketsQuotesAndNoBookTitleMarks() {
        // Ensure book title marks 《 and 》 are completely removed from all swipe keys
        for (c in 'a'..'z') {
            val chSym = com.example.engine.KeySwipeSymbols.forKey(c.toString(), isChinese = true)
            assertFalse("Key $c must not map to 《, 》, or 「」", chSym == "《" || chSym == "》" || chSym == "「」")
        }
        assertEquals("[]", com.example.engine.KeySwipeSymbols.forKey("z", isChinese = true))
        assertEquals("♡", com.example.engine.KeySwipeSymbols.forKey("x", isChinese = true))
        assertEquals("%", com.example.engine.KeySwipeSymbols.forKey("y", isChinese = true))
        assertEquals("“”", com.example.engine.KeySwipeSymbols.forKey("e", isChinese = true))
        assertEquals("（）", com.example.engine.KeySwipeSymbols.forKey("t", isChinese = true))
        assertEquals("【】", com.example.engine.KeySwipeSymbols.forKey("c", isChinese = true))

        // Pressing either left OR right bracket/quote emits the full pair with cursorBack = 1
        assertEquals("“”" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("“"))
        assertEquals("“”" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("”"))
        assertEquals("（）" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("（"))
        assertEquals("（）" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("）"))
        assertEquals("【】" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("【"))
        assertEquals("【】" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("】"))
        assertEquals("()" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair(")"))
        assertEquals("[]" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("]"))
        assertEquals("{}" to 1, com.example.engine.KeySwipeSymbols.resolveAutoPair("}"))
    }

    @Test
    fun emailDomainAutocompleteSurfacesAndFiltersDomains() {
        val all = SmartTypingEngine.getEmailDomainCandidates("alice@")
        assertTrue(all.isNotEmpty())
        assertEquals("@qq.com", all[0].text)
        assertEquals("qq.com", all[0].matchedInput)
        assertTrue(all[0].isPrediction)
        assertTrue(all.any { it.text == "@163.com" })
        assertTrue(all.any { it.text == "@gmail.com" })

        val filtered = SmartTypingEngine.getEmailDomainCandidates("alice@gm")
        assertEquals(listOf("@gmail.com"), filtered.map { it.text })
        assertEquals("ail.com", filtered.first().matchedInput)

        assertTrue(SmartTypingEngine.getEmailDomainCandidates("alice@gmail.com").isEmpty())
        assertTrue(SmartTypingEngine.getEmailDomainCandidates("alice@ ").isEmpty())
        assertTrue(SmartTypingEngine.getEmailDomainCandidates("hello").isEmpty())
    }

    @Test
    fun singleInitialLookupExpandsBeyondStarterWords() {
        val x = SmartTypingEngine.getChineseCandidates("x", emptyMap(), prefs)
        assertTrue("x should include more than the ten starter characters", x.count { it.text.length == 1 && it.text[0] in '\u4e00'..'\u9fff' } > 10)
        assertTrue("x should include characters discovered from the full Pinyin lexicon", x.any { it.text == "许" })
        assertTrue("x should expose a broad candidate list instead of stopping at the default top-K", x.size > 36)
    }

    @Test
    fun segmentedInitialsKeepChineseCandidatesWhenFinalChunkIsIncomplete() {
        val candidates = SmartTypingEngine.getChineseCandidates("x'c'mmm", emptyMap(), prefs)
        assertTrue("The first initial should expose selectable Chinese characters", candidates.any {
            it.text.any { ch -> ch in '\u4e00'..'\u9fff' } && it.consumedLength == 1
        })
        assertTrue("The first initial should include full-lexicon characters such as 许", candidates.any {
            it.text == "许" && it.consumedLength == 1
        })
        assertTrue("The second initial should remain visible beside the first segment", candidates.any {
            it.text.any { ch -> ch in '\u4e00'..'\u9fff' } && it.consumedLength == 3
        })
        val remaining = SmartTypingEngine.getChineseCandidates("c'mmm", emptyMap(), prefs)
        assertTrue("The next initial should remain selectable after committing the first segment", remaining.any {
            it.text.any { ch -> ch in '\u4e00'..'\u9fff' } && it.consumedLength == 1
        })
    }

    @Test
    fun everySinglePinyinInitialProducesChineseCandidates() {
        for ((key, expectedWords) in com.example.engine.PinyinLexicon.singleInitialChars) {
            val candidates = SmartTypingEngine.getChineseCandidates(key.toString(), emptyMap(), prefs)
            assertTrue(
                "Single-key input '$key' should show Chinese candidates",
                candidates.any { it.text in expectedWords },
            )
            assertTrue(
                "Single-key input '$key' should not show raw Latin as its only candidate",
                candidates.any { it.text.any { ch -> ch in '\u4e00'..'\u9fff' } },
            )
        }
    }
    @Test
    fun expandedPolyphonicPhraseReadingsCoverCommonWords() {
        val readings = mapOf(
            "重庆市" to "chongqingshi",
            "重新开始" to "chongxinkaishi",
            "银行家" to "yinhangjia",
            "行业" to "hangye",
            "旅行" to "lvxing",
            "成长" to "chengzhang",
            "校长" to "xiaozhang",
            "乐器" to "yueqi",
            "快乐" to "kuaile",
            "薄荷" to "bohe",
            "处理" to "chuli",
            "给予" to "jiyu",
            "给力" to "geili",
            "还钱" to "huanqian",
            "还是" to "haishi",
            "参差" to "cenci",
            "人参" to "renshen",
            "便宜" to "pianyi",
            "方便" to "fangbian",
            "数字" to "shuzi",
            "着急" to "zhaoji",
            "着重" to "zhuozhong",
            "朝阳" to "chaoyang",
            "朝气" to "zhaoqi",
            "厦门" to "xiamen",
            "强迫" to "qiangpo",
            "倔强" to "juejiang",
            "出差" to "chuchai",
            "差使" to "chaishi",
            "落枕" to "laozhen",
            "藏起来" to "cangqilai",
        )
        readings.forEach { (word, expected) ->
            assertEquals("Incorrect phrase reading for $word", expected, com.example.engine.RimeDictParser.inferPinyinForChinese(word))
        }
    }

    @Test
    fun plainWordListImportIncludesUnambiguousSingleCharacters() {
        val parsed = com.example.engine.RimeDictParser.parse(
            listOf("我", "你", "好", "重").joinToString("\n"),
            sourceTag = "test",
        )
        val byWord = parsed.associateBy { it.word }
        assertEquals("wo", byWord["我"]?.pinyin)
        assertEquals("ni", byWord["你"]?.pinyin)
        assertEquals("hao", byWord["好"]?.pinyin)
        assertFalse("Ambiguous single character must not be guessed", "重" in byWord)
    }

    @Test
    fun plainWordListImportBuildsInitialsFromResolvedPhrasePinyin() {
        val rawWords = listOf("重庆", "银行", "旅行", "厦门").joinToString("\n")
        val parsed = com.example.engine.RimeDictParser.parse(rawWords, sourceTag = "test")
        val byWord = parsed.associateBy { it.word }
        assertEquals("chongqing", byWord["重庆"]?.pinyin)
        assertEquals("cq", byWord["重庆"]?.initials)
        assertEquals("yinhang", byWord["银行"]?.pinyin)
        assertEquals("yh", byWord["银行"]?.initials)
        assertEquals("lvxing", byWord["旅行"]?.pinyin)
        assertEquals("lx", byWord["旅行"]?.initials)
        assertEquals("xiamen", byWord["厦门"]?.pinyin)
        assertEquals("xm", byWord["厦门"]?.initials)
        assertFalse(parsed.any { it.word == "重" })
    }

    @Test
    fun plainWordListImportDoesNotGuessPolyphonicReadings() {
        assertEquals("chongqing", com.example.engine.RimeDictParser.inferPinyinForChinese("重庆"))
        assertEquals("yinhang", com.example.engine.RimeDictParser.inferPinyinForChinese("银行"))
        assertEquals("zhuanshenlikai", com.example.engine.RimeDictParser.inferPinyinForChinese("转身离开"))

        // Without a phrase-level reading, an ambiguous character must not be assigned
        // whichever pronunciation happened to appear first in the syllable table.
        assertEquals("", com.example.engine.RimeDictParser.inferPinyinForChinese("重"))
        assertEquals("", com.example.engine.RimeDictParser.inferPinyinForChinese("行"))
    }

}


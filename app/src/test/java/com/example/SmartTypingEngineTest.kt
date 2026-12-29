package com.example

import com.example.engine.SmartTypingEngine
import com.example.engine.TypingPreferences
import org.junit.Assert.assertEquals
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
}

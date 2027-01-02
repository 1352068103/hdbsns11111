package com.example

import android.app.Application
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.example.data.AiProvider
import com.example.data.DomesticAiRepository
import com.example.data.LocalSecretCipher
import com.example.data.NovelPrefsStore
import com.example.data.PrefsManager
import com.example.data.WordFrequencyStore
import com.example.engine.WordFreqEntry
import com.example.ime.ZhiJianInputMethodService
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppSmokeRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityRendersAndNavigatesAllTabs() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_layout_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("key_j").performClick()
        composeRule.onNodeWithTag("key_i").performClick()
        composeRule.onNodeWithTag("key_n").performClick()
        composeRule.onNodeWithTag("key_space").performClick()

        composeRule.onNodeWithTag("nav_novel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("novel_punc_p_comma").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_chat").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_dict").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("open_setup_card").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("setup_back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_lab").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun secretStorageAndLiveModelSyncWorkInPrefsManager() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val writerPrefs = PrefsManager(app)
        val readerPrefs = PrefsManager(app)

        assertTrue(writerPrefs.saveApiKey(AiProvider.SILICONFLOW, "sk-test-123456"))
        assertEquals("sk-test-123456", readerPrefs.readApiKey(AiProvider.SILICONFLOW))
        assertTrue(writerPrefs.hasApiKey(AiProvider.SILICONFLOW))

        writerPrefs.setCustomModel(AiProvider.SILICONFLOW, "Qwen/Qwen2.5-72B-Instruct")
        assertEquals(
            "Qwen/Qwen2.5-72B-Instruct",
            readerPrefs.readModelName(AiProvider.SILICONFLOW),
        )

        writerPrefs.clearApiKey(AiProvider.SILICONFLOW)
        assertFalse(writerPrefs.hasApiKey(AiProvider.SILICONFLOW))
        assertEquals("", LocalSecretCipher.decrypt("v1:invalid-corrupted-entry"))
    }

    @Test
    fun wordFrequencyStoreMergesWritesAcrossSeparateImeAndAppInstances() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val appStore = WordFrequencyStore(app)
        appStore.clearAll()
        val imeStore = WordFrequencyStore(app)

        appStore.recordSelection(listOf("nihao"), "你好")
        imeStore.recordSelection(listOf("zaijian"), "再见")
        appStore.recordSelection(listOf("nihao"), "你好")

        val verifier = WordFrequencyStore(app)
        val snapshot = verifier.getSnapshot()
        assertEquals(2, snapshot["nihao"]?.get("你好")?.count)
        assertEquals(1, snapshot["zaijian"]?.get("再见")?.count)

        verifier.clearAll()
    }

    @Test
    fun pinWordBreaksExistingTiesAndSuppressionSyncsAcrossInstances() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val writer = WordFrequencyStore(app)
        writer.clearAll()
        writer.recordSelection(listOf("ceshi"), "测试")
        writer.recordSelection(listOf("ceshi"), "测验")

        val ime = WordFrequencyStore(app)
        ime.pinWord(listOf("ceshi"), "测验")
        val afterPin = WordFrequencyStore(app).getSnapshot()["ceshi"].orEmpty()
        assertTrue(afterPin.getValue("测验").count > afterPin.getValue("测试").count)

        ime.suppressWord(listOf("ceshi"), "测试")
        val afterSuppress = WordFrequencyStore(app).getSnapshot()["ceshi"].orEmpty()
        assertEquals(WordFreqEntry.SUPPRESSED_COUNT, afterSuppress.getValue("测试").count)

        writer.removeEntry("ceshi", "测试")
        val afterRemove = WordFrequencyStore(app).getSnapshot()["ceshi"].orEmpty()
        assertFalse(afterRemove.containsKey("测试"))
        assertTrue(afterRemove.containsKey("测验"))
        writer.clearAll()
    }

    @Test
    fun apostrophePhraseFrequencyKeysStayConsistentAcrossPinAndSuppress() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = WordFrequencyStore(app)
        store.clearAll()

        store.recordSelection(listOf("xi'an"), "西安")
        store.pinWord(listOf("xi'an"), "西安")
        assertTrue((store.getSnapshot()["xi'an"]?.get("西安")?.count ?: 0) >= 2)
        assertFalse(store.getSnapshot().containsKey("xian"))

        store.suppressWord(listOf("xi'an"), "西安")
        assertEquals(
            WordFreqEntry.SUPPRESSED_COUNT,
            store.getSnapshot()["xi'an"]?.get("西安")?.count,
        )
        assertFalse(store.getSnapshot().containsKey("xian"))

        store.removeEntry("xi'an", "西安")
        assertFalse(store.getSnapshot().containsKey("xi'an"))
        store.clearAll()
    }

    @Test
    fun novelStoreTracksExternalSyncVersionOnlyOnExternalOrChapterOps() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = NovelPrefsStore(app)
        val v0 = store.state.value.syncVersion

        store.updateActiveChapter(body = "林渊推开石门")
        assertEquals(v0, store.state.value.syncVersion)

        store.appendToActiveChapter("风声呼啸而来。")
        assertEquals(v0 + 1, store.state.value.syncVersion)
        assertTrue(store.state.value.activeChapter.body.contains("林渊推开石门"))
        assertTrue(store.state.value.activeChapter.body.contains("风声呼啸而来。"))
    }

    @Test
    fun domesticAiRepositoryParsesThinkPrefixedJson() {
        val raw = """
            <think>思考过程</think>
            ```json
            {"correctedText": "今天打字太快了", "hasChanges": true}
            ```
        """.trimIndent()
        val parsed = DomesticAiRepository.parseJsonObject(raw)
        assertEquals("今天打字太快了", parsed.getString("correctedText"))
        assertTrue(parsed.getBoolean("hasChanges"))
    }

    @Test
    fun inputMethodServiceCreatesView() {
        val controller = Robolectric.buildService(ZhiJianInputMethodService::class.java).create()
        val view = controller.get().onCreateInputView()
        assertNotNull(view)
    }

    @Test
    fun viewModelSupportsPartialCandidateSelectionAndApostropheSplit() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = com.example.ui.MainViewModel(app)

        for (ch in "woxiangchi") {
            vm.onKeyPressed(ch.toString())
        }
        val partialPhrase = vm.labState.value.candidates.firstOrNull { it.text == "我想" && it.consumedLength == 7 }
        assertNotNull("Expected partial phrase '我想' with consumedLength == 7", partialPhrase)

        vm.onCandidateSelected(partialPhrase!!)
        assertEquals("我想", vm.labState.value.committedText)
        assertEquals("chi", vm.labState.value.composingBuffer)

        val eatChar = vm.labState.value.candidates.first { it.text == "吃" }
        vm.onCandidateSelected(eatChar)
        assertEquals("我想吃", vm.labState.value.committedText)
        assertEquals("", vm.labState.value.composingBuffer)

        vm.clearDraft()
        for (ch in listOf("x", "i", "'", "a", "n")) {
            vm.onKeyPressed(ch)
        }
        assertEquals("xi'an", vm.labState.value.composingBuffer)
        assertEquals("西安", vm.labState.value.candidates.first().text)
    }

    @Test
    fun pressingPunctuationWhileComposingCommitsTopCandidateFirst() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = com.example.ui.MainViewModel(app)

        for (ch in "nihao") {
            vm.onKeyPressed(ch.toString())
        }
        vm.onKeyPressed("，")

        assertEquals("你好，", vm.labState.value.committedText)
        assertEquals("", vm.labState.value.composingBuffer)
    }

    @Test
    fun inputMethodServiceHandlesPasswordAndNumericEditorInfoSafely() {
        val controller = Robolectric.buildService(ZhiJianInputMethodService::class.java).create()
        val service = controller.get()
        val view = service.onCreateInputView()
        assertNotNull(view)

        val passwordInfo = android.view.inputmethod.EditorInfo().apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        service.onStartInputView(passwordInfo, false)

        val numberInfo = android.view.inputmethod.EditorInfo().apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        service.onStartInputView(numberInfo, false)

        service.onFinishInputView(false)
        controller.destroy()
    }

    @Test
    fun wordFrequencyPersistsAcrossRestartAndEnforcesTwoPickAndBuzzwordRules() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm1 = com.example.ui.MainViewModel(app)
        vm1.clearWordFrequencies()

        // Pick "师姐" twice under "shijie"
        repeat(2) {
            for (ch in "shijie") vm1.onKeyPressed(ch.toString())
            val shijieCand = vm1.labState.value.candidates.first { it.text == "师姐" }
            vm1.onCandidateSelected(shijieCand)
        }

        // Simulate app restart with a fresh MainViewModel instance
        val vm2 = com.example.ui.MainViewModel(app)
        for (ch in "shijie") vm2.onKeyPressed(ch.toString())
        assertEquals("师姐", vm2.labState.value.candidates.first().text)

        // Pick common word "真相" under "zhenxiang" and verify buzzword "真香" stays behind
        vm2.clearDraft()
        for (ch in "zhenxiang") vm2.onKeyPressed(ch.toString())
        val normalCand = vm2.labState.value.candidates.first { it.text == "真相" }
        vm2.onCandidateSelected(normalCand)

        for (ch in "zhenxiang") vm2.onKeyPressed(ch.toString())
        val after = vm2.labState.value.candidates
        assertEquals("真相", after.first().text)
        assertTrue(after.indexOfFirst { it.text == "真相" } < after.indexOfFirst { it.text == "真香" })

        vm2.clearWordFrequencies()
    }

    @Test
    fun swipeUpOnLetterKeyInputsPunctuationAndOpensFreqTab() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_n").performClick()
        composeRule.onNodeWithTag("key_i").performClick()
        composeRule.onNodeWithTag("key_h").performClick()
        composeRule.onNodeWithTag("key_a").performClick()
        composeRule.onNodeWithTag("key_o").performClick()
        composeRule.onNodeWithTag("key_n").performTouchInput {
            swipeUp(startY = centerY, endY = top - 80f)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_dict").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_word_freq").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_tune_word_button").assertExists()
        composeRule.onNodeWithTag("tab_imported_lex").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_rime_ice_button").assertExists()
    }

    @Test
    fun userDbAutoLearnsMultiStepPhrasesAndMountsStarterPacks() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm1 = com.example.ui.MainViewModel(app)
        vm1.clearWordFrequencies()

        // Step-by-step construct "林渊" from "linyuan" twice -> UserDB auto-learns & promotes it
        repeat(2) {
            vm1.clearDraft()
            for (ch in "linyuan") vm1.onKeyPressed(ch.toString())
            val firstChar = vm1.labState.value.candidates.first { it.text == "林" && it.consumedLength == 3 }
            vm1.onCandidateSelected(firstChar)
            val secondChar = vm1.labState.value.candidates.first { it.text == "渊" }
            vm1.onCandidateSelected(secondChar)
            assertEquals("林渊", vm1.labState.value.committedText)
        }

        // Verify persistence after restart
        val vm2 = com.example.ui.MainViewModel(app)
        for (ch in "linyuan") vm2.onKeyPressed(ch.toString())
        assertEquals("林渊", vm2.labState.value.candidates.first().text)

        // Verify starter pack mount + shorthand lookup ("xy" -> "萧炎") + paste import + yaml export
        val novelPack = com.example.data.ImportedLexiconStore.starterPacks.first { it.id == "novel_xianxia" }
        val added = vm2.installStarterPack(novelPack)
        assertTrue(added > 0)

        vm2.clearDraft()
        for (ch in "xy") vm2.onKeyPressed(ch.toString())
        assertTrue(vm2.labState.value.candidates.any { it.text == "萧炎" })

        val customCount = vm2.importLexiconText("jm=剑鸣九霄", "测试导入")
        assertEquals(1, customCount)
        vm2.clearDraft()
        for (ch in "jm") vm2.onKeyPressed(ch.toString())
        assertTrue(vm2.labState.value.candidates.any { it.text == "剑鸣九霄" })

        // Verify applyRimeIceSync persists rimeIceMeta and makes entries available across store reload
        val rimeEntries = com.example.engine.RimeDictParser.parse("雾凇词库\twu song ci ku\t8888", com.example.data.RimeIceTable.BASE.sourceTag)
        val summary = com.example.data.RimeIceSyncSummary(
            totalImportedEntries = rimeEntries.size,
            syncedTables = listOf(com.example.data.RimeIceTable.BASE),
            usedMirror = "jsDelivr CDN",
            syncedAtMillis = 1767200000000L,
        )
        vm2.importedLexiconStore.applyRimeIceSync(rimeEntries, summary)
        val freshStore = com.example.data.ImportedLexiconStore(app)
        assertEquals("jsDelivr CDN", freshStore.rimeIceMeta.value.lastMirror)
        assertTrue(freshStore.getSnapshot().byInitials["wsck"].orEmpty().any { it.word == "雾凇词库" })

        assertTrue(vm2.exportLexiconYaml().contains("剑鸣九霄"))

        vm2.clearWordFrequencies()
        vm2.uninstallStarterPack(novelPack)
    }

    @Test
    fun activeUserDbTuningPinSuppressAndRestorePersistsAcrossRestart() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm1 = com.example.ui.MainViewModel(app)
        vm1.clearWordFrequencies()
        vm1.clearDraft()

        // 1) Pin a lower-ranked word "事" under "shi" directly to #1 in one action
        for (ch in "shi") vm1.onKeyPressed(ch.toString())
        val targetCand = vm1.labState.value.candidates.first { it.text == "事" }
        vm1.pinCandidate(targetCand)
        assertEquals("事", vm1.labState.value.candidates.first().text)

        // 2) Suppress an unwanted word "真香" under "zhenxiang"
        vm1.clearDraft()
        for (ch in "zhenxiang") vm1.onKeyPressed(ch.toString())
        val suppressTarget = vm1.labState.value.candidates.first { it.text == "真香" }
        vm1.suppressCandidate(suppressTarget)
        assertFalse(vm1.labState.value.candidates.any { it.text == "真香" })

        // 3) Verify both pin & suppress persist after simulated restart
        val vm2 = com.example.ui.MainViewModel(app)
        for (ch in "shi") vm2.onKeyPressed(ch.toString())
        assertEquals("事", vm2.labState.value.candidates.first().text)

        vm2.clearDraft()
        for (ch in "zhenxiang") vm2.onKeyPressed(ch.toString())
        assertFalse(vm2.labState.value.candidates.any { it.text == "真香" })
        assertTrue(vm2.learnedWordStats.value.any { it.pinyinKey == "zhenxiang" && it.word == "真香" && it.isSuppressed })

        // 4) Restore suppressed word via boostWordFrequency
        vm2.boostWordFrequency("zhenxiang", "真香")
        assertTrue(vm2.labState.value.candidates.any { it.text == "真香" })

        vm2.clearWordFrequencies()
    }

    @Test
    fun symbolPickerOpensDirectlyAndNumpadRemainsAccessible() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_symbols").performClick()
        composeRule.waitForIdle()
        // 123 now opens the full categorized symbol picker directly.
        composeRule.onNodeWithTag("key_back_to_numpad").assertExists()
        composeRule.onNodeWithTag("numpad_grid").assertDoesNotExist()
        // The secondary 123 key still opens the numeric keypad.
        composeRule.onNodeWithTag("key_back_to_numpad").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("numpad_grid").assertExists()
        composeRule.onNodeWithTag("key_num_1").performClick()
        composeRule.onNodeWithTag("key_num_5").performClick()
        composeRule.onNodeWithTag("key_num_0").performClick()
        composeRule.onNodeWithTag("key_more_symbols").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_back_to_numpad").assertExists()
        composeRule.onNodeWithTag("key_symbols").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("numpad_grid").assertDoesNotExist()
    }

    @Test
    fun autoPairQuotesAndBracketsPlacesCursorInside() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = com.example.ui.MainViewModel(app)
        vm.clearDraft()

        // Pressing closing quote ” alone still inserts “” and places cursor between them
        vm.onKeyPressed("”")
        assertEquals("“”", vm.labState.value.committedText)
        assertEquals(1, vm.labState.value.cursorBackFromEnd)

        // Next typed Chinese word lands directly inside the quotes
        for (ch in "nihao") vm.onKeyPressed(ch.toString())
        vm.onSpace()
        assertEquals("“你好”", vm.labState.value.committedText)
        assertEquals(1, vm.labState.value.cursorBackFromEnd)
    }

    @Test
    fun emailDomainAutocompleteCompletesWithoutDuplicatingAt() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = com.example.ui.MainViewModel(app)
        vm.clearDraft()

        // 1. Typing "abc@" surfaces email domain chips and selecting @qq.com appends cleanly
        vm.toggleLanguage() // English mode so letters go directly to committedText
        for (ch in "abc@") vm.onKeyPressed(ch.toString())
        val initialCands = vm.labState.value.candidates
        val qqCand = initialCands.firstOrNull { it.text == "@qq.com" }
        assertTrue("Expected @qq.com candidate after typing @", qqCand != null)
        assertTrue("Expected @gmail.com candidate after typing @", initialCands.any { it.text == "@gmail.com" })
        vm.onCandidateSelected(qqCand!!)
        assertEquals("abc@qq.com", vm.labState.value.committedText)

        // 2. Typing "xyz@g" in Chinese mode (where 'g' stays in composingBuffer) still filters & completes cleanly
        vm.clearDraft()
        for (ch in "xyz@") vm.onKeyPressed(ch.toString())
        vm.toggleLanguage() // Chinese mode so 'g' sits in composingBuffer
        vm.onKeyPressed("g")
        val gmailCand = vm.labState.value.candidates.firstOrNull { it.text == "@gmail.com" }
        assertTrue("Expected @gmail.com candidate for xyz@g", gmailCand != null)
        vm.onCandidateSelected(gmailCand!!)
        assertEquals("xyz@gmail.com", vm.labState.value.committedText)
        assertEquals("", vm.labState.value.composingBuffer)
    }

    @Test
    fun clipboardAndCursorArrowSelectionWorkEndToEnd() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = com.example.ui.MainViewModel(app)
        vm.clearDraft()

        // Populate multi-line text
        vm.setSampleSentenceForAi("第一行文字\n第二行测试")
        assertEquals(0, vm.labState.value.cursorBackFromEnd)

        // Move LEFT twice, toggle Select mode, move LEFT twice -> selects "行测"
        vm.moveCursor(com.example.ui.CursorDirection.LEFT)
        vm.moveCursor(com.example.ui.CursorDirection.LEFT)
        vm.toggleSelectMode()
        vm.moveCursor(com.example.ui.CursorDirection.LEFT)
        vm.moveCursor(com.example.ui.CursorDirection.LEFT)
        val sel = vm.labState.value.activeSelectionRange()
        assertTrue("Expected non-null selection range", sel != null)
        assertEquals("二行", vm.labState.value.committedText.substring(sel!!.first, sel.second))

        // Copy saves selection into clipboard history
        val copied = vm.copySelectedOrAll()
        assertEquals("二行", copied)
        assertEquals("二行", vm.clipboardEntries.value.first().text)

        // Move UP from line 2 to line 1 cleanly (disable select mode first)
        vm.toggleSelectMode()
        vm.moveCursor(com.example.ui.CursorDirection.END)
        vm.moveCursor(com.example.ui.CursorDirection.UP)
        val caretAfterUp = vm.labState.value.committedText.length - vm.labState.value.cursorBackFromEnd
        assertEquals(5, caretAfterUp) // end of "第一行文字" (index 5 before '\n')

        // Home moves to start of current line (index 0), Select All + Cut clears text & records clipboard
        vm.moveCursor(com.example.ui.CursorDirection.HOME)
        assertEquals(0, vm.labState.value.committedText.length - vm.labState.value.cursorBackFromEnd)
        vm.selectAllText()
        val cut = vm.cutSelectedOrAll()
        assertEquals("第一行文字\n第二行测试", cut)
        assertEquals("", vm.labState.value.committedText)

        // Paste restores it cleanly
        vm.pasteClipboardText("二行")
        assertEquals("二行", vm.labState.value.committedText)

        // Pin & clear unpinned preserves pinned clipboard entry
        val pinId = vm.clipboardEntries.value.first { it.text == "二行" }.id
        vm.toggleClipboardPin(pinId)
        vm.clearUnpinnedClipboard()
        assertEquals(listOf("二行"), vm.clipboardEntries.value.map { it.text })
    }

    @Test
    fun toolbarOpensClipboardAndCursorPanels() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_clipboard").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("clipboard_panel").assertExists()
        composeRule.onNodeWithTag("clipboard_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("clipboard_panel").assertDoesNotExist()

        composeRule.onNodeWithTag("toolbar_edit_cursor").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cursor_edit_panel").assertExists()
        composeRule.onNodeWithTag("arrow_up").assertExists()
        composeRule.onNodeWithTag("arrow_down").assertExists()
        composeRule.onNodeWithTag("arrow_left").assertExists()
        composeRule.onNodeWithTag("arrow_right").assertExists()
        composeRule.onNodeWithTag("edit_key_select").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("edit_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cursor_edit_panel").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w800dp-h360dp-land-hdpi")
    fun landscapeCompactHeightKeepsAllRowsAndToolbarVisible() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_clipboard").assertExists()
        composeRule.onNodeWithTag("key_q").assertExists()
        composeRule.onNodeWithTag("key_a").assertExists()
        composeRule.onNodeWithTag("key_z").assertExists()
        composeRule.onNodeWithTag("key_space").assertExists()
        composeRule.onNodeWithTag("key_enter").assertExists()
        composeRule.onNodeWithTag("key_z").performClick()
        composeRule.onNodeWithTag("key_space").performClick()
        composeRule.onNodeWithTag("key_enter").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun mixedShorthandAndFullPinyinDecodesPyzdhennany() {
        val prefs = com.example.engine.TypingPreferences()
        val cands = com.example.engine.SmartTypingEngine.getChineseCandidates(
            rawBuffer = "pyzdhennany",
            customShortcuts = emptyMap(),
            prefs = prefs,
        )
        assertTrue(
            "Expected '拼音真的很难用' in candidates, got: ${cands.take(8).map { it.text }}",
            cands.any { it.text == "拼音真的很难用" },
        )

        val fullCands = com.example.engine.SmartTypingEngine.getChineseCandidates(
            rawBuffer = "pinyinhenhaoyong",
            customShortcuts = emptyMap(),
            prefs = prefs,
        )
        assertEquals("拼音很好用", fullCands.first().text)

        val nhm = com.example.engine.SmartTypingEngine.getChineseCandidates("nhm", emptyMap(), prefs)
        assertEquals("你好吗", nhm.first().text)

        val segmentedNhm = com.example.engine.SmartTypingEngine.getChineseCandidates("n'h'm", emptyMap(), prefs)
        assertTrue(
            "Explicitly segmented initials n'h'm should still produce Chinese shorthand candidates: ${segmentedNhm.take(8).map { it.text }}",
            segmentedNhm.any { it.text == "你好吗" },
        )
        val bzd = com.example.engine.SmartTypingEngine.getChineseCandidates("bzd", emptyMap(), prefs)
        assertEquals("不知道", bzd.first().text)
        val jtm = com.example.engine.SmartTypingEngine.getChineseCandidates("jtm", emptyMap(), prefs)
        assertTrue("Expected '今天吗' in jtm candidates: ${jtm.take(6).map { it.text }}", jtm.any { it.text == "今天吗" })
        val mSingle = com.example.engine.SmartTypingEngine.getChineseCandidates("m", emptyMap(), prefs)
        assertTrue("Expected '吗' in single initial 'm' candidates: ${mSingle.take(6).map { it.text }}", mSingle.any { it.text == "吗" })

        val controller = Robolectric.buildService(ZhiJianInputMethodService::class.java).create()
        val view = controller.get().onCreateInputView()
        val insets = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(
                androidx.core.view.WindowInsetsCompat.Type.navigationBars(),
                androidx.core.graphics.Insets.of(0, 0, 0, 96),
            )
            .build()
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view, insets)
        assertTrue("Expected bottom padding to include navigation bar inset", view.paddingBottom >= 96)
        controller.destroy()
    }

    @Test
    fun bundledLexiconLoads45kEntriesAndSupportsYqAndEverydayPhrases() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = com.example.data.ImportedLexiconStore(app)
        val idx = store.getSnapshot()
        assertTrue("Expected >= 40,000 bundled entries, got ${idx.size}", idx.size >= 40_000)

        val prefs = com.example.engine.TypingPreferences()
        val yqCands = com.example.engine.SmartTypingEngine.getChineseCandidates(
            rawBuffer = "yq",
            customShortcuts = emptyMap(),
            prefs = prefs,
            importedLexicon = idx,
        ).map { it.text }
        assertTrue("Expected '一起' or '以前' in yq candidates: $yqCands", "一起" in yqCands || "以前" in yqCands)

        val cxy = com.example.engine.SmartTypingEngine.getChineseCandidates("chengxuyuan", emptyMap(), prefs, importedLexicon = idx)
        assertEquals("程序员", cxy.first().text)

        val zfb = com.example.engine.SmartTypingEngine.getChineseCandidates("zhifubao", emptyMap(), prefs, importedLexicon = idx)
        assertEquals("支付宝", zfb.first().text)

        val hg = com.example.engine.SmartTypingEngine.getChineseCandidates("huoguo", emptyMap(), prefs, importedLexicon = idx)
        assertEquals("火锅", hg.first().text)

        val nhm = com.example.engine.SmartTypingEngine.getChineseCandidates("nhm", emptyMap(), prefs, importedLexicon = idx)
        assertEquals("你好吗", nhm.first().text)

        val bzd = com.example.engine.SmartTypingEngine.getChineseCandidates("bzd", emptyMap(), prefs, importedLexicon = idx)
        assertEquals("不知道", bzd.first().text)
    }

    @Test
    fun emojiKaomojiCatalogLoadsOfflineUpdatesAndInserts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = com.example.data.EmojiKaomojiStore(app)
        val snap = store.getSnapshot()
        assertTrue("Expected >= 1,800 bundled emojis, got ${snap.meta.emojiCount}", snap.meta.emojiCount >= 1_800)
        assertTrue("Expected >= 1,500 bundled kaomoji, got ${snap.meta.kaomojiCount}", snap.meta.kaomojiCount >= 1_500)
        assertEquals("17.0", snap.meta.emojiVersion)
        assertTrue(snap.emojiCategories.any { it.label == "表情" })
        assertTrue(snap.kaomojiCategories.any { it.label == "可爱" })

        // Verify remote JSON parsers filter multi-line ASCII art and track newest version
        val sampleEmojiJson = """
            [{"slug":"smileys_emotion","emojis":[
              {"emoji":"😀","emoji_version":"1.0","name":"grinning"},
              {"emoji":"🫩","emoji_version":"16.0","name":"face with bags under eyes"}
            ]}]
        """.trimIndent()
        val (ver, parsedEmojis) = com.example.data.EmojiKaomojiSyncRepository.parseEmojiGroupJson(sampleEmojiJson)
        assertEquals("16.0", ver)
        assertEquals(2, parsedEmojis.size)

        val sampleKaoJson = """
            [
              {"text":"(≧▽≦)","categories":["ureshii"]},
              {"text":"line1\nline2","categories":["aa"]},
              {"text":"(≧▽≦)","categories":["ureshii"]},
              {"text":"(=•ω•=)","categories":["animal"]}
            ]
        """.trimIndent()
        val parsedKao = com.example.data.EmojiKaomojiSyncRepository.parseKaomojiJson(sampleKaoJson)
        assertEquals(2, parsedKao.size)

        // Verify remote update persists & suppresses redundant auto-update check
        val now = System.currentTimeMillis()
        store.applyRemoteUpdate(parsedEmojis, ver, parsedKao, "jsDelivr CDN", updatedAtMillis = now)
        val reloaded = com.example.data.EmojiKaomojiStore(app)
        assertEquals("16.0", reloaded.getSnapshot().meta.emojiVersion)
        assertEquals(2, reloaded.getSnapshot().meta.emojiCount)
        assertEquals(2, reloaded.getSnapshot().meta.kaomojiCount)
        assertFalse(reloaded.shouldAutoUpdateNow(now + 1000L))
        assertTrue(reloaded.shouldAutoUpdateNow(now + com.example.data.EmojiKaomojiStore.AUTO_UPDATE_INTERVAL_MS + 1000L))

        // Verify auto-update toggle persists
        reloaded.setAutoUpdateEnabled(false)
        assertFalse(reloaded.shouldAutoUpdateNow(now + com.example.data.EmojiKaomojiStore.AUTO_UPDATE_INTERVAL_MS + 1000L))
        reloaded.setAutoUpdateEnabled(true)

        // Clean up test cache files so other runs use bundled assets
        java.io.File(app.filesDir, "zhijian_emoji_cache.tsv").delete()
        java.io.File(app.filesDir, "zhijian_kaomoji_cache.tsv").delete()

        // Verify live MainActivity toolbar opens emoji/kaomoji panel & switches tabs
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_emoji").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emoji_kaomoji_panel").assertExists()
        composeRule.onNodeWithTag("emoji_grid").assertExists()
        composeRule.onNodeWithTag("emoji_tab_kaomoji").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kaomoji_grid").assertExists()
        composeRule.onNodeWithTag("emoji_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_q").assertExists()
    }

    @Test
    fun importedLexiconMetadataCommitsWithEntriesAcrossStoreInstances() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val storeA = com.example.data.ImportedLexiconStore(app)
        val storeB = com.example.data.ImportedLexiconStore(app)
        val pack = com.example.data.ImportedLexiconStore.starterPacks.first { it.id == "novel_xianxia" }

        storeA.installStarterPack(pack)
        val afterInstall = com.example.data.ImportedLexiconStore(app)
        assertTrue(pack.id in afterInstall.installedPacks.value)
        assertTrue(afterInstall.getSnapshot().entries.any { it.word == "萧炎" })

        storeB.removeSourceTag(pack.sourceTag, pack.id)
        val afterRemove = com.example.data.ImportedLexiconStore(app)
        assertFalse(pack.id in afterRemove.installedPacks.value)
        assertFalse(afterRemove.getSnapshot().entries.any { it.word == "萧炎" })

        val syncedEntries = com.example.engine.RimeDictParser.parse(
            "事务词条\tshi wu ci tiao\t7777",
            com.example.data.RimeIceTable.BASE.sourceTag,
        )
        val summary = com.example.data.RimeIceSyncSummary(
            totalImportedEntries = syncedEntries.size,
            syncedTables = listOf(com.example.data.RimeIceTable.BASE),
            usedMirror = "transaction-test",
            syncedAtMillis = 1767200000000L,
        )
        storeA.applyRimeIceSync(syncedEntries, summary)
        val afterSync = com.example.data.ImportedLexiconStore(app)
        assertEquals("transaction-test", afterSync.rimeIceMeta.value.lastMirror)
        assertTrue(afterSync.getSnapshot().entries.any { it.word == "事务词条" })
    }

    @Test
    fun importedLexiconClearAllCommitsEmptyEntriesAndMetadataAcrossInstances() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val writer = com.example.data.ImportedLexiconStore(app)
        val pack = com.example.data.ImportedLexiconStore.starterPacks.first { it.id == "novel_xianxia" }
        writer.installStarterPack(pack)

        val syncedEntries = com.example.engine.RimeDictParser.parse(
            "清空前词条\\tqing kong qian ci tiao\\t7777",
            com.example.data.RimeIceTable.BASE.sourceTag,
        )
        writer.applyRimeIceSync(
            syncedEntries,
            com.example.data.RimeIceSyncSummary(
                totalImportedEntries = syncedEntries.size,
                syncedTables = listOf(com.example.data.RimeIceTable.BASE),
                usedMirror = "clear-all-test",
                syncedAtMillis = 1767200000000L,
            ),
        )

        writer.clearAll()

        val verifier = com.example.data.ImportedLexiconStore(app)
        assertTrue(verifier.getSnapshot().entries.isEmpty())
        assertTrue(verifier.installedPacks.value.isEmpty())
        assertEquals(com.example.data.RimeIceSyncMeta(), verifier.rimeIceMeta.value)
    }

    @Test
    fun importedLexiconRecoversBackupAfterInterruptedReplacement() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val lexFile = java.io.File(app.filesDir, "zhijian_imported_lexicon.tsv")
        val backupFile = java.io.File(app.filesDir, "zhijian_imported_lexicon.tsv.bak")
        val tmpFile = java.io.File(app.filesDir, "zhijian_imported_lexicon.tsv.tmp")
        val prefs = app.getSharedPreferences("zhijian_imported_meta", android.content.Context.MODE_PRIVATE)
        val wasSeeded = prefs.getBoolean("seeded_v2_bundled", false)
        val originalBytes = if (lexFile.exists()) lexFile.readBytes() else null
        val expectedBytes = originalBytes ?: "恢复词\thui fu ci\thf c\t483\t700\t恢复测试\n".toByteArray(Charsets.UTF_8)

        try {
            backupFile.writeBytes(expectedBytes)
            lexFile.delete()
            tmpFile.writeText("不完整的临时文件", Charsets.UTF_8)
            prefs.edit().putBoolean("seeded_v2_bundled", true).commit()

            com.example.data.ImportedLexiconStore(app)

            assertTrue("Expected the previous lexicon to be restored", lexFile.exists())
            assertArrayEquals(expectedBytes, lexFile.readBytes())
            assertFalse("Recovered backup should be consumed", backupFile.exists())
            assertFalse("Abandoned temporary file should be removed", tmpFile.exists())
        } finally {
            if (originalBytes != null) lexFile.writeBytes(originalBytes) else lexFile.delete()
            backupFile.delete()
            tmpFile.delete()
            prefs.edit().putBoolean("seeded_v2_bundled", wasSeeded).commit()
        }
    }

    @Test
    fun importedLexiconMergesAndDeletesAcrossIndependentStoreInstances() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val storeA = com.example.data.ImportedLexiconStore(app)
        val storeB = com.example.data.ImportedLexiconStore(app)

        // Each instance starts with its own snapshot. The second writer must reload
        // the shared file before merging, otherwise it would erase the first write.
        assertEquals(1, storeA.importRawText("甲词\tjia ci\t900", "并发来源A"))
        assertEquals(1, storeB.importRawText("乙词\tyi ci\t800", "并发来源B"))

        var fresh = com.example.data.ImportedLexiconStore(app)
        assertTrue(fresh.getSnapshot().entries.any { it.word == "甲词" })
        assertTrue(fresh.getSnapshot().entries.any { it.word == "乙词" })

        // Deletion must also operate on the latest disk snapshot, not a stale instance.
        val importedA = storeA.getSnapshot().entries.single { it.word == "甲词" }
        storeA.removeEntry(importedA.pinyin, importedA.word)
        assertEquals(1, storeB.importRawText("丙词\tbing ci\t700", "并发来源C"))

        fresh = com.example.data.ImportedLexiconStore(app)
        assertFalse(fresh.getSnapshot().entries.any { it.word == "甲词" })
        assertTrue(fresh.getSnapshot().entries.any { it.word == "乙词" })
        assertTrue(fresh.getSnapshot().entries.any { it.word == "丙词" })

        storeA.removeSourceTag("并发来源B")
        fresh = com.example.data.ImportedLexiconStore(app)
        assertFalse(fresh.getSnapshot().entries.any { it.word == "乙词" })
        assertTrue(fresh.getSnapshot().entries.any { it.word == "丙词" })
    }
}

package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiCorrectionResult
import com.example.data.AiPredictionResult
import com.example.data.AiProvider
import com.example.data.AiRepository
import com.example.data.AiTaskState
import com.example.data.AppDatabase
import com.example.data.ChatMessage
import com.example.data.ClipboardEntry
import com.example.data.ClipboardHistoryStore
import com.example.data.CorrectionLogEntity
import com.example.data.CustomPhraseEntity
import com.example.data.DictionaryRepository
import com.example.data.DomesticAiRepository
import com.example.data.EmojiKaomojiSnapshot
import com.example.data.EmojiKaomojiStore
import com.example.data.EmojiKaomojiSyncRepository
import com.example.data.EmojiKaomojiSyncResult
import com.example.data.ImportedLexiconStore
import com.example.data.NovelPrefsStore
import com.example.data.NovelWorkspaceState
import com.example.data.PrefsManager
import com.example.data.RimeIceSyncMeta
import com.example.data.RimeIceSyncRepository
import com.example.data.RimeIceSyncSummary
import com.example.data.RimeIceTable
import com.example.data.StarterDictPack
import com.example.data.WordFrequencyStore
import com.example.engine.CandidateItem
import com.example.engine.ImportedLexiconIndex
import com.example.engine.LearnedWordStat
import com.example.engine.PinyinLexicon
import com.example.engine.SmartTypingEngine
import com.example.engine.TypingPreferences
import com.example.ui.theme.ThemeMode
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "MainViewModel"

enum class KeyboardLayoutMode {
    QWERTY,
    T9,
    SYMBOLS,
    CLIPBOARD,
    EDIT_CURSOR,
    EMOJI,
}

enum class CursorDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT,
    HOME,
    END,
}

data class LastFixBanner(
    val original: String,
    val fixed: String,
    val hint: String,
)

data class TypingLabState(
    val committedText: String = "",
    val cursorBackFromEnd: Int = 0,
    val selectionAnchorBackFromEnd: Int? = null,
    val isSelectMode: Boolean = false,
    val composingBuffer: String = "",
    val isChinese: Boolean = true,
    val layoutMode: KeyboardLayoutMode = KeyboardLayoutMode.QWERTY,
    val isShiftOn: Boolean = false,
    val candidates: List<CandidateItem> = emptyList(),
    val lastFixBanner: LastFixBanner? = null,
    val aiCorrectionState: AiTaskState<AiCorrectionResult> = AiTaskState.Idle,
    val aiPredictionState: AiTaskState<AiPredictionResult> = AiTaskState.Idle,
    val quickStatusMessage: String? = null,
) {
    /** Returns inclusive-start / exclusive-end indices of selected text, or null if no range is selected. */
    fun activeSelectionRange(): Pair<Int, Int>? {
        val anchorBack = selectionAnchorBackFromEnd ?: return null
        val len = committedText.length
        val caret = (len - cursorBackFromEnd).coerceIn(0, len)
        val anchor = (len - anchorBack).coerceIn(0, len)
        return if (caret != anchor) {
            minOf(caret, anchor) to maxOf(caret, anchor)
        } else {
            null
        }
    }
}

sealed interface ModelFetchState {
    data object Idle : ModelFetchState
    data object Loading : ModelFetchState
    data class Success(val provider: AiProvider, val models: List<String>) : ModelFetchState
    data class Error(val provider: AiProvider, val message: String) : ModelFetchState
}

sealed interface RimeSyncState {
    data object Idle : RimeSyncState
    data class Syncing(val statusText: String, val currentStep: Int, val totalSteps: Int) : RimeSyncState
    data class Success(val summary: RimeIceSyncSummary) : RimeSyncState
    data class Error(val message: String) : RimeSyncState
}

sealed interface EmojiSyncState {
    data object Idle : EmojiSyncState
    data class Syncing(val statusText: String) : EmojiSyncState
    data class Success(val result: EmojiKaomojiSyncResult) : EmojiSyncState
    data class Error(val message: String) : EmojiSyncState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val dictionaryRepository = DictionaryRepository(db.customPhraseDao(), db.correctionLogDao())
    val prefsManager = PrefsManager(application)
    val wordFrequencyStore = WordFrequencyStore(application)
    val importedLexiconStore = ImportedLexiconStore(application)
    val novelStore = NovelPrefsStore(application)
    val clipboardStore = ClipboardHistoryStore(application)
    val clipboardEntries: StateFlow<List<ClipboardEntry>> = clipboardStore.entries
    val emojiKaomojiStore = EmojiKaomojiStore(application)
    val emojiKaomojiSnapshot: StateFlow<EmojiKaomojiSnapshot> = emojiKaomojiStore.snapshot
    private val pendingPhrasePinyin = StringBuilder()
    private val pendingPhraseText = StringBuilder()
    private val domesticAiRepository = DomesticAiRepository(
        providerProvider = { prefsManager.readAiProvider() },
        apiKeyProvider = { provider -> prefsManager.readApiKey(provider) },
        modelNameProvider = { provider -> prefsManager.readModelName(provider) },
    )
    private val aiRepository: AiRepository = domesticAiRepository

    val themeMode: StateFlow<ThemeMode> = prefsManager.themeMode
    val typingPrefs: StateFlow<TypingPreferences> = prefsManager.typingPrefs
    val aiProvider: StateFlow<AiProvider> = prefsManager.aiProvider
    val savedKeyGroups: StateFlow<Set<String>> = prefsManager.savedKeyGroups
    val customModels: StateFlow<Map<String, String>> = prefsManager.customModels
    val novelState: StateFlow<NovelWorkspaceState> = novelStore.state

    private val _modelFetchState = MutableStateFlow<ModelFetchState>(ModelFetchState.Idle)
    val modelFetchState: StateFlow<ModelFetchState> = _modelFetchState.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatSending = MutableStateFlow(false)
    val isChatSending: StateFlow<Boolean> = _isChatSending.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    val customPhrases: StateFlow<List<CustomPhraseEntity>> = dictionaryRepository.phrases
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val correctionLogs: StateFlow<List<CorrectionLogEntity>> = dictionaryRepository.correctionLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val learnedWordStats: StateFlow<List<LearnedWordStat>> = wordFrequencyStore.table
        .map { wordFrequencyStore.getLearnedStatsSnapshot() }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            wordFrequencyStore.getLearnedStatsSnapshot(),
        )

    val importedLexiconIndex: StateFlow<ImportedLexiconIndex> = importedLexiconStore.index
    val installedStarterPacks: StateFlow<Set<String>> = importedLexiconStore.installedPacks
    val rimeIceMeta: StateFlow<RimeIceSyncMeta> = importedLexiconStore.rimeIceMeta

    private val _rimeSyncState = MutableStateFlow<RimeSyncState>(RimeSyncState.Idle)
    val rimeSyncState: StateFlow<RimeSyncState> = _rimeSyncState.asStateFlow()

    private val _emojiSyncState = MutableStateFlow<EmojiSyncState>(EmojiSyncState.Idle)
    val emojiSyncState: StateFlow<EmojiSyncState> = _emojiSyncState.asStateFlow()

    private val shortcutMap: StateFlow<Map<String, String>> = customPhrases
        .combine(MutableStateFlow(Unit)) { list, _ ->
            list.associate { it.shortcut.lowercase() to it.expansion }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _labState = MutableStateFlow(
        TypingLabState(
            committedText = "",
            candidates = listOf(
                CandidateItem("你好", isPrediction = true),
                CandidateItem("今天", isPrediction = true),
                CandidateItem("谢谢", isPrediction = true),
                CandidateItem("我马上到", isPrediction = true),
            ),
        ),
    )
    val labState: StateFlow<TypingLabState> = _labState.asStateFlow()

    init {
        viewModelScope.launch {
            dictionaryRepository.seedStarterPhrasesIfEmpty()
        }
        viewModelScope.launch {
            combine(shortcutMap, typingPrefs, wordFrequencyStore.table, importedLexiconStore.index) { shortcuts, prefs, freq, lex ->
                Pair(shortcuts to prefs, freq to lex)
            }.collect {
                recomputeCandidates()
            }
        }
        viewModelScope.launch {
            if (emojiKaomojiStore.shouldAutoUpdateNow()) {
                syncEmojiKaomoji(silent = true)
            }
        }
        // Default to full 26-key QWERTY layout with enlarged keys
    }

    fun setThemeMode(mode: ThemeMode) {
        prefsManager.setThemeMode(mode)
    }

    fun setAiProvider(provider: AiProvider) {
        prefsManager.setAiProvider(provider)
        _modelFetchState.value = ModelFetchState.Idle
        _chatError.value = null
    }

    fun saveApiKey(provider: AiProvider, rawKey: String): Boolean =
        prefsManager.saveApiKey(provider, rawKey)

    fun clearApiKey(provider: AiProvider) {
        prefsManager.clearApiKey(provider)
    }

    fun fetchModels(provider: AiProvider, draftKey: String = "") {
        _modelFetchState.value = ModelFetchState.Loading
        viewModelScope.launch {
            try {
                val models = domesticAiRepository.fetchAvailableModels(provider, draftKey)
                _modelFetchState.value = ModelFetchState.Success(provider, models)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _modelFetchState.value = ModelFetchState.Error(
                    provider = provider,
                    message = e.message ?: "拉取模型列表失败，请检查网络与 API Key。",
                )
            }
        }
    }

    fun selectCustomModel(provider: AiProvider, modelId: String) {
        prefsManager.setCustomModel(provider, modelId)
        _modelFetchState.value = ModelFetchState.Idle
    }

    fun resetCustomModel(provider: AiProvider) {
        prefsManager.setCustomModel(provider, null)
    }

    fun clearModelFetchState() {
        _modelFetchState.value = ModelFetchState.Idle
    }

    // ---- AI Chat ----
    fun sendChatMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _isChatSending.value) return
        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = trimmed,
        )
        val updatedHistory = _chatMessages.value + userMsg
        _chatMessages.value = updatedHistory
        _chatError.value = null
        _isChatSending.value = true

        viewModelScope.launch {
            try {
                val reply = domesticAiRepository.chat(updatedHistory)
                _chatMessages.value = _chatMessages.value + ChatMessage(
                    id = UUID.randomUUID().toString(),
                    role = "assistant",
                    content = reply,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _chatError.value = e.message ?: "发送失败，请检查网络和 API Key。"
            } finally {
                _isChatSending.value = false
            }
        }
    }

    fun clearChat() {
        _chatMessages.value = emptyList()
        _chatError.value = null
    }

    // ---- Novel Writing Workspace ----
    fun updateNovelChapter(title: String? = null, body: String? = null) {
        novelStore.updateActiveChapter(title = title, body = body)
    }

    fun insertTextIntoNovel(text: String) {
        novelStore.appendToActiveChapter(text)
    }

    fun selectNovelChapter(chapterId: String) {
        novelStore.selectChapter(chapterId)
    }

    fun createNovelChapter(title: String = "") {
        novelStore.createChapter(title)
    }

    fun deleteNovelChapter(chapterId: String) {
        novelStore.deleteChapter(chapterId)
    }

    fun upsertCharacterShortcut(id: String?, label: String, name: String) {
        novelStore.upsertCharacterShortcut(id, label, name)
    }

    fun deleteCharacterShortcut(id: String) {
        novelStore.deleteCharacterShortcut(id)
    }

    fun addPunctuationShortcut(label: String, insertText: String, cursorBack: Int) {
        novelStore.addPunctuation(label, insertText, cursorBack)
    }

    fun deletePunctuationShortcut(id: String) {
        novelStore.deletePunctuation(id)
    }

    fun resetPunctuationShortcuts() {
        novelStore.resetDefaultPunctuations()
    }

    fun updateTypingPrefs(transform: (TypingPreferences) -> TypingPreferences) {
        prefsManager.updateTypingPrefs(transform)
    }

    fun onKeyPressed(key: String) {
        val state = _labState.value
        if (state.layoutMode == KeyboardLayoutMode.SYMBOLS ||
            state.layoutMode == KeyboardLayoutMode.CLIPBOARD ||
            state.layoutMode == KeyboardLayoutMode.EDIT_CURSOR
        ) {
            commitRawText(key)
            return
        }
        if (state.layoutMode == KeyboardLayoutMode.T9 && state.isChinese) {
            if (key.all { it in '2'..'9' }) {
                _labState.update {
                    it.copy(
                        composingBuffer = it.composingBuffer + key,
                        lastFixBanner = null,
                    )
                }
                recomputeCandidates()
            } else {
                commitComposingThenPunctuation(key)
            }
            return
        }

        if (state.isChinese && key == "'" && state.composingBuffer.isNotEmpty()) {
            if (!state.composingBuffer.endsWith("'")) {
                _labState.update {
                    it.copy(
                        composingBuffer = it.composingBuffer + "'",
                        lastFixBanner = null,
                    )
                }
                recomputeCandidates()
            }
            return
        }

        if (key.length == 1 && key[0].isLetter()) {
            val ch = if (state.isChinese) {
                key.lowercase()
            } else if (state.isShiftOn) {
                key.uppercase()
            } else {
                key.lowercase()
            }
            _labState.update {
                it.copy(
                    composingBuffer = it.composingBuffer + ch,
                    isShiftOn = if (!it.isChinese && it.isShiftOn) false else it.isShiftOn,
                    lastFixBanner = null,
                )
            }
            recomputeCandidates()
        } else if (state.isChinese && state.composingBuffer.isNotEmpty()) {
            commitComposingThenPunctuation(key)
        } else {
            flushComposingRaw()
            commitRawText(key)
        }
    }

    private fun commitComposingThenPunctuation(punct: String) {
        val state = _labState.value
        if (state.isChinese && state.composingBuffer.isNotEmpty()) {
            val top = state.candidates.firstOrNull { it.score < 90f }
            if (top != null) {
                onCandidateSelected(top.copy(consumedLength = 0))
            } else {
                flushComposingRaw()
            }
        } else {
            flushComposingRaw()
        }
        commitRawText(punct)
    }

    fun onBackspace() {
        val state = _labState.value
        if (state.composingBuffer.isNotEmpty()) {
            _labState.update {
                it.copy(composingBuffer = it.composingBuffer.dropLast(1))
            }
            recomputeCandidates()
        } else {
            clearPendingAutoPhrase()
            val sel = state.activeSelectionRange()
            if (sel != null) {
                val (start, end) = sel
                val updated = state.committedText.removeRange(start, end)
                _labState.update {
                    it.copy(
                        committedText = updated,
                        cursorBackFromEnd = (updated.length - start).coerceIn(0, updated.length),
                        selectionAnchorBackFromEnd = null,
                        isSelectMode = false,
                        lastFixBanner = null,
                    )
                }
                recomputeCandidates()
            } else if (state.committedText.isNotEmpty()) {
                val cursorIdx = (state.committedText.length - state.cursorBackFromEnd)
                    .coerceIn(0, state.committedText.length)
                if (cursorIdx > 0) {
                    val updated = state.committedText.removeRange(cursorIdx - 1, cursorIdx)
                    _labState.update {
                        it.copy(
                            committedText = updated,
                            cursorBackFromEnd = it.cursorBackFromEnd.coerceIn(0, updated.length),
                            lastFixBanner = null,
                        )
                    }
                    recomputeCandidates()
                }
            }
        }
    }

    fun onSpace() {
        val state = _labState.value
        if (state.composingBuffer.isNotEmpty()) {
            val top = state.candidates.firstOrNull()
            if (top != null) {
                onCandidateSelected(top)
                return
            }
        }
        commitRawText(" ")
    }

    fun onEnter() {
        if (_labState.value.composingBuffer.isNotEmpty()) {
            flushComposingRaw()
        } else {
            commitRawText("\n")
        }
    }

    fun toggleShift() {
        _labState.update { it.copy(isShiftOn = !it.isShiftOn) }
    }

    fun toggleLanguage() {
        flushComposingRaw()
        _labState.update {
            val nextChinese = !it.isChinese
            val nextLayout = if (!nextChinese && it.layoutMode == KeyboardLayoutMode.T9) {
                KeyboardLayoutMode.QWERTY
            } else it.layoutMode
            it.copy(
                isChinese = nextChinese,
                layoutMode = nextLayout,
                isShiftOn = false,
            )
        }
        recomputeCandidates()
    }

    fun toggleT9Layout() {
        flushComposingRaw()
        _labState.update {
            val next = if (it.layoutMode == KeyboardLayoutMode.T9) {
                KeyboardLayoutMode.QWERTY
            } else {
                KeyboardLayoutMode.T9
            }
            prefsManager.setPreferT9(next == KeyboardLayoutMode.T9)
            it.copy(
                layoutMode = next,
                isChinese = if (next == KeyboardLayoutMode.T9) true else it.isChinese,
            )
        }
        recomputeCandidates()
    }

    fun toggleSymbolLayout() {
        flushComposingRaw()
        _labState.update {
            val next = if (it.layoutMode == KeyboardLayoutMode.SYMBOLS) {
                KeyboardLayoutMode.QWERTY
            } else {
                KeyboardLayoutMode.SYMBOLS
            }
            it.copy(layoutMode = next, isSelectMode = false)
        }
    }

    fun openClipboardPanel() {
        flushComposingRaw()
        clipboardStore.syncFromSystemClipboard()
        _labState.update {
            val next = if (it.layoutMode == KeyboardLayoutMode.CLIPBOARD) {
                KeyboardLayoutMode.QWERTY
            } else {
                KeyboardLayoutMode.CLIPBOARD
            }
            it.copy(layoutMode = next, isSelectMode = false)
        }
    }

    fun openEditCursorPanel() {
        flushComposingRaw()
        _labState.update {
            val next = if (it.layoutMode == KeyboardLayoutMode.EDIT_CURSOR) {
                KeyboardLayoutMode.QWERTY
            } else {
                KeyboardLayoutMode.EDIT_CURSOR
            }
            it.copy(
                layoutMode = next,
                isSelectMode = if (next == KeyboardLayoutMode.EDIT_CURSOR) it.isSelectMode else false,
            )
        }
    }

    fun openEmojiPanel() {
        flushComposingRaw()
        emojiKaomojiStore.reloadIfRevisionChanged()
        _labState.update {
            val next = if (it.layoutMode == KeyboardLayoutMode.EMOJI) {
                KeyboardLayoutMode.QWERTY
            } else {
                KeyboardLayoutMode.EMOJI
            }
            it.copy(layoutMode = next, isSelectMode = false)
        }
    }

    fun insertEmoji(glyph: String) {
        if (glyph.isEmpty()) return
        flushComposingRaw()
        emojiKaomojiStore.recordEmojiUsed(glyph)
        commitRawText(glyph)
    }

    fun insertKaomoji(text: String) {
        if (text.isEmpty()) return
        flushComposingRaw()
        emojiKaomojiStore.recordKaomojiUsed(text)
        commitRawText(text)
    }

    fun setEmojiAutoUpdate(enabled: Boolean) {
        emojiKaomojiStore.setAutoUpdateEnabled(enabled)
    }

    fun syncEmojiKaomoji(silent: Boolean = false) {
        if (_emojiSyncState.value is EmojiSyncState.Syncing) return
        if (!silent) {
            _emojiSyncState.value = EmojiSyncState.Syncing("正在检查最新 Emoji 与颜文字库...")
        }
        viewModelScope.launch {
            try {
                val res = EmojiKaomojiSyncRepository.fetchLatest { status ->
                    if (!silent) {
                        _emojiSyncState.value = EmojiSyncState.Syncing(status)
                    }
                }
                withContext(Dispatchers.IO) {
                    emojiKaomojiStore.applyRemoteUpdate(
                        emojis = res.emojis,
                        emojiVersion = res.emojiVersion,
                        kaomoji = res.kaomoji,
                        mirrorName = res.usedMirror,
                        updatedAtMillis = res.updatedAtMillis,
                    )
                }
                if (!silent) {
                    _emojiSyncState.value = EmojiSyncState.Success(res)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Emoji/kaomoji update failed (silent=$silent)", e)
                if (!silent) {
                    _emojiSyncState.value = EmojiSyncState.Error(
                        e.localizedMessage ?: "更新失败，请检查网络连接。",
                    )
                }
            }
        }
    }

    fun dismissEmojiSyncState() {
        _emojiSyncState.value = EmojiSyncState.Idle
    }

    fun returnToMainKeyboard() {
        _labState.update {
            it.copy(layoutMode = KeyboardLayoutMode.QWERTY, isSelectMode = false)
        }
    }

    fun syncClipboardFromSystem(): String? = clipboardStore.syncFromSystemClipboard()

    fun pasteFromLatestClipboard(): String? {
        val synced = clipboardStore.syncFromSystemClipboard()
        val text = synced ?: clipboardStore.getSnapshot().firstOrNull()?.text
        if (!text.isNullOrEmpty()) {
            pasteClipboardText(text)
        }
        return text
    }

    fun pasteClipboardText(text: String) {
        if (text.isEmpty()) return
        flushComposingRaw()
        clearPendingAutoPhrase()
        clipboardStore.capture(text)
        _labState.update {
            val inserted = insertAtCursorWithSelection(it, text, 0)
            it.copy(
                committedText = inserted.first,
                cursorBackFromEnd = inserted.second,
                selectionAnchorBackFromEnd = null,
                isSelectMode = false,
                lastFixBanner = null,
                aiCorrectionState = AiTaskState.Idle,
            )
        }
        recomputeCandidates()
    }

    fun toggleClipboardPin(id: String) {
        clipboardStore.togglePin(id)
    }

    fun deleteClipboardEntry(id: String) {
        clipboardStore.delete(id)
    }

    fun clearUnpinnedClipboard() {
        clipboardStore.clearUnpinned()
    }

    fun toggleSelectMode() {
        flushComposingRaw()
        _labState.update { state ->
            if (state.isSelectMode) {
                state.copy(isSelectMode = false, selectionAnchorBackFromEnd = null)
            } else {
                state.copy(
                    isSelectMode = true,
                    selectionAnchorBackFromEnd = state.selectionAnchorBackFromEnd ?: state.cursorBackFromEnd,
                )
            }
        }
    }

    fun selectAllText() {
        flushComposingRaw()
        _labState.update { state ->
            if (state.committedText.isEmpty()) {
                state
            } else {
                state.copy(
                    selectionAnchorBackFromEnd = state.committedText.length,
                    cursorBackFromEnd = 0,
                    isSelectMode = true,
                )
            }
        }
    }

    fun copySelectedOrAll(): String? {
        val state = _labState.value
        val full = if (state.composingBuffer.isNotEmpty()) {
            val pos = (state.committedText.length - state.cursorBackFromEnd).coerceIn(0, state.committedText.length)
            state.committedText.substring(0, pos) + state.composingBuffer + state.committedText.substring(pos)
        } else {
            state.committedText
        }
        if (full.isEmpty()) return null
        val sel = state.activeSelectionRange()
        val copied = if (sel != null && state.composingBuffer.isEmpty()) {
            state.committedText.substring(sel.first, sel.second)
        } else {
            full
        }
        if (copied.isEmpty()) return null
        clipboardStore.writeToSystemClipboard(copied, recordInHistory = true)
        return copied
    }

    fun cutSelectedOrAll(): String? {
        flushComposingRaw()
        val state = _labState.value
        if (state.committedText.isEmpty()) return null
        val sel = state.activeSelectionRange()
        val cutText = if (sel != null) {
            state.committedText.substring(sel.first, sel.second)
        } else {
            state.committedText
        }
        if (cutText.isEmpty()) return null
        clipboardStore.writeToSystemClipboard(cutText, recordInHistory = true)
        _labState.update {
            if (sel != null) {
                val updated = it.committedText.removeRange(sel.first, sel.second)
                it.copy(
                    committedText = updated,
                    cursorBackFromEnd = (updated.length - sel.first).coerceIn(0, updated.length),
                    selectionAnchorBackFromEnd = null,
                    isSelectMode = false,
                    lastFixBanner = null,
                )
            } else {
                it.copy(
                    committedText = "",
                    cursorBackFromEnd = 0,
                    selectionAnchorBackFromEnd = null,
                    isSelectMode = false,
                    lastFixBanner = null,
                )
            }
        }
        recomputeCandidates()
        return cutText
    }

    fun moveCursor(direction: CursorDirection) {
        flushComposingRaw()
        clearPendingAutoPhrase()
        _labState.update { state ->
            val text = state.committedText
            val len = text.length
            val caret = (len - state.cursorBackFromEnd).coerceIn(0, len)
            val newCaret = computeMovedCursorIndex(text, caret, direction)
            val nextBack = (len - newCaret).coerceIn(0, len)
            val nextAnchor = if (state.isSelectMode) {
                state.selectionAnchorBackFromEnd ?: state.cursorBackFromEnd
            } else {
                null
            }
            state.copy(
                cursorBackFromEnd = nextBack,
                selectionAnchorBackFromEnd = nextAnchor,
            )
        }
        recomputeCandidates()
    }

    private fun computeMovedCursorIndex(text: String, caret: Int, direction: CursorDirection): Int {
        val len = text.length
        return when (direction) {
            CursorDirection.LEFT -> (caret - 1).coerceAtLeast(0)
            CursorDirection.RIGHT -> (caret + 1).coerceAtMost(len)
            CursorDirection.HOME -> {
                val prevNl = text.lastIndexOf('\n', (caret - 1).coerceAtLeast(0))
                if (caret == 0 || prevNl < 0) 0 else prevNl + 1
            }
            CursorDirection.END -> {
                val nextNl = text.indexOf('\n', caret)
                if (nextNl < 0) len else nextNl
            }
            CursorDirection.UP -> {
                val lineStart = if (caret == 0) 0 else text.lastIndexOf('\n', caret - 1) + 1
                if (lineStart <= 0) return 0
                val col = caret - lineStart
                val prevLineEnd = lineStart - 1
                val prevLineStart = if (prevLineEnd == 0) 0 else text.lastIndexOf('\n', prevLineEnd - 1) + 1
                (prevLineStart + col).coerceAtMost(prevLineEnd)
            }
            CursorDirection.DOWN -> {
                val lineStart = if (caret == 0) 0 else text.lastIndexOf('\n', caret - 1) + 1
                val lineEnd = text.indexOf('\n', caret).let { if (it < 0) len else it }
                if (lineEnd >= len) return len
                val col = caret - lineStart
                val nextLineStart = lineEnd + 1
                val nextLineEnd = text.indexOf('\n', nextLineStart).let { if (it < 0) len else it }
                (nextLineStart + col).coerceAtMost(nextLineEnd)
            }
        }
    }

    fun onCandidateSelected(candidate: CandidateItem) {
        val state = _labState.value
        val raw = state.composingBuffer
        if (candidate.isPrediction && candidate.text.startsWith("@") && candidate.matchedInput.isNotEmpty()) {
            val appendText = raw + candidate.matchedInput
            _labState.update {
                val inserted = insertAtCursor(it.committedText, it.cursorBackFromEnd, appendText, 0)
                it.copy(
                    committedText = inserted.first,
                    cursorBackFromEnd = inserted.second,
                    composingBuffer = "",
                    lastFixBanner = null,
                    aiCorrectionState = AiTaskState.Idle,
                )
            }
            clearPendingAutoPhrase()
            recomputeCandidates()
            return
        }
        val trimmedRaw = raw.trim()
        val consumed = candidate.consumedLength
        val remaining = if (consumed in 1 until trimmedRaw.length) {
            trimmedRaw.substring(consumed).trimStart('\'')
        } else {
            ""
        }
        val originalPortion = if (consumed in 1 until trimmedRaw.length) {
            trimmedRaw.substring(0, consumed)
        } else {
            raw
        }

        val appendSpace = !state.isChinese &&
            remaining.isEmpty() &&
            typingPrefs.value.smartSpace &&
            !candidate.text.endsWith(" ") &&
            !candidate.isPrediction
        val addition = if (appendSpace) "${candidate.text} " else candidate.text

        val fixBanner = if (candidate.isAutoFixed && originalPortion.isNotBlank() && candidate.text != originalPortion) {
            LastFixBanner(
                original = originalPortion,
                fixed = candidate.text,
                hint = candidate.fixHint ?: "防误触自动修正",
            )
        } else null

        _labState.update {
            val inserted = insertAtCursorWithSelection(it, addition, 0)
            it.copy(
                committedText = inserted.first,
                cursorBackFromEnd = inserted.second,
                selectionAnchorBackFromEnd = null,
                isSelectMode = false,
                composingBuffer = remaining,
                lastFixBanner = fixBanner,
                aiCorrectionState = AiTaskState.Idle,
            )
        }

        val freqKeys = SmartTypingEngine.resolveFrequencyKeys(raw, candidate)
        if (freqKeys.isNotEmpty()) {
            wordFrequencyStore.recordSelection(freqKeys, candidate.text)
        }

        // Auto-learn multi-step constructed phrases into UserDB ("本地自动造词")
        val cleanStepPy = originalPortion.trim().lowercase().replace("'", "")
        if (state.isChinese && !candidate.isPrediction && candidate.score < 90f && cleanStepPy.all { it in 'a'..'z' }) {
            if (remaining.isNotEmpty()) {
                pendingPhrasePinyin.append(cleanStepPy)
                pendingPhraseText.append(candidate.text)
            } else if (pendingPhraseText.isNotEmpty()) {
                val combinedWord = pendingPhraseText.toString() + candidate.text
                val combinedPy = pendingPhrasePinyin.toString() + cleanStepPy
                clearPendingAutoPhrase()
                if (combinedWord.length in 2..6 && combinedPy.all { it in 'a'..'z' }) {
                    wordFrequencyStore.recordSelection(listOf(combinedPy), combinedWord)
                }
            } else {
                clearPendingAutoPhrase()
            }
        } else {
            clearPendingAutoPhrase()
        }

        if (fixBanner != null) {
            viewModelScope.launch {
                dictionaryRepository.logCorrection(
                    originalInput = fixBanner.original,
                    correctedText = fixBanner.fixed,
                    source = "防误触引擎",
                    reason = fixBanner.hint,
                )
            }
        }
        recomputeCandidates()
    }

    fun appendPredictedPhrase(phrase: String) {
        _labState.update {
            val sep = if (!it.isChinese && it.committedText.isNotEmpty() && !it.committedText.endsWith(" ")) " " else ""
            val inserted = insertAtCursorWithSelection(it, sep + phrase, 0)
            it.copy(
                committedText = inserted.first,
                cursorBackFromEnd = inserted.second,
                selectionAnchorBackFromEnd = null,
                isSelectMode = false,
                lastFixBanner = null,
            )
        }
        recomputeCandidates()
    }

    fun loadQuickDemo(demo: PinyinLexicon.QuickDemo) {
        _labState.update {
            it.copy(
                isChinese = demo.isChinese,
                layoutMode = KeyboardLayoutMode.QWERTY,
                composingBuffer = demo.rawInput,
                lastFixBanner = null,
                aiCorrectionState = AiTaskState.Idle,
            )
        }
        recomputeCandidates()
    }

    fun setSampleSentenceForAi(sentence: String) {
        _labState.update {
            it.copy(
                committedText = sentence,
                cursorBackFromEnd = 0,
                composingBuffer = "",
                lastFixBanner = null,
                aiCorrectionState = AiTaskState.Idle,
                aiPredictionState = AiTaskState.Idle,
            )
        }
        recomputeCandidates()
    }

    fun clearDraft() {
        clearPendingAutoPhrase()
        _labState.update {
            it.copy(
                committedText = "",
                cursorBackFromEnd = 0,
                selectionAnchorBackFromEnd = null,
                isSelectMode = false,
                composingBuffer = "",
                lastFixBanner = null,
                aiCorrectionState = AiTaskState.Idle,
                aiPredictionState = AiTaskState.Idle,
            )
        }
        recomputeCandidates()
    }

    fun dismissAiCorrection() {
        _labState.update { it.copy(aiCorrectionState = AiTaskState.Idle) }
    }

    fun dismissAiPrediction() {
        _labState.update { it.copy(aiPredictionState = AiTaskState.Idle) }
    }

    fun applyAiCorrection(result: AiCorrectionResult) {
        _labState.update {
            it.copy(
                committedText = result.correctedText,
                cursorBackFromEnd = 0,
                composingBuffer = "",
                aiCorrectionState = AiTaskState.Idle,
                lastFixBanner = LastFixBanner(
                    original = result.originalText.take(18),
                    fixed = result.correctedText.take(18),
                    hint = "AI 纠错已采纳",
                ),
            )
        }
        viewModelScope.launch {
            dictionaryRepository.logCorrection(
                originalInput = result.originalText,
                correctedText = result.correctedText,
                source = "AI纠错",
                reason = result.explanation.take(30),
            )
        }
        recomputeCandidates()
    }

    fun runAiCorrection() {
        val state = _labState.value
        val fullText = (state.committedText + state.composingBuffer).trim()
        if (fullText.isEmpty()) {
            _labState.update {
                it.copy(
                    aiCorrectionState = AiTaskState.Error("先在上方输入一段文字（或者点一下示例句子），再试 AI 纠错哦。"),
                )
            }
            return
        }

        _labState.update { it.copy(aiCorrectionState = AiTaskState.Loading) }
        viewModelScope.launch {
            try {
                val result = aiRepository.correctText(fullText)
                _labState.update { it.copy(aiCorrectionState = AiTaskState.Success(result)) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI correction timed out", e)
                _labState.update {
                    it.copy(aiCorrectionState = AiTaskState.Error("AI 纠错响应超时，请稍后重试。"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI correction failed", e)
                _labState.update {
                    it.copy(
                        aiCorrectionState = AiTaskState.Error(
                            e.localizedMessage ?: "AI 纠错服务暂时不可用，请检查网络后重试。",
                        ),
                    )
                }
            }
        }
    }

    fun runAiPrediction() {
        val state = _labState.value
        val fullText = (state.committedText + state.composingBuffer).trim()
        _labState.update { it.copy(aiPredictionState = AiTaskState.Loading) }
        viewModelScope.launch {
            try {
                val result = aiRepository.predictContinuations(fullText)
                _labState.update { it.copy(aiPredictionState = AiTaskState.Success(result)) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI prediction timed out", e)
                _labState.update {
                    it.copy(aiPredictionState = AiTaskState.Error("智能联想超时，请稍后重试。"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI prediction failed", e)
                _labState.update {
                    it.copy(
                        aiPredictionState = AiTaskState.Error(
                            e.localizedMessage ?: "智能联想服务暂时不可用，请检查网络后重试。",
                        ),
                    )
                }
            }
        }
    }

    fun addCustomPhrase(shortcut: String, expansion: String, note: String) {
        viewModelScope.launch {
            dictionaryRepository.addPhrase(shortcut, expansion, note)
        }
    }

    fun deleteCustomPhrase(id: Long) {
        viewModelScope.launch {
            dictionaryRepository.deletePhrase(id)
        }
    }

    fun deleteCorrectionLog(id: Long) {
        viewModelScope.launch {
            dictionaryRepository.deleteLog(id)
        }
    }

    fun clearCorrectionLogs() {
        viewModelScope.launch {
            dictionaryRepository.clearLogs()
        }
    }

    fun deleteWordFrequency(pinyinKey: String, word: String) {
        wordFrequencyStore.removeEntry(pinyinKey, word)
        recomputeCandidates()
    }

    fun pinWordFrequency(pinyinKey: String, word: String) {
        wordFrequencyStore.pinWord(listOf(pinyinKey), word)
        recomputeCandidates()
    }

    fun boostWordFrequency(pinyinKey: String, word: String) {
        wordFrequencyStore.recordSelection(listOf(pinyinKey), word)
        recomputeCandidates()
    }

    fun suppressWordFrequency(pinyinKey: String, word: String) {
        wordFrequencyStore.suppressWord(listOf(pinyinKey), word)
        recomputeCandidates()
    }

    fun pinCandidate(candidate: CandidateItem) {
        val raw = _labState.value.composingBuffer
        val keys = SmartTypingEngine.resolveFrequencyKeys(raw, candidate)
        if (keys.isNotEmpty()) {
            wordFrequencyStore.pinWord(keys, candidate.text)
            recomputeCandidates()
        }
    }

    fun boostCandidate(candidate: CandidateItem) {
        val raw = _labState.value.composingBuffer
        val keys = SmartTypingEngine.resolveFrequencyKeys(raw, candidate)
        if (keys.isNotEmpty()) {
            wordFrequencyStore.recordSelection(keys, candidate.text)
            recomputeCandidates()
        }
    }

    fun suppressCandidate(candidate: CandidateItem) {
        val raw = _labState.value.composingBuffer
        val keys = SmartTypingEngine.resolveFrequencyKeys(raw, candidate)
        if (keys.isNotEmpty()) {
            wordFrequencyStore.suppressWord(keys, candidate.text)
            recomputeCandidates()
        }
    }

    fun clearWordFrequencies() {
        wordFrequencyStore.clearAll()
        recomputeCandidates()
    }

    fun importLexiconText(rawContent: String, sourceTag: String = "导入词库"): Int {
        val count = importedLexiconStore.importRawText(rawContent, sourceTag)
        recomputeCandidates()
        return count
    }

    fun installStarterPack(pack: StarterDictPack): Int {
        val count = importedLexiconStore.installStarterPack(pack)
        recomputeCandidates()
        return count
    }

    fun uninstallStarterPack(pack: StarterDictPack) {
        importedLexiconStore.removeSourceTag(pack.sourceTag, pack.id)
        recomputeCandidates()
    }

    fun removeImportedEntry(pinyin: String, word: String) {
        importedLexiconStore.removeEntry(pinyin, word)
        recomputeCandidates()
    }

    fun clearImportedLexicon() {
        importedLexiconStore.clearAll()
        recomputeCandidates()
    }

    fun exportLexiconYaml(): String = importedLexiconStore.exportAsRimeYaml()

    fun syncRimeIce(tables: List<RimeIceTable> = RimeIceTable.entries.filter { it.defaultSelected }) {
        if (_rimeSyncState.value is RimeSyncState.Syncing) return
        val targets = tables.ifEmpty { RimeIceTable.entries.filter { it.defaultSelected } }
        _rimeSyncState.value = RimeSyncState.Syncing(
            statusText = "正在连接雾凇拼音官方仓库 (iDvel/rime-ice)...",
            currentStep = 0,
            totalSteps = targets.size,
        )
        viewModelScope.launch {
            try {
                val (entries, summary) = RimeIceSyncRepository.syncTables(targets) { table, idx, total, _ ->
                    _rimeSyncState.value = RimeSyncState.Syncing(
                        statusText = "正在拉取「${table.title}」($idx/$total)...",
                        currentStep = idx,
                        totalSteps = total,
                    )
                }
                _rimeSyncState.value = RimeSyncState.Syncing(
                    statusText = "正在建立本地拼音与首字母索引 (${entries.size} 词)...",
                    currentStep = targets.size,
                    totalSteps = targets.size,
                )
                withContext(Dispatchers.IO) {
                    importedLexiconStore.applyRimeIceSync(entries, summary)
                }
                recomputeCandidates()
                _rimeSyncState.value = RimeSyncState.Success(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Rime-ice sync failed", e)
                _rimeSyncState.value = RimeSyncState.Error(
                    e.localizedMessage ?: "同步雾凇词库失败，请检查网络连接。",
                )
            }
        }
    }

    fun dismissRimeSyncState() {
        _rimeSyncState.value = RimeSyncState.Idle
    }

    private fun clearPendingAutoPhrase() {
        pendingPhrasePinyin.clear()
        pendingPhraseText.clear()
    }

    private fun flushComposingRaw() {
        clearPendingAutoPhrase()
        val raw = _labState.value.composingBuffer
        if (raw.isEmpty()) return
        _labState.update {
            val inserted = insertAtCursor(it.committedText, it.cursorBackFromEnd, raw, 0)
            it.copy(
                committedText = inserted.first,
                cursorBackFromEnd = inserted.second,
                composingBuffer = "",
            )
        }
    }

    private fun commitRawText(text: String) {
        clearPendingAutoPhrase()
        val paired = com.example.engine.KeySwipeSymbols.resolveAutoPair(text)
        val insertText = paired?.first ?: text
        val moveBack = paired?.second ?: 0
        _labState.update {
            val inserted = insertAtCursorWithSelection(it, insertText, moveBack)
            it.copy(
                committedText = inserted.first,
                cursorBackFromEnd = inserted.second,
                selectionAnchorBackFromEnd = null,
                isSelectMode = false,
                lastFixBanner = null,
            )
        }
        recomputeCandidates()
    }

    private fun insertAtCursorWithSelection(
        state: TypingLabState,
        addition: String,
        moveCursorBack: Int,
    ): Pair<String, Int> {
        val sel = state.activeSelectionRange()
        return if (sel != null) {
            val (start, end) = sel
            val updated = state.committedText.substring(0, start) + addition + state.committedText.substring(end)
            val caretAfter = start + addition.length - moveCursorBack
            val nextBack = (updated.length - caretAfter).coerceIn(0, updated.length)
            updated to nextBack
        } else {
            insertAtCursor(state.committedText, state.cursorBackFromEnd, addition, moveCursorBack)
        }
    }

    private fun insertAtCursor(
        existing: String,
        cursorBackFromEnd: Int,
        addition: String,
        moveCursorBack: Int,
    ): Pair<String, Int> {
        val clampedBack = cursorBackFromEnd.coerceIn(0, existing.length)
        val insertIdx = existing.length - clampedBack
        val updated = existing.substring(0, insertIdx) + addition + existing.substring(insertIdx)
        val nextBack = (clampedBack + moveCursorBack).coerceIn(0, updated.length)
        return updated to nextBack
    }

    private fun recomputeCandidates() {
        val state = _labState.value
        val prefs = typingPrefs.value
        val shortcuts = shortcutMap.value
        val wordFrequencies = wordFrequencyStore.getSnapshot()
        val importedLexicon = importedLexiconStore.getSnapshot()

        val cursorPos = (state.committedText.length - state.cursorBackFromEnd)
            .coerceIn(0, state.committedText.length)
        val beforeCursor = state.committedText.substring(0, cursorPos) + state.composingBuffer
        val emailCandidates = SmartTypingEngine.getEmailDomainCandidates(beforeCursor)

        val list = if (emailCandidates.isNotEmpty()) {
            emailCandidates
        } else if (state.composingBuffer.isNotEmpty()) {
            if (state.isChinese) {
                SmartTypingEngine.getChineseCandidates(
                    rawBuffer = state.composingBuffer,
                    customShortcuts = shortcuts,
                    prefs = prefs,
                    isT9 = state.layoutMode == KeyboardLayoutMode.T9,
                    maxResults = 36,
                    wordFrequencies = wordFrequencies,
                    importedLexicon = importedLexicon,
                )
            } else {
                SmartTypingEngine.getEnglishCandidates(
                    currentWord = state.composingBuffer,
                    customShortcuts = shortcuts,
                    prefs = prefs,
                    maxResults = 10,
                    wordFrequencies = wordFrequencies,
                )
            }
        } else {
            val local = SmartTypingEngine.getLocalPredictions(state.committedText, state.isChinese)
            if (local.isNotEmpty()) local else {
                if (state.isChinese) {
                    listOf(
                        CandidateItem("你好", isPrediction = true),
                        CandidateItem("今天天气", isPrediction = true),
                        CandidateItem("我马上到", isPrediction = true),
                        CandidateItem("没问题", isPrediction = true),
                    )
                } else {
                    listOf(
                        CandidateItem("Hello", isPrediction = true),
                        CandidateItem("Thanks", isPrediction = true),
                        CandidateItem("Sounds good", isPrediction = true),
                    )
                }
            }
        }

        _labState.update { it.copy(candidates = list) }
    }
}

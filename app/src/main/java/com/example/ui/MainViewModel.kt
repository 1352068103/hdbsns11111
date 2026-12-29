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
import com.example.data.CorrectionLogEntity
import com.example.data.CustomPhraseEntity
import com.example.data.DictionaryRepository
import com.example.data.DomesticAiRepository
import com.example.data.NovelPrefsStore
import com.example.data.NovelWorkspaceState
import com.example.data.PrefsManager
import com.example.engine.CandidateItem
import com.example.engine.PinyinLexicon
import com.example.engine.SmartTypingEngine
import com.example.engine.TypingPreferences
import com.example.ui.theme.ThemeMode
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "MainViewModel"

enum class KeyboardLayoutMode {
    QWERTY,
    T9,
    SYMBOLS,
}

data class LastFixBanner(
    val original: String,
    val fixed: String,
    val hint: String,
)

data class TypingLabState(
    val committedText: String = "",
    val composingBuffer: String = "",
    val isChinese: Boolean = true,
    val layoutMode: KeyboardLayoutMode = KeyboardLayoutMode.QWERTY,
    val isShiftOn: Boolean = false,
    val candidates: List<CandidateItem> = emptyList(),
    val lastFixBanner: LastFixBanner? = null,
    val aiCorrectionState: AiTaskState<AiCorrectionResult> = AiTaskState.Idle,
    val aiPredictionState: AiTaskState<AiPredictionResult> = AiTaskState.Idle,
    val quickStatusMessage: String? = null,
)

sealed interface ModelFetchState {
    data object Idle : ModelFetchState
    data object Loading : ModelFetchState
    data class Success(val provider: AiProvider, val models: List<String>) : ModelFetchState
    data class Error(val message: String) : ModelFetchState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val dictionaryRepository = DictionaryRepository(db.customPhraseDao(), db.correctionLogDao())
    val prefsManager = PrefsManager(application)
    val novelStore = NovelPrefsStore(application)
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
            combine(shortcutMap, typingPrefs) { shortcuts, prefs -> shortcuts to prefs }
                .collect {
                    recomputeCandidates()
                }
        }
        if (prefsManager.preferT9.value) {
            _labState.update { it.copy(layoutMode = KeyboardLayoutMode.T9) }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefsManager.setThemeMode(mode)
    }

    fun setAiProvider(provider: AiProvider) {
        prefsManager.setAiProvider(provider)
        _modelFetchState.value = ModelFetchState.Idle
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
                    e.message ?: "拉取模型列表失败，请检查网络与 API Key。",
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
        if (state.layoutMode == KeyboardLayoutMode.SYMBOLS) {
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
                flushComposingRaw()
                commitRawText(key)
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
        } else {
            flushComposingRaw()
            commitRawText(key)
        }
    }

    fun onBackspace() {
        val state = _labState.value
        if (state.composingBuffer.isNotEmpty()) {
            _labState.update {
                it.copy(composingBuffer = it.composingBuffer.dropLast(1))
            }
            recomputeCandidates()
        } else if (state.committedText.isNotEmpty()) {
            _labState.update {
                it.copy(
                    committedText = it.committedText.dropLast(1),
                    lastFixBanner = null,
                )
            }
            recomputeCandidates()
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
                if (prefsManager.preferT9.value && it.isChinese) KeyboardLayoutMode.T9 else KeyboardLayoutMode.QWERTY
            } else {
                KeyboardLayoutMode.SYMBOLS
            }
            it.copy(layoutMode = next)
        }
    }

    fun onCandidateSelected(candidate: CandidateItem) {
        val state = _labState.value
        val raw = state.composingBuffer
        val appendSpace = !state.isChinese &&
            typingPrefs.value.smartSpace &&
            !candidate.text.endsWith(" ") &&
            !candidate.isPrediction
        val addition = if (appendSpace) "${candidate.text} " else candidate.text

        val fixBanner = if (candidate.isAutoFixed && raw.isNotBlank() && candidate.text != raw) {
            LastFixBanner(
                original = raw,
                fixed = candidate.text,
                hint = candidate.fixHint ?: "防误触自动修正",
            )
        } else null

        _labState.update {
            it.copy(
                committedText = it.committedText + addition,
                composingBuffer = "",
                lastFixBanner = fixBanner,
                aiCorrectionState = AiTaskState.Idle,
            )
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
            it.copy(
                committedText = it.committedText + sep + phrase,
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
                composingBuffer = "",
                lastFixBanner = null,
                aiCorrectionState = AiTaskState.Idle,
                aiPredictionState = AiTaskState.Idle,
            )
        }
        recomputeCandidates()
    }

    fun clearDraft() {
        _labState.update {
            it.copy(
                committedText = "",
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

    private fun flushComposingRaw() {
        val raw = _labState.value.composingBuffer
        if (raw.isEmpty()) return
        _labState.update {
            it.copy(
                committedText = it.committedText + raw,
                composingBuffer = "",
            )
        }
    }

    private fun commitRawText(text: String) {
        _labState.update {
            it.copy(
                committedText = it.committedText + text,
                lastFixBanner = null,
            )
        }
        recomputeCandidates()
    }

    private fun recomputeCandidates() {
        val state = _labState.value
        val prefs = typingPrefs.value
        val shortcuts = shortcutMap.value

        val list = if (state.composingBuffer.isNotEmpty()) {
            if (state.isChinese) {
                SmartTypingEngine.getChineseCandidates(
                    rawBuffer = state.composingBuffer,
                    customShortcuts = shortcuts,
                    prefs = prefs,
                    isT9 = state.layoutMode == KeyboardLayoutMode.T9,
                    maxResults = 18,
                )
            } else {
                SmartTypingEngine.getEnglishCandidates(
                    currentWord = state.composingBuffer,
                    customShortcuts = shortcuts,
                    prefs = prefs,
                    maxResults = 10,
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

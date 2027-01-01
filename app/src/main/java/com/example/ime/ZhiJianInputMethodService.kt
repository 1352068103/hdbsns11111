package com.example.ime

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.example.data.ClipboardEntry
import com.example.data.EmojiKaomojiSnapshot
import com.example.ui.CursorDirection
import com.example.ui.KeyboardLayoutMode
import com.example.ui.components.TactileComposeKeyboard
import com.example.ui.theme.ZhiJianTheme
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.data.AiRepository
import com.example.data.AppDatabase
import com.example.data.ClipboardHistoryStore
import com.example.data.DictionaryRepository
import com.example.data.DomesticAiRepository
import com.example.data.EmojiKaomojiStore
import com.example.data.EmojiKaomojiSyncRepository
import com.example.data.ImportedLexiconStore
import com.example.data.PrefsManager
import com.example.data.WordFrequencyStore
import com.example.engine.CandidateItem
import com.example.engine.KeySwipeSymbols
import com.example.engine.SmartTypingEngine
import com.example.engine.TypingPreferences
import com.example.ui.theme.ThemeMode
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Real Android system InputMethodService for ZhiJian IME (智键输入法).
 * Shares the exact same SmartTypingEngine, Room custom dictionary, PrefsManager,
 * and selected domestic AI provider (with user-entered local API key) as the Compose Typing Lab.
 */
class ZhiJianInputMethodService : InputMethodService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var prefsManager: PrefsManager
    private lateinit var wordFrequencyStore: WordFrequencyStore
    private lateinit var importedLexiconStore: ImportedLexiconStore
    private lateinit var clipboardStore: ClipboardHistoryStore
    private lateinit var emojiKaomojiStore: EmojiKaomojiStore
    private lateinit var dictionaryRepository: DictionaryRepository
    private val aiRepository: AiRepository by lazy {
        DomesticAiRepository(
            providerProvider = { prefsManager.readAiProvider() },
            apiKeyProvider = { provider -> prefsManager.readApiKey(provider) },
            modelNameProvider = { provider -> prefsManager.readModelName(provider) },
        )
    }

    private var customShortcuts: Map<String, String> = emptyMap()
    private var typingPrefs: TypingPreferences = TypingPreferences()
    private var aiJob: Job? = null

    private var composingBuffer = StringBuilder()

    // Observable state consumed by the shared Compose keyboard inside the IME window.
    private val composeComposing = mutableStateOf("")
    private val composeCandidates = mutableStateOf<List<CandidateItem>>(emptyList())
    private val composeLayout = mutableStateOf(KeyboardLayoutMode.QWERTY)
    private val composeChinese = mutableStateOf(true)
    private val composeShift = mutableStateOf(false)
    private val composePrefs = mutableStateOf(TypingPreferences())
    private val composeClipboard = mutableStateOf<List<ClipboardEntry>>(emptyList())
    private val composeEmoji = mutableStateOf(EmojiKaomojiSnapshot())
    private val composeEmojiUpdating = mutableStateOf(false)
    private val composeSelectMode = mutableStateOf(false)
    private var pendingPhrasePinyin = StringBuilder()
    private var pendingPhraseText = StringBuilder()
    private var isChineseMode = true
    private var preferredChineseBeforeDirect = true
    private var isT9Mode = false
    private var isShiftOn = false
    private var isSymbolMode = false
    private var showMoreSymbols = false
    private var selectedSymbolCategory = 0
    private var isClipboardMode = false
    private var isEmojiMode = false
    private var emojiTabIsKaomoji = false
    private var emojiCatIndex = 0
    private var kaomojiCatIndex = 0
    private var isEmojiUpdating = false
    private var emojiUpdateAttemptedInSession = false
    private var isEditCursorMode = false
    private var isSelectMode = false
    private var isPasswordField = false
    private var isDirectLatinField = false
    private var currentImeAction = EditorInfo.IME_ACTION_NONE
    private var isInternalComposingUpdate = false
    private var lastCommittedText = ""

    private var rootLayout: LinearLayout? = null
    private var composingBarView: LinearLayout? = null
    private var topBarView: LinearLayout? = null
    private var composingLabel: TextView? = null
    private var splitChipView: TextView? = null
    private var t9ChipView: TextView? = null
    private var quickToolRow: LinearLayout? = null
    private var quickEmojiChip: TextView? = null
    private var quickClipChip: TextView? = null
    private var quickPasteChip: TextView? = null
    private var quickCopyChip: TextView? = null
    private var quickEditChip: TextView? = null
    private var candidatesScroll: HorizontalScrollView? = null
    private var candidatesRow: LinearLayout? = null
    private var aiChipView: TextView? = null
    private var candidatesMoreView: TextView? = null
    private var keyboardBody: LinearLayout? = null
    private var navBarBottomInsetPx = 0
    private var navBarLeftInsetPx = 0
    private var navBarRightInsetPx = 0

}

    private var repeatKeyCode: Int? = null
    private val repeatKeyRunnable = object : Runnable {
        override fun run() {
            val code = repeatKeyCode ?: return
            sendCursorKeyEvent(code)
            mainHandler.postDelayed(this, REPEAT_ARROW_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefsManager = PrefsManager(this)
        wordFrequencyStore = WordFrequencyStore(this)
        importedLexiconStore = ImportedLexiconStore(this)
        clipboardStore = ClipboardHistoryStore(this)
        emojiKaomojiStore = EmojiKaomojiStore(this)
        val db = AppDatabase.getInstance(this)
        dictionaryRepository = DictionaryRepository(db.customPhraseDao(), db.correctionLogDao())
        isT9Mode = false
        serviceScope.launch {
            try {
                dictionaryRepository.seedStarterPhrasesIfEmpty()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to seed starter phrases in IME", e)
            }
        }
        reloadSettingsAndDict()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        stopRepeatArrow()
        reloadSettingsAndDict()

        composingBuffer.clear()
        clearPendingAutoPhrase()
        isClipboardMode = false
        isEmojiMode = false
        isEditCursorMode = false
        isSelectMode = false
        configureForEditorInfo(info, restarting)
        if (!emojiUpdateAttemptedInSession && emojiKaomojiStore.shouldAutoUpdateNow()) {
            emojiUpdateAttemptedInSession = true
            syncEmojiKaomojiInIme(silent = true)
        }

        if (!restarting) {
            lastCommittedText = ""
            isShiftOn = false
        }
        refreshKeyboardColorsAndKeys()
        updateCandidates()
        rootLayout?.let { ViewCompat.requestApplyInsets(it) }
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // If user tapped elsewhere in the host EditText and host cleared composing span, clear local buffer cleanly
        if (!isInternalComposingUpdate &&
            composingBuffer.isNotEmpty() &&
            candidatesStart == -1 &&
            candidatesEnd == -1
        ) {
            composingBuffer.clear()
            clearPendingAutoPhrase()
            updateCandidates()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopRepeatArrow()
        clearPendingAutoPhrase()
        if (composingBuffer.isNotEmpty()) {
            composingBuffer.clear()
            finishComposingInConnection()
        }
        aiJob?.cancel()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        stopRepeatArrow()
        aiJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun configureForEditorInfo(info: EditorInfo?, restarting: Boolean) {
        val inputType = info?.inputType ?: InputType.TYPE_CLASS_TEXT
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION

        val numericField = inputClass == InputType.TYPE_CLASS_NUMBER ||
            inputClass == InputType.TYPE_CLASS_PHONE ||
            inputClass == InputType.TYPE_CLASS_DATETIME

        isPasswordField = (inputClass == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (inputClass == InputType.TYPE_CLASS_NUMBER &&
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        val latinVariation = isPasswordField || (inputClass == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_URI
            ))

        val wasDirect = isDirectLatinField
        isDirectLatinField = latinVariation

        if (!restarting || numericField || latinVariation) {
            isSymbolMode = numericField
            showMoreSymbols = false
        }

        if (isDirectLatinField) {
            if (!wasDirect) {
                preferredChineseBeforeDirect = isChineseMode
            }
            isChineseMode = false
        } else if (wasDirect) {
            isChineseMode = preferredChineseBeforeDirect
        }

        isT9Mode = false

        val imeOptions = info?.imeOptions ?: 0
        currentImeAction = if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            imeOptions and EditorInfo.IME_MASK_ACTION
        } else {
            EditorInfo.IME_ACTION_NONE
        }
    }

    private fun reloadSettingsAndDict() {
        typingPrefs = prefsManager.readTypingPrefs()
        wordFrequencyStore.reloadFromDisk()
        importedLexiconStore.reloadFromDisk()
        clipboardStore.reloadFromDisk()
        emojiKaomojiStore.reloadIfRevisionChanged()
        serviceScope.launch {
            try {
                customShortcuts = dictionaryRepository.getShortcutsSnapshot()
                if (composingBuffer.isNotEmpty()) {
                    updateCandidates()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load shortcuts snapshot", e)
            }
        }
    }

    private fun isDarkMode(): Boolean {
        return when (prefsManager.readThemeMode()) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> {
                val mask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                mask == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()



    override fun onCreateInputView(): View {
        val view = ComposeView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            // The system IME window does not automatically add navigation-bar
            // padding to a ComposeView. Keep the keyboard content clear of the
            // gesture/navigation area in both portrait and landscape.
            ViewCompat.setOnApplyWindowInsetsListener(this) { target, windowInsets ->
                val navBars = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
                target.setPadding(
                    dp(2f) + navBars.left,
                    dp(4f),
                    dp(2f) + navBars.right,
                    dp(8f) + navBars.bottom,
                )
                windowInsets
            }
            ViewCompat.requestApplyInsets(this)
            setContent {
                ZhiJianTheme(themeMode = prefsManager.readThemeMode()) {
                    TactileComposeKeyboard(
                        composingBuffer = composeComposing.value,
                        candidates = composeCandidates.value,
                        isChinese = composeChinese.value,
                        layoutMode = composeLayout.value,
                        isShiftOn = composeShift.value,
                        prefs = composePrefs.value,
                        onKeyPress = ::onCharPressed,
                        onBackspace = ::onBackspace,
                        onSpace = ::onSpacePressed,
                        onEnter = ::onEnterPressed,
                        onToggleShift = {
                            isShiftOn = !isShiftOn
                            publishComposeKeyboardState()
                        },
                        onToggleLanguage = {
                            if (!isDirectLatinField) isChineseMode = !isChineseMode
                            publishComposeKeyboardState()
                            updateCandidates()
                        },
                        onToggleT9 = {
                            isT9Mode = !isT9Mode
                            isSymbolMode = false
                            publishComposeKeyboardState()
                            updateCandidates()
                        },
                        onToggleSymbols = {
                            isSymbolMode = !isSymbolMode
                            publishComposeKeyboardState()
                            updateCandidates()
                        },
                        onCandidateClick = { commitCandidate(it) },
                        onCandidateLongClick = { showCandidateTuneDialog(it) },
                        clipboardEntries = composeClipboard.value,
                        isSelectMode = composeSelectMode.value,
                        hasSelection = runCatching {
                            currentInputConnection?.getSelectedText(0)?.isNotEmpty() == true
                        }.getOrDefault(false),
                        onOpenClipboard = {
                            flushComposingRaw()
                            if (!isPasswordField) clipboardStore.syncFromSystemClipboard()
                            isClipboardMode = true
                            isEmojiMode = false
                            isEditCursorMode = false
                            isSelectMode = false
                            publishComposeKeyboardState()
                        },
                        onOpenEditCursor = {
                            flushComposingRaw()
                            isEditCursorMode = true
                            isClipboardMode = false
                            isEmojiMode = false
                            publishComposeKeyboardState()
                        },
                        onBackToKeyboard = {
                            isClipboardMode = false
                            isEmojiMode = false
                            isEditCursorMode = false
                            isSelectMode = false
                            publishComposeKeyboardState()
                        },
                        onQuickPaste = ::performPasteLatest,
                        onPasteClipboardText = {
                            if (!isPasswordField) {
                                commitTextDirect(it)
                                clipboardStore.capture(it)
                            }
                            publishComposeKeyboardState()
                        },
                        onToggleClipboardPin = {
                            clipboardStore.togglePin(it)
                            publishComposeKeyboardState()
                        },
                        onDeleteClipboardEntry = {
                            clipboardStore.delete(it)
                            publishComposeKeyboardState()
                        },
                        onClearUnpinnedClipboard = {
                            clipboardStore.clearUnpinned()
                            publishComposeKeyboardState()
                        },
                        onMoveCursor = { direction ->
                            val keyCode = when (direction) {
                                CursorDirection.UP -> KeyEvent.KEYCODE_DPAD_UP
                                CursorDirection.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
                                CursorDirection.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
                                CursorDirection.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
                                CursorDirection.HOME -> KeyEvent.KEYCODE_MOVE_HOME
                                CursorDirection.END -> KeyEvent.KEYCODE_MOVE_END
                            }
                            sendCursorKeyEvent(keyCode)
                            publishComposeKeyboardState()
                        },
                        onToggleSelectMode = {
                            isSelectMode = !isSelectMode
                            publishComposeKeyboardState()
                        },
                        onSelectAll = {
                            currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
                            publishComposeKeyboardState()
                        },
                        onCopy = {
                            performCopyAction()
                            mainHandler.postDelayed({ publishComposeKeyboardState() }, 180L)
                        },
                        onCut = {
                            performCutAction()
                            mainHandler.postDelayed({ publishComposeKeyboardState() }, 180L)
                        },
                        emojiKaomojiSnapshot = composeEmoji.value,
                        isEmojiUpdating = composeEmojiUpdating.value,
                        onOpenEmoji = {
                            flushComposingRaw()
                            emojiKaomojiStore.reloadIfRevisionChanged()
                            isEmojiMode = true
                            isClipboardMode = false
                            isEditCursorMode = false
                            isSelectMode = false
                            publishComposeKeyboardState()
                        },
                        onInsertEmoji = {
                            emojiKaomojiStore.recordEmojiUsed(it)
                            commitTextDirect(it)
                            publishComposeKeyboardState()
                        },
                        onInsertKaomoji = {
                            emojiKaomojiStore.recordKaomojiUsed(it)
                            commitTextDirect(it)
                            publishComposeKeyboardState()
                        },
                        onCheckEmojiUpdate = { syncEmojiKaomojiInIme(silent = false) },
                        onClearDraft = ::clearComposingBuffer,
                    )
                }
            }
        }
        publishComposeKeyboardState()
        return view
    }

    private fun publishComposeKeyboardState(candidates: List<CandidateItem>? = null) {
        composeComposing.value = composingBuffer.toString()
        composeCandidates.value = candidates ?: computeCurrentCandidates()
        composeLayout.value = when {
            isEmojiMode -> KeyboardLayoutMode.EMOJI
            isClipboardMode -> KeyboardLayoutMode.CLIPBOARD
            isEditCursorMode -> KeyboardLayoutMode.EDIT_CURSOR
            isSymbolMode -> KeyboardLayoutMode.SYMBOLS
            isT9Mode -> KeyboardLayoutMode.T9
            else -> KeyboardLayoutMode.QWERTY
        }
        composeChinese.value = isChineseMode && !isDirectLatinField
        composeShift.value = isShiftOn
        composePrefs.value = typingPrefs
        composeClipboard.value = if (isPasswordField) emptyList() else clipboardStore.getSnapshot()
        composeEmoji.value = emojiKaomojiStore.getSnapshot()
        composeEmojiUpdating.value = isEmojiUpdating
        composeSelectMode.value = isSelectMode
    }

    /**
     * Refresh the shared Compose keyboard after IME state changes.
     *
     * The old View-based keyboard renderer has been retired. Keeping this
     * method as the single refresh entry point lets existing IME actions
     * update the Compose state without maintaining a second UI tree.
     */
    private fun refreshKeyboardColorsAndKeys() {
        publishComposeKeyboardState()
    }























    private fun performHaptic(view: View) {
        if (typingPrefs.hapticFeedback) {
            val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                HapticFeedbackConstants.KEYBOARD_PRESS
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
            view.performHapticFeedback(flag)
        }
    }

    private fun syncComposingToIc() {
        if (isDirectLatinField) return
        val ic = currentInputConnection ?: return
        isInternalComposingUpdate = true
        try {
            if (composingBuffer.isNotEmpty()) {
                ic.setComposingText(composingBuffer.toString(), 1)
            } else {
                ic.finishComposingText()
            }
        } finally {
            isInternalComposingUpdate = false
        }
    }

    private fun finishComposingInConnection() {
        val ic = currentInputConnection ?: return
        isInternalComposingUpdate = true
        try {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } finally {
            isInternalComposingUpdate = false
        }
    }

    private fun onCharPressed(ch: String) {
        if (isDirectLatinField) {
            commitTextDirect(ch)
            if (isShiftOn && ch.length == 1 && ch[0].isLetter()) {
                isShiftOn = false
                refreshKeyboardColorsAndKeys()
            }
            return
        }

        if (!isSymbolMode && isT9Mode && isChineseMode && ch.length == 1 && ch[0] in '2'..'9') {
            composingBuffer.append(ch)
            syncComposingToIc()
            updateCandidates()
            return
        }

        if (!isSymbolMode && !isT9Mode && isChineseMode && ch == "'" && composingBuffer.isNotEmpty()) {
            if (!composingBuffer.endsWith("'")) {
                composingBuffer.append("'")
                syncComposingToIc()
                updateCandidates()
            }
            return
        }

        if (isSymbolMode || (ch.length == 1 && !ch[0].isLetter())) {
            commitPunctuationWithComposing(ch)
            return
        }

        if (isChineseMode) {
            composingBuffer.append(ch.lowercase())
        } else {
            composingBuffer.append(ch)
        }
        if (isShiftOn) {
            isShiftOn = false
            refreshKeyboardColorsAndKeys()
        }
        syncComposingToIc()
        updateCandidates()
    }

    private fun commitPunctuationWithComposing(punct: String) {
        if (composingBuffer.isNotEmpty()) {
            if (isChineseMode) {
                val top = computeCurrentCandidates().firstOrNull { it.score < 90f }
                if (top != null) {
                    commitCandidate(top, allowPartialOnly = false)
                } else {
                    flushComposingRaw()
                }
            } else {
                flushComposingRaw()
            }
        }
        commitTextDirect(punct)
    }

    private fun clearComposingBuffer() {
        val composingLength = composingBuffer.length
        val committedLength = lastCommittedText.length
        if (composingLength == 0 && committedLength == 0) return

        composingBuffer.clear()
        clearPendingAutoPhrase()
        isInternalComposingUpdate = true
        try {
            val ic = currentInputConnection
            ic?.setComposingText("", 1)
            ic?.finishComposingText()
            // Remove text committed by this IME session as well as the active pinyin draft.
            // Keep the deletion bounded to text tracked by this service.
            if (committedLength > 0) {
                ic?.deleteSurroundingText(committedLength, 0)
            }
            lastCommittedText = ""
        } finally {
            isInternalComposingUpdate = false
        }
        updateCandidates()
    }

    private fun onBackspace() {
        if (composingBuffer.isNotEmpty()) {
            composingBuffer.deleteCharAt(composingBuffer.length - 1)
            isInternalComposingUpdate = true
            try {
                val ic = currentInputConnection
                if (composingBuffer.isNotEmpty()) {
                    ic?.setComposingText(composingBuffer.toString(), 1)
                } else {
                    ic?.setComposingText("", 1)
                    ic?.finishComposingText()
                }
            } finally {
                isInternalComposingUpdate = false
            }
            updateCandidates()
        } else {
            val ic = currentInputConnection ?: return
            ic.deleteSurroundingText(1, 0)
            if (!isPasswordField && lastCommittedText.isNotEmpty()) {
                lastCommittedText = lastCommittedText.dropLast(1)
            }
            updateCandidates()
        }
    }

    private fun onSpacePressed() {
        if (composingBuffer.isNotEmpty()) {
            val candidates = computeCurrentCandidates()
            val top = candidates.firstOrNull()
            if (top != null) {
                commitCandidate(top)
                return
            }
        }
        commitTextDirect(" ")
    }

    private fun onEnterPressed() {
        if (composingBuffer.isNotEmpty()) {
            flushComposingRaw()
            return
        }
        val ic = currentInputConnection ?: return
        val handled = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_DONE -> ic.performEditorAction(currentImeAction)
            else -> false
        }
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun clearPendingAutoPhrase() {
        pendingPhrasePinyin.clear()
        pendingPhraseText.clear()
    }

    private fun flushComposingRaw() {
        clearPendingAutoPhrase()
        if (composingBuffer.isEmpty()) return
        val raw = composingBuffer.toString()
        composingBuffer.clear()
        commitTextDirect(raw)
    }

    private fun commitTextDirect(text: String) {
        clearPendingAutoPhrase()
        val paired = if (!isPasswordField) KeySwipeSymbols.resolveAutoPair(text) else null
        val output = paired?.first ?: text
        val moveBack = paired?.second ?: 0
        isInternalComposingUpdate = true
        try {
            val ic = currentInputConnection
            if (ic != null) {
                if (moveBack > 0) {
                    ic.beginBatchEdit()
                    try {
                        ic.commitText(output, 1)
                        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                        if (extracted != null && extracted.selectionStart >= moveBack) {
                            val target = extracted.selectionStart - moveBack
                            ic.setSelection(target, target)
                        } else {
                            repeat(moveBack) {
                                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
                                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
                            }
                        }
                    } finally {
                        ic.endBatchEdit()
                    }
                } else {
                    ic.commitText(output, 1)
                }
            }
        } finally {
            isInternalComposingUpdate = false
        }
        if (!isPasswordField && !isDirectLatinField) {
            lastCommittedText = (lastCommittedText + output).takeLast(24)
        }
        updateCandidates()
    }

    private fun commitCandidate(item: CandidateItem, allowPartialOnly: Boolean = true) {
        val raw = composingBuffer.toString()
        if (item.isPrediction && item.text.startsWith("@") && item.matchedInput.isNotEmpty()) {
            composingBuffer.clear()
            clearPendingAutoPhrase()
            val completion = raw + item.matchedInput
            isInternalComposingUpdate = true
            try {
                currentInputConnection?.commitText(completion, 1)
            } finally {
                isInternalComposingUpdate = false
            }
            if (!isPasswordField && !isDirectLatinField) {
                lastCommittedText = (lastCommittedText + completion).takeLast(24)
            }
            updateCandidates()
            return
        }
        val trimmedRaw = raw.trim()
        val consumed = if (allowPartialOnly) item.consumedLength else 0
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

        composingBuffer.clear()
        if (remaining.isNotEmpty()) {
            composingBuffer.append(remaining)
        }

        val output = if (!isChineseMode && remaining.isEmpty() && typingPrefs.smartSpace && !item.text.endsWith(" ")) {
            "${item.text} "
        } else {
            item.text
        }
        isInternalComposingUpdate = true
        try {
            val ic = currentInputConnection
            ic?.beginBatchEdit()
            try {
                ic?.commitText(output, 1)
                if (remaining.isNotEmpty()) {
                    ic?.setComposingText(remaining, 1)
                }
            } finally {
                ic?.endBatchEdit()
            }
        } finally {
            isInternalComposingUpdate = false
        }
        if (!isPasswordField && !isDirectLatinField) {
            lastCommittedText = (lastCommittedText + item.text).takeLast(24)
            val freqTarget = if (allowPartialOnly) item else item.copy(consumedLength = 0)
            val freqKeys = SmartTypingEngine.resolveFrequencyKeys(raw, freqTarget)
            if (freqKeys.isNotEmpty()) {
                wordFrequencyStore.recordSelection(freqKeys, item.text)
            }
            val cleanStepPy = originalPortion.trim().lowercase().replace("'", "")
            if (isChineseMode && !item.isPrediction && item.score < 90f && cleanStepPy.all { it in 'a'..'z' }) {
                if (remaining.isNotEmpty()) {
                    pendingPhrasePinyin.append(cleanStepPy)
                    pendingPhraseText.append(item.text)
                } else if (pendingPhraseText.isNotEmpty()) {
                    val combinedWord = pendingPhraseText.toString() + item.text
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
        } else {
            clearPendingAutoPhrase()
        }

        if (item.isAutoFixed && originalPortion.isNotBlank() && item.text != originalPortion) {
            serviceScope.launch(Dispatchers.IO) {
                try {
                    dictionaryRepository.logCorrection(
                        originalInput = originalPortion,
                        correctedText = item.text,
                        source = "系统键盘",
                        reason = item.fixHint ?: "防误触纠错",
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to log IME correction", e)
                }
            }
        }
        updateCandidates()
    }

    private fun computeCurrentCandidates(): List<CandidateItem> {
        val raw = composingBuffer.toString()
        if (!isPasswordField) {
            val beforeCursor = (currentInputConnection?.getTextBeforeCursor(64, 0)?.toString()
                ?: lastCommittedText) + raw
            val emailCandidates = SmartTypingEngine.getEmailDomainCandidates(beforeCursor)
            if (emailCandidates.isNotEmpty()) return emailCandidates
        }
        if (isDirectLatinField) return emptyList()
        val wordFrequencies = wordFrequencyStore.getSnapshot()
        val importedLexicon = importedLexiconStore.getSnapshot()
        return if (raw.isNotEmpty()) {
            if (isChineseMode) {
                SmartTypingEngine.getChineseCandidates(
                    rawBuffer = raw,
                    customShortcuts = customShortcuts,
                    prefs = typingPrefs,
                    isT9 = isT9Mode,
                    maxResults = 36,
                    wordFrequencies = wordFrequencies,
                    importedLexicon = importedLexicon,
                )
            } else {
                SmartTypingEngine.getEnglishCandidates(
                    currentWord = raw,
                    customShortcuts = customShortcuts,
                    prefs = typingPrefs,
                    maxResults = 12,
                    wordFrequencies = wordFrequencies,
                )
            }
        } else {
            SmartTypingEngine.getLocalPredictions(lastCommittedText, isChineseMode)
        }
    }

    private fun updateCandidates() {
        val raw = composingBuffer.toString()
        val items = computeCurrentCandidates()
        publishComposeKeyboardState(items)
        val dark = isDarkMode()
        composingLabel?.apply {
            if (raw.isNotEmpty()) {
                visibility = View.VISIBLE
                text = raw
                setTextColor(if (dark) Color.parseColor("#93C5FD") else Color.parseColor("#2563EB"))
            } else {
                visibility = View.GONE
            }
        }
        quickToolRow?.visibility = if (raw.isEmpty()) View.VISIBLE else View.GONE
        // Segmentation now has a full-size dedicated keyboard key.
        // Keep the composing strip uncluttered and avoid a tiny duplicate target.
        splitChipView?.visibility = View.GONE

        val row = candidatesRow ?: return
        row.removeAllViews()
        candidatesScroll?.scrollTo(0, 0)

        val chipBg = if (dark) Color.parseColor("#1E293B") else Color.WHITE
        val chipFixedBg = if (dark) Color.parseColor("#4A2008") else Color.parseColor("#FFEDD5")
        val chipFixedText = if (dark) Color.parseColor("#FED7AA") else Color.parseColor("#9A3412")
        val chipText = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
        val accentText = if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB")

        candidatesMoreView?.visibility = if (raw.isNotEmpty() && items.size > 3) View.VISIBLE else View.GONE
        candidatesMoreView?.apply {
            val moreBg = if (dark) Color.parseColor("#334155") else Color.parseColor("#DBEAFE")
            background = GradientDrawable().apply {
                setColor(moreBg)
                cornerRadius = dp(14f).toFloat()
            }
            setTextColor(if (dark) Color.parseColor("#BFDBFE") else Color.parseColor("#1D4ED8"))
            contentDescription = "展开全部候选字"
        }
        items.forEachIndexed { idx, item ->
            val label = if (item.isAutoFixed && !item.fixHint.isNullOrBlank()) {
                "${item.text}·改"
            } else item.text

            val tv = TextView(this).apply {
                text = label
                textSize = 15f
                typeface = if (idx == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val isEmailChip = item.isPrediction && item.text.startsWith("@")
                setTextColor(
                    when {
                        item.isAutoFixed -> chipFixedText
                        isEmailChip || (idx == 0 && raw.isNotEmpty()) -> accentText
                        else -> chipText
                    },
                )
                gravity = Gravity.CENTER
                setPadding(dp(14f), dp(4f), dp(14f), dp(4f))
                background = GradientDrawable().apply {
                    setColor(if (item.isAutoFixed) chipFixedBg else chipBg)
                    cornerRadius = dp(18f).toFloat()
                }
                setOnClickListener {
                    performHaptic(this)
                    commitCandidate(item)
                }
                if (!item.isPrediction && item.score < 90f && raw.isNotEmpty()) {
                    setOnLongClickListener {
                        performHaptic(this)
                        showInlineCandidateTuneBar(raw, item)
                        true
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(38f),
            ).apply { marginEnd = dp(6f) }
            row.addView(tv, lp)
        }
    }

    private fun showExpandedCandidates() {
        val raw = composingBuffer.toString()
        if (raw.isEmpty()) return
        val items = computeCurrentCandidates()
        if (items.isEmpty()) return
        val labels = items.map { item ->
            if (item.isAutoFixed && !item.fixHint.isNullOrBlank()) {
                "${item.text}·改"
            } else {
                item.text
            }
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("选择候选字")
            .setItems(labels) { _, which ->
                items.getOrNull(which)?.let { candidate ->
                    candidatesMoreView?.let { performHaptic(it) }
                    commitCandidate(candidate)
                }
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showCandidateTuneDialog(item: CandidateItem) {
        val raw = composingBuffer.toString()
        if (raw.isEmpty() || item.isPrediction || item.score >= 90f) return
        val keys = SmartTypingEngine.resolveFrequencyKeys(raw, item)
        AlertDialog.Builder(this)
            .setTitle("调整候选词：${item.text}")
            .setItems(arrayOf("置顶这个词", "屏蔽这个词", "取消")) { _, which ->
                when (which) {
                    0 -> {
                        if (keys.isNotEmpty()) wordFrequencyStore.pinWord(keys, item.text)
                        Toast.makeText(this, "已置顶「${item.text}」", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        if (keys.isNotEmpty()) wordFrequencyStore.suppressWord(keys, item.text)
                        Toast.makeText(this, "已屏蔽「${item.text}」", Toast.LENGTH_SHORT).show()
                    }
                }
                updateCandidates()
            }
            .show()
    }

    private fun showInlineCandidateTuneBar(raw: String, item: CandidateItem) {
        val row = candidatesRow ?: return
        row.removeAllViews()
        candidatesScroll?.scrollTo(0, 0)
        val dark = isDarkMode()
        val pinBg = if (dark) Color.parseColor("#1D4ED8") else Color.parseColor("#2563EB")
        val blockBg = if (dark) Color.parseColor("#7F1D1D") else Color.parseColor("#FEE2E2")
        val blockText = if (dark) Color.parseColor("#FECACA") else Color.parseColor("#991B1B")
        val cancelBg = if (dark) Color.parseColor("#1E293B") else Color.WHITE
        val cancelText = if (dark) Color.parseColor("#E2E8F0") else Color.parseColor("#334155")
        val keys = SmartTypingEngine.resolveFrequencyKeys(raw, item)

        fun addChip(label: String, bg: Int, fg: Int, onClick: () -> Unit) {
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(fg)
                gravity = Gravity.CENTER
                setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(16f).toFloat()
                }
                setOnClickListener {
                    performHaptic(this)
                    onClick()
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(34f),
            ).apply { marginEnd = dp(6f) }
            row.addView(chip, lp)
        }

        addChip("置顶「${item.text}」", pinBg, Color.WHITE) {
            if (keys.isNotEmpty()) wordFrequencyStore.pinWord(keys, item.text)
            Toast.makeText(this, "已将「${item.text}」设为首选置顶", Toast.LENGTH_SHORT).show()
            updateCandidates()
        }
        addChip("屏蔽「${item.text}」", blockBg, blockText) {
            if (keys.isNotEmpty()) wordFrequencyStore.suppressWord(keys, item.text)
            Toast.makeText(this, "已屏蔽「${item.text}」，可在 词库→词频 恢复", Toast.LENGTH_SHORT).show()
            updateCandidates()
        }
        addChip("取消", cancelBg, cancelText) {
            updateCandidates()
        }
    }

    private fun triggerAiCorrectionOnCursor() {
        if (isPasswordField) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(120, 0)?.toString().orEmpty()
        val combined = (before + composingBuffer.toString()).trim()
        if (combined.isEmpty()) {
            Toast.makeText(this, "先打几个字再点 AI 纠错", Toast.LENGTH_SHORT).show()
            return
        }

        aiJob?.cancel()
        aiChipView?.text = "纠错中…"
        aiJob = serviceScope.launch {
            try {
                val result = aiRepository.correctText(combined)
                if (result.hasChanges && result.correctedText.isNotBlank()) {
                    val activeIc = currentInputConnection ?: return@launch
                    val currentBefore = activeIc.getTextBeforeCursor(before.length, 0)?.toString().orEmpty()
                    if (before.isNotEmpty() && currentBefore != before) {
                        Toast.makeText(
                            this@ZhiJianInputMethodService,
                            "光标位置已变化，已取消自动替换",
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@launch
                    }
                    isInternalComposingUpdate = true
                    try {
                        activeIc.beginBatchEdit()
                        try {
                            if (before.isNotEmpty()) {
                                activeIc.deleteSurroundingText(before.length, 0)
                            }
                            composingBuffer.clear()
                            activeIc.commitText(result.correctedText, 1)
                        } finally {
                            activeIc.endBatchEdit()
                        }
                    } finally {
                        isInternalComposingUpdate = false
                    }
                    lastCommittedText = result.correctedText.takeLast(24)
                    dictionaryRepository.logCorrection(
                        originalInput = combined,
                        correctedText = result.correctedText,
                        source = "AI纠错",
                        reason = result.explanation.take(24),
                    )
                    Toast.makeText(
                        this@ZhiJianInputMethodService,
                        "已纠错：${result.explanation}",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    Toast.makeText(
                        this@ZhiJianInputMethodService,
                        "未发现明显错别字",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "IME AI correction failed", e)
                Toast.makeText(
                    this@ZhiJianInputMethodService,
                    "AI 纠错失败：${e.localizedMessage ?: "请先在主应用配置 API Key"}",
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                aiChipView?.text = "✨ AI纠错"
                updateCandidates()
            }
        }
    }





    private fun sendCursorKeyEvent(keyCode: Int) {
        val ic = currentInputConnection ?: return
        val meta = if (isSelectMode) {
            KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        } else {
            0
        }
        val now = System.currentTimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    private fun startRepeatArrow(keyCode: Int) {
        stopRepeatArrow()
        repeatKeyCode = keyCode
        mainHandler.postDelayed(repeatKeyRunnable, REPEAT_ARROW_INITIAL_DELAY_MS)
    }

    private fun stopRepeatArrow() {
        repeatKeyCode = null
        mainHandler.removeCallbacks(repeatKeyRunnable)
    }

    private fun performCopyAction() {
        if (isPasswordField) return
        val ic = currentInputConnection ?: return
        val ok = ic.performContextMenuAction(android.R.id.copy)
        if (ok) {
            mainHandler.postDelayed({
                if (!isPasswordField) clipboardStore.syncFromSystemClipboard()
            }, 120L)
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "请先选中文字再复制", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performCutAction() {
        if (isPasswordField) return
        val ic = currentInputConnection ?: return
        val ok = ic.performContextMenuAction(android.R.id.cut)
        if (ok) {
            mainHandler.postDelayed({
                if (!isPasswordField) clipboardStore.syncFromSystemClipboard()
            }, 120L)
            Toast.makeText(this, "已剪切", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "请先选中文字再剪切", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performPasteLatest() {
        val ic = currentInputConnection ?: return
        val synced = if (!isPasswordField) clipboardStore.syncFromSystemClipboard() else null
        val fallback = if (!isPasswordField) clipboardStore.getSnapshot().firstOrNull()?.text else null
        val pasted = ic.performContextMenuAction(android.R.id.paste)
        if (!pasted) {
            val text = synced ?: fallback
            if (!text.isNullOrEmpty()) {
                commitTextDirect(text)
            } else {
                Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun syncEmojiKaomojiInIme(silent: Boolean) {
        if (isEmojiUpdating) return
        isEmojiUpdating = true
        publishComposeKeyboardState()
        if (!silent && isEmojiMode) refreshKeyboardColorsAndKeys()
        serviceScope.launch {
            try {
                val res = EmojiKaomojiSyncRepository.fetchLatest()
                emojiKaomojiStore.applyRemoteUpdate(
                    emojis = res.emojis,
                    emojiVersion = res.emojiVersion,
                    kaomoji = res.kaomoji,
                    mirrorName = res.usedMirror,
                    updatedAtMillis = res.updatedAtMillis,
                )
                if (!silent) {
                    Toast.makeText(
                        this@ZhiJianInputMethodService,
                        "已更新至 Emoji ${res.emojiVersion}（${res.emojiCount} 个）与颜文字 ${res.kaomojiCount} 个",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "IME emoji/kaomoji sync failed (silent=$silent)", e)
                if (!silent) {
                    Toast.makeText(
                        this@ZhiJianInputMethodService,
                        "表情更新失败：${e.localizedMessage ?: "请检查网络"}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } finally {
                isEmojiUpdating = false
                publishComposeKeyboardState()
                if (isEmojiMode) refreshKeyboardColorsAndKeys()
            }
        }
    }



    companion object {
        private const val TAG = "ZhiJianIME"
        private const val REPEAT_DELETE_INITIAL_DELAY_MS = 380L
        private const val REPEAT_DELETE_INTERVAL_MS = 55L
        private const val REPEAT_ARROW_INITIAL_DELAY_MS = 340L
        private const val REPEAT_ARROW_INTERVAL_MS = 80L
    }
}

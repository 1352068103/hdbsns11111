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

    private var keyPopupWindow: PopupWindow? = null
    private var keyPopupLabel: TextView? = null

    private var isRepeatDeleting = false
    private val repeatDeleteRunnable = object : Runnable {
        override fun run() {
            if (!isRepeatDeleting) return
            onBackspace()
            mainHandler.postDelayed(this, REPEAT_DELETE_INTERVAL_MS)
        }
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
        stopRepeatDelete()
        stopRepeatArrow()
        dismissKeyPopup()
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
        stopRepeatDelete()
        stopRepeatArrow()
        dismissKeyPopup()
        clearPendingAutoPhrase()
        if (composingBuffer.isNotEmpty()) {
            composingBuffer.clear()
            finishComposingInConnection()
        }
        aiJob?.cancel()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        stopRepeatDelete()
        stopRepeatArrow()
        dismissKeyPopup()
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

    private fun applyRootInsetsPadding() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val topPad = dp(if (isLandscape) 3f else 4f)
        val bottomPad = dp(if (isLandscape) 4f else 8f) + navBarBottomInsetPx
        val leftPad = dp(2f) + navBarLeftInsetPx
        val rightPad = dp(2f) + navBarRightInsetPx
        rootLayout?.setPadding(leftPad, topPad, rightPad, bottomPad)
    }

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

    private fun refreshKeyboardColorsAndKeys() {
        val dark = isDarkMode()
        val trayBg = if (dark) Color.parseColor("#11192B") else Color.parseColor("#EBF0F7")
        val keyBg = if (dark) Color.parseColor("#25324B") else Color.WHITE
        val keyShadow = if (dark) Color.parseColor("#0A101E") else Color.parseColor("#C6D1E0")
        val funcBg = if (dark) Color.parseColor("#192338") else Color.parseColor("#DDE4EE")
        val funcShadow = if (dark) Color.parseColor("#080D18") else Color.parseColor("#B6C2D2")
        val accentBg = if (dark) Color.parseColor("#3B82F6") else Color.parseColor("#2563EB")
        val accentShadow = if (dark) Color.parseColor("#1D4ED8") else Color.parseColor("#1E3A8A")
        val keyText = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
        val subTextColor = if (dark) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
        val aiText = if (dark) Color.parseColor("#FED7AA") else Color.parseColor("#9A3412")
        val aiBg = if (dark) Color.parseColor("#4A2008") else Color.parseColor("#FFEDD5")

        rootLayout?.setBackgroundColor(trayBg)
        // Always hide the legacy split chip; the full-size keyboard key replaces it.
        splitChipView?.visibility = View.GONE
        t9ChipView?.visibility = View.GONE
        aiChipView?.apply {
            visibility = if (isPasswordField) View.GONE else View.VISIBLE
            setTextColor(aiText)
            background = GradientDrawable().apply {
                setColor(aiBg)
                cornerRadius = dp(18f).toFloat()
            }
        }

        val body = keyboardBody ?: return
        body.removeAllViews()

        val screenHeightDp = resources.configuration.screenHeightDp.takeIf { it > 0 } ?: 800
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val rowCount = if (!isSymbolMode && !isClipboardMode && !isEmojiMode && !isEditCursorMode && typingPrefs.showNumberRow) 5 else 4
        val toolbarDp = if (isLandscape) 32f else 38f
        val candidateDp = if (isLandscape) 34f else 40f
        val rowGapDp = if (isLandscape) 3f else 6f
        val maxTotalKbDp = screenHeightDp * (if (isLandscape) 0.62f else 0.48f)
        val budgetPerRowDp = ((maxTotalKbDp - toolbarDp - candidateDp - 14f - rowGapDp * (rowCount - 1)) / rowCount)
            .coerceAtLeast(34f)
        val desiredKeyDp = 50f * typingPrefs.keyHeightScale
        val baseKeyDp = minOf(desiredKeyDp, budgetPerRowDp)
        val letterExtraDp = if (isLandscape) 0f else (budgetPerRowDp - baseKeyDp).coerceIn(0f, 3f)
        val keyHeight = dp(baseKeyDp)
        val bottomRowHeight = (keyHeight - dp(2f)).coerceAtLeast(dp(34f))
        val rowGapPx = dp(rowGapDp)
        val letterExtraPx = dp(letterExtraDp)

        applyRootInsetsPadding()
        composingBarView?.layoutParams = (composingBarView?.layoutParams as? LinearLayout.LayoutParams)?.apply {
            height = dp(toolbarDp)
        }
        topBarView?.layoutParams = (topBarView?.layoutParams as? LinearLayout.LayoutParams)?.apply {
            height = dp(candidateDp)
        }
        aiChipView?.apply {
            minHeight = dp(if (isLandscape) 26f else 32f)
            setPadding(dp(if (isLandscape) 8f else 11f), dp(if (isLandscape) 2f else 4f), dp(if (isLandscape) 8f else 11f), dp(if (isLandscape) 2f else 4f))
            layoutParams = (layoutParams as? LinearLayout.LayoutParams)?.apply {
                height = dp(if (isLandscape) 28f else 32f)
            }
        }

        val accentTextColor = if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB")
        val activeChipBg = if (dark) Color.parseColor("#1E3A8A") else Color.parseColor("#DBEAFE")

        fun styleToolChip(chip: TextView?, active: Boolean, visible: Boolean = true) {
            chip?.apply {
                visibility = if (visible) View.VISIBLE else View.GONE
                setTextColor(if (active) accentTextColor else keyText)
                background = GradientDrawable().apply {
                    setColor(if (active) activeChipBg else funcBg)
                    cornerRadius = dp(9f).toFloat()
                }
            }
        }
        styleToolChip(quickEmojiChip, isEmojiMode, visible = true)
        styleToolChip(quickClipChip, isClipboardMode, visible = !isPasswordField)
        styleToolChip(quickPasteChip, false, visible = true)
        styleToolChip(quickCopyChip, false, visible = !isPasswordField)
        styleToolChip(quickEditChip, isEditCursorMode || isSelectMode, visible = true)
        quickEditChip?.text = if (isSelectMode) "选择中" else "方向/选"

        if (isEmojiMode) {
            buildEmojiKaomojiPanel(
                body = body,
                panelHeight = (keyHeight * 4) + dp(rowGapDp * 3f),
                keyBg = keyBg,
                funcBg = funcBg,
                activeBg = activeChipBg,
                keyText = keyText,
                subTextColor = subTextColor,
                accentText = accentTextColor,
            )
            return
        }

        if (isClipboardMode) {
            buildClipboardPanel(
                body = body,
                panelHeight = (keyHeight * 4) + dp(rowGapDp * 3f),
                keyBg = keyBg,
                funcBg = funcBg,
                keyText = keyText,
                subTextColor = subTextColor,
                accentText = accentTextColor,
                dark = dark,
            )
            return
        }

        if (isEditCursorMode) {
            buildEditCursorPanel(
                body = body,
                keyHeight = keyHeight,
                keyBg = keyBg,
                keyShadow = keyShadow,
                funcBg = funcBg,
                funcShadow = funcShadow,
                accentBg = accentBg,
                accentShadow = accentShadow,
                activeBg = activeChipBg,
                keyText = keyText,
                accentText = accentTextColor,
            )
            return
        }

        if (isSymbolMode && !showMoreSymbols) {
            buildNumpadGrid(
                body = body,
                keyHeight = keyHeight + dp(letterExtraDp),
                keyBg = keyBg,
                keyShadow = keyShadow,
                funcBg = funcBg,
                funcShadow = funcShadow,
                accentBg = accentBg,
                accentShadow = accentShadow,
                keyText = keyText,
                subTextColor = subTextColor,
                accentText = accentTextColor,
            )
            return
        }

        when {
            isSymbolMode -> buildSymbolGrid(body, keyHeight, keyBg, keyShadow, funcBg, funcShadow, keyText)
            isT9Mode && isChineseMode && !isDirectLatinField ->
                buildT9Grid(body, keyHeight, keyBg, keyShadow, funcBg, funcShadow, keyText)
            else -> buildQwertyGrid(
                body = body,
                keyHeight = keyHeight,
                letterExtraPx = letterExtraPx,
                rowGapPx = rowGapPx,
                keyBg = keyBg,
                keyShadow = keyShadow,
                funcBg = funcBg,
                funcShadow = funcShadow,
                accentBg = accentBg,
                accentShadow = accentShadow,
                keyText = keyText,
                subTextColor = subTextColor,
            )
        }

        // Bottom control row
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = rowGapPx }
        }

        bottomRow.addView(
            makeKeyView(
                label = if (isSymbolMode) "返回" else "123",
                weight = 1.22f,
                heightPx = bottomRowHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 14f,
            ) {
                if (isSymbolMode && isDirectLatinField) {
                    isSymbolMode = false
                    showMoreSymbols = false
                } else {
                    flushComposingRaw()
                    isSymbolMode = !isSymbolMode
                    // Open the full categorized symbol picker directly from 123.
                    // The secondary 123 control inside the picker still opens the numpad.
                    showMoreSymbols = isSymbolMode
                }
                refreshKeyboardColorsAndKeys()
            },
        )

        if (isSymbolMode) {
            bottomRow.addView(
                makeKeyView(
                    label = "123",
                    weight = 1.12f,
                    heightPx = bottomRowHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB"),
                    textSizeSp = 14f,
                ) {
                    showMoreSymbols = false
                    refreshKeyboardColorsAndKeys()
                },
            )
        } else {
            bottomRow.addView(
                makeKeyView(
                    label = if (isChineseMode) "中" else "EN",
                    weight = 1.12f,
                    heightPx = bottomRowHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB"),
                    textSizeSp = 14.5f,
                ) {
                    flushComposingRaw()
                    if (!isDirectLatinField) {
                        isChineseMode = !isChineseMode
                        preferredChineseBeforeDirect = isChineseMode
                        if (!isChineseMode && isT9Mode) {
                            isT9Mode = false
                        }
                    }
                    isSymbolMode = false
                    showMoreSymbols = false
                    refreshKeyboardColorsAndKeys()
                    updateCandidates()
                },
            )
        }

        bottomRow.addView(
            makeKeyView(
                label = when {
                    isPasswordField -> "密码输入"
                    isDirectLatinField -> "English"
                    isChineseMode -> "智键拼音"
                    else -> "English"
                },
                weight = 4.20f,
                heightPx = bottomRowHeight,
                bg = keyBg,
                shadow = keyShadow,
                textColor = subTextColor,
                textSizeSp = 12.5f,
            ) {
                onSpacePressed()
            },
        )

        if (isSymbolMode) {
            bottomRow.addView(
                makeBackspaceKeyView(
                    weight = 1.0f,
                    heightPx = bottomRowHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                ),
            )
        } else {
            val commaChar = if (isChineseMode && !isDirectLatinField) "，" else ","
            val periodChar = if (isChineseMode && !isDirectLatinField) "。" else "."
            bottomRow.addView(
                makeKeyView(
                    label = commaChar,
                    weight = 1.0f,
                    heightPx = bottomRowHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                    textSizeSp = 18f,
                    swipeHint = periodChar,
                    subTextColor = subTextColor,
                    onSwipeUp = { commitPunctuationWithComposing(periodChar) },
                ) {
                    commitPunctuationWithComposing(commaChar)
                },
            )
        }

        bottomRow.addView(
            makeKeyView(
                label = enterActionLabel(),
                weight = 1.46f,
                heightPx = bottomRowHeight,
                bg = accentBg,
                shadow = accentShadow,
                textColor = Color.WHITE,
                textSizeSp = 14f,
            ) {
                onEnterPressed()
            },
        )

        body.addView(bottomRow)
    }

    private fun buildNumpadGrid(
        body: LinearLayout,
        keyHeight: Int,
        keyBg: Int,
        keyShadow: Int,
        funcBg: Int,
        funcShadow: Int,
        accentBg: Int,
        accentShadow: Int,
        keyText: Int,
        subTextColor: Int,
        accentText: Int,
    ) {
        val digitRows = listOf(
            Triple("+", listOf("1", "2", "3"), "BACKSPACE"),
            Triple("-", listOf("4", "5", "6"), "SPACE"),
            Triple("*", listOf("7", "8", "9"), "/"),
        )
        digitRows.forEach { (leftOp, digits, rightKey) ->
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(6f) }
            }
            rowView.addView(
                makeKeyView(
                    label = leftOp,
                    weight = 1f,
                    heightPx = keyHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                    textSizeSp = 22f,
                ) {
                    onCharPressed(leftOp)
                },
            )
            for (digit in digits) {
                rowView.addView(
                    makeKeyView(
                        label = digit,
                        weight = 1.45f,
                        heightPx = keyHeight,
                        bg = keyBg,
                        shadow = keyShadow,
                        textColor = keyText,
                        textSizeSp = 30f,
                        showPopup = typingPrefs.keyPopup,
                    ) {
                        onCharPressed(digit)
                    },
                )
            }
            when (rightKey) {
                "BACKSPACE" -> rowView.addView(
                    makeBackspaceKeyView(
                        weight = 1.05f,
                        heightPx = keyHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = keyText,
                    ),
                )
                "SPACE" -> rowView.addView(
                    makeKeyView(
                        label = "空格",
                        weight = 1.05f,
                        heightPx = keyHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = subTextColor,
                        textSizeSp = 14f,
                    ) {
                        onSpacePressed()
                    },
                )
                else -> rowView.addView(
                    makeKeyView(
                        label = rightKey,
                        weight = 1.05f,
                        heightPx = keyHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = keyText,
                        textSizeSp = 22f,
                    ) {
                        onCharPressed(rightKey)
                    },
                )
            }
            body.addView(rowView)
        }

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5f) }
        }
        bottomRow.addView(
            makeKeyView(
                label = "返回",
                weight = 1f,
                heightPx = keyHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 15.5f,
            ) {
                isSymbolMode = false
                showMoreSymbols = false
                refreshKeyboardColorsAndKeys()
            },
        )
        bottomRow.addView(
            makeKeyView(
                label = "符号",
                weight = 1.45f,
                heightPx = keyHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = accentText,
                textSizeSp = 15.5f,
            ) {
                showMoreSymbols = true
                refreshKeyboardColorsAndKeys()
            },
        )
        bottomRow.addView(
            makeKeyView(
                label = "0",
                weight = 1.45f,
                heightPx = keyHeight,
                bg = keyBg,
                shadow = keyShadow,
                textColor = keyText,
                textSizeSp = 30f,
                showPopup = typingPrefs.keyPopup,
            ) {
                onCharPressed("0")
            },
        )
        bottomRow.addView(
            makeKeyView(
                label = ".",
                weight = 1.45f,
                heightPx = keyHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 26f,
            ) {
                onCharPressed(".")
            },
        )
        bottomRow.addView(
            makeKeyView(
                label = enterActionLabel(),
                weight = 1.05f,
                heightPx = keyHeight,
                bg = accentBg,
                shadow = accentShadow,
                textColor = Color.WHITE,
                textSizeSp = 15.5f,
            ) {
                onEnterPressed()
            },
        )
        body.addView(bottomRow)
    }

    private fun buildSymbolGrid(
        body: LinearLayout,
        keyHeight: Int,
        keyBg: Int,
        keyShadow: Int,
        funcBg: Int,
        funcShadow: Int,
        keyText: Int,
    ) {
        val categories = listOf(
            "中文标点" to "， 。 ！ ？ 、 ； ： 「 」 『 』 （ ） 【 】 《 》 〈 〉 …… —— · 〃 々 〜",
            "英文符号" to ", . ! ? : ; @ # $ % & * _ - + = / \\ | ~ ` ' \" < >",
            "数学" to "＋ － × ÷ ＝ ≠ ≈ ＜ ＞ ≤ ≥ ± ∓ ∞ √ ∛ ∑ ∏ ∫ ∮ ∂ ∆ ∇ π θ α β",
            "货币单位" to "¥ ￥ $ € £ ₩ ₹ ₽ ₺ ₫ ฿ ₴ ₦ ₱ ¢ 元 圆 ℃ ℉ ° ′ ″ ㎜ ㎝ ㎞ ㎡",
            "括号" to "( ) [ ] { } < > （ ） 【 】 〔 〕 〖 〗 《 》 「 」 『 』 〈 〉 ⟨ ⟩",
            "箭头" to "← → ↑ ↓ ↔ ↕ ↖ ↗ ↘ ↙ ⇐ ⇒ ⇑ ⇓ ⇔ ➜ ➤ ➔ ➡ ⬅ ⬆ ⬇ ↩ ↪",
            "星形装饰" to "★ ☆ ✦ ✧ ✩ ✪ ✫ ✬ ✭ ✮ ✯ ✰ ✨ ❖ ◆ ◇ ■ □ ● ○ ◎ ◉ ♡ ♥",
            "法律技术" to "© ® ™ ℠ § ¶ № ※ † ‡ ‰ ‱ ℅ ℗ ℮ ⌘ ⌥ ⌃ ⇧ ⌫ ⏎",
            "序号单位" to "① ② ③ ④ ⑤ ⑥ ⑦ ⑧ ⑨ ⑩ ⑪ ⑫ Ⅰ Ⅱ Ⅲ Ⅳ Ⅴ Ⅵ Ⅶ Ⅷ Ⅸ Ⅹ ½ ⅓ ¼ ¾",
        )
        selectedSymbolCategory = selectedSymbolCategory.coerceIn(categories.indices)
        val dark = isDarkMode()
        val activeBg = if (dark) Color.parseColor("#1D4ED8") else Color.parseColor("#DBEAFE")
        val activeText = if (dark) Color.WHITE else Color.parseColor("#1D4ED8")

        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(38f),
            )
        }
        val categoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        categories.forEachIndexed { index, pair ->
            val chip = TextView(this).apply {
                text = pair.first
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10f), 0, dp(10f), 0)
                setTextColor(if (index == selectedSymbolCategory) activeText else keyText)
                background = GradientDrawable().apply {
                    setColor(if (index == selectedSymbolCategory) activeBg else funcBg)
                    cornerRadius = dp(12f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(32f),
                ).apply { marginEnd = dp(5f) }
                setOnClickListener {
                    selectedSymbolCategory = index
                    refreshKeyboardColorsAndKeys()
                }
            }
            categoryRow.addView(chip)
        }
        categoryScroll.addView(categoryRow)
        body.addView(categoryScroll)

        val symbols = categories[selectedSymbolCategory].second
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .distinct()
        val columns = 10
        symbols.chunked(columns).forEach { chunk ->
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(4f) }
            }
            chunk.forEach { symbol ->
                rowView.addView(
                    makeKeyView(
                        label = symbol,
                        weight = 1f,
                        heightPx = keyHeight,
                        bg = keyBg,
                        shadow = keyShadow,
                        textColor = keyText,
                        textSizeSp = if (symbol.length > 1) 15f else 19f,
                        showPopup = typingPrefs.keyPopup,
                    ) {
                        onCharPressed(symbol)
                    },
                )
            }
            repeat(columns - chunk.size) {
                rowView.addView(View(this), LinearLayout.LayoutParams(0, keyHeight, 1f))
            }
            body.addView(rowView)
        }
    }

    private fun buildT9Grid(
        body: LinearLayout,
        keyHeight: Int,
        keyBg: Int,
        keyShadow: Int,
        funcBg: Int,
        funcShadow: Int,
        keyText: Int,
    ) {
        val t9Rows = listOf(
            listOf("1" to "，。", "2" to "2 ABC", "3" to "3 DEF"),
            listOf("4" to "4 GHI", "5" to "5 JKL", "6" to "6 MNO"),
            listOf("7" to "7 PQRS", "8" to "8 TUV", "9" to "9 WXYZ"),
        )
        t9Rows.forEachIndexed { rowIdx, row ->
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(5f) }
            }
            row.forEach { (digit, label) ->
                rowView.addView(
                    makeKeyView(
                        label = if (digit == "1") "标点\n，。" else label,
                        weight = 1f,
                        heightPx = keyHeight,
                        bg = keyBg,
                        shadow = keyShadow,
                        textColor = keyText,
                        textSizeSp = if (digit == "1") 12f else 13f,
                        showPopup = typingPrefs.keyPopup,
                    ) {
                        if (digit == "1") {
                            commitPunctuationWithComposing("。")
                        } else {
                            onCharPressed(digit)
                        }
                    },
                )
            }
            if (rowIdx == 0) {
                rowView.addView(
                    makeBackspaceKeyView(
                        weight = 0.78f,
                        heightPx = keyHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = keyText,
                    ),
                )
            } else {
                val quickPunct = if (rowIdx == 1) "！" else "？"
                rowView.addView(
                    makeKeyView(
                        label = quickPunct,
                        weight = 0.78f,
                        heightPx = keyHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = keyText,
                        textSizeSp = 16f,
                    ) {
                        commitPunctuationWithComposing(quickPunct)
                    },
                )
            }
            body.addView(rowView)
        }
    }

    private fun buildQwertyGrid(
        body: LinearLayout,
        keyHeight: Int,
        letterExtraPx: Int,
        rowGapPx: Int,
        keyBg: Int,
        keyShadow: Int,
        funcBg: Int,
        funcShadow: Int,
        accentBg: Int,
        accentShadow: Int,
        keyText: Int,
        subTextColor: Int,
    ) {
        val letterKeyHeight = keyHeight + letterExtraPx
        val rows = buildList {
            if (typingPrefs.showNumberRow) {
                add(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"))
            }
            add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"))
            add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"))
            add(listOf("z", "x", "c", "v", "b", "n", "m"))
        }

        rows.forEachIndexed { rowIdx, keys ->
            val isLetterRow = keys.firstOrNull()?.firstOrNull()?.isLetter() == true
            val rowHeight = if (isLetterRow) letterKeyHeight else keyHeight
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = rowGapPx }
            }

            if (rowIdx == rows.lastIndex) {
                val useSegmentationKey = isChineseMode && !isT9Mode
                rowView.addView(
                    makeKeyView(
                        label = if (useSegmentationKey) "分词" else if (isShiftOn) "⇧" else "↑",
                        weight = 1.28f,
                        heightPx = rowHeight,
                        bg = if (!useSegmentationKey && isShiftOn) accentBg else funcBg,
                        shadow = if (!useSegmentationKey && isShiftOn) accentShadow else funcShadow,
                        textColor = if (!useSegmentationKey && isShiftOn) Color.WHITE else keyText,
                        textSizeSp = if (useSegmentationKey) 14.5f else 18f,
                    ) {
                        if (useSegmentationKey) {
                            if (composingBuffer.isNotEmpty() && !composingBuffer.endsWith("'")) {
                                onCharPressed("'")
                            }
                        } else {
                            isShiftOn = !isShiftOn
                            refreshKeyboardColorsAndKeys()
                        }
                    },
                )
            }

            if (keys.size == 9) {
                rowView.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.35f))
            }

            for (key in keys) {
                val isLetter = key.length == 1 && key[0].isLetter()
                val showCaps = isShiftOn && isLetter && (!isChineseMode || isDirectLatinField)
                val display = if (showCaps) key.uppercase() else key
                val swipeSym = if (isLetter && !isDirectLatinField) {
                    KeySwipeSymbols.forKey(key, isChineseMode)
                } else null
                rowView.addView(
                    makeKeyView(
                        label = display,
                        weight = 1f,
                        heightPx = rowHeight,
                        bg = keyBg,
                        shadow = keyShadow,
                        textColor = keyText,
                        textSizeSp = if (isLetter) 22f else 18f,
                        showPopup = typingPrefs.keyPopup,
                        swipeHint = swipeSym,
                        subTextColor = subTextColor,
                        onSwipeUp = swipeSym?.let { sym -> { onCharPressed(sym) } },
                    ) {
                        onCharPressed(display)
                    },
                )
            }

            if (keys.size == 9) {
                rowView.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.35f))
            }

            if (rowIdx == rows.lastIndex) {
                rowView.addView(
                    makeBackspaceKeyView(
                        weight = 1.28f,
                        heightPx = rowHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = keyText,
                    ),
                )
            }

            body.addView(rowView)
        }
    }

    private fun enterActionLabel(): String {
        if (composingBuffer.isNotEmpty()) return "上屏"
        return when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_NEXT -> "下一步"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> "换行"
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeKeyView(
        label: String,
        weight: Float,
        heightPx: Int,
        bg: Int,
        shadow: Int,
        textColor: Int,
        textSizeSp: Float,
        showPopup: Boolean = false,
        swipeHint: String? = null,
        subTextColor: Int = textColor,
        onSwipeUp: (() -> Unit)? = null,
        onClick: () -> Unit,
    ): View {
        val radius = dp(6.5f).toFloat()
        val shadowLayer = GradientDrawable().apply {
            setColor(shadow)
            cornerRadius = radius
        }
        val topLayer = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = radius
        }
        val drawable = LayerDrawable(arrayOf(shadowLayer, topLayer)).apply {
            setLayerInset(1, 0, 0, 0, dp(1.5f))
        }

        val isCompactKey = heightPx < dp(46f)
        val showHint = swipeHint != null && heightPx >= dp(36f)
        val glyphScale = if (isCompactKey) {
            (heightPx.toFloat() / dp(50f).coerceAtLeast(1)).coerceIn(0.76f, 1f)
        } else {
            1f
        }
        val scaledTextSize = textSizeSp * glyphScale

        val view: View = if (!showHint) {
            TextView(this).apply {
                text = label
                setTextColor(textColor)
                textSize = scaledTextSize
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = drawable
            }
        } else {
            FrameLayout(this).apply {
                background = drawable
                val hintView = TextView(this@ZhiJianInputMethodService).apply {
                    text = swipeHint
                    setTextColor(subTextColor)
                    textSize = (if (swipeHint.length >= 2) 8f else 9f) * glyphScale
                    maxLines = 1
                    setSingleLine(true)
                    gravity = Gravity.END
                    setPadding(0, dp(if (isCompactKey) 1f else 2f), dp(2.5f), 0)
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END,
                    )
                }
                val mainLabel = TextView(this@ZhiJianInputMethodService).apply {
                    text = label
                    setTextColor(textColor)
                    textSize = scaledTextSize
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    gravity = Gravity.CENTER
                    setPadding(0, dp(if (isCompactKey) 2f else 5f), 0, 0)
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER,
                    )
                }
                addView(hintView)
                addView(mainLabel)
            }
        }

        view.layoutParams = LinearLayout.LayoutParams(0, heightPx, weight).apply {
            marginStart = dp(1.5f)
            marginEnd = dp(1.5f)
        }

        var downX = 0f
        var downY = 0f
        var swipedUp = false
        val swipeThresholdPx = dp(30f).toFloat()
        val releaseSlopPx = dp(18f).toFloat()

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    swipedUp = false
                    if (showPopup) showKeyPopup(v, label.take(2))
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (onSwipeUp != null) {
                        val dy = downY - event.rawY
                        val dx = abs(event.rawX - downX)
                        val nowSwiping = dy >= swipeThresholdPx && dy > dx * 1.1f
                        if (nowSwiping != swipedUp) {
                            swipedUp = nowSwiping
                            if (showPopup) {
                                showKeyPopup(v, if (swipedUp) (swipeHint ?: label) else label.take(2))
                            }
                        }
                    }
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_UP -> {
                    dismissKeyPopup()
                    if (swipedUp && onSwipeUp != null) {
                        swipedUp = false
                        performHaptic(v)
                        onSwipeUp()
                        return@setOnTouchListener true
                    }
                    val insideSlop = event.x in -releaseSlopPx..(v.width + releaseSlopPx) &&
                        event.y in -releaseSlopPx..(v.height + releaseSlopPx)
                    if (insideSlop) {
                        performHaptic(v)
                        onClick()
                    }
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_CANCEL -> {
                    swipedUp = false
                    dismissKeyPopup()
                    return@setOnTouchListener true
                }
            }
            false
        }
        view.setOnClickListener {
            performHaptic(it)
            onClick()
        }
        return view
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeBackspaceKeyView(
        weight: Float,
        heightPx: Int,
        bg: Int,
        shadow: Int,
        textColor: Int,
    ): View {
        val view = makeKeyView(
            label = "⌫",
            weight = weight,
            heightPx = heightPx,
            bg = bg,
            shadow = shadow,
            textColor = textColor,
            textSizeSp = 17f,
        ) {
            onBackspace()
        }
        view.setOnClickListener(null)
        var downY = 0f
        var swipedUp = false
        val clearSwipeThresholdPx = dp(30f).toFloat()
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    swipedUp = false
                    performHaptic(v)
                    onBackspace()
                    startRepeatDelete()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = downY - event.rawY
                    if (!swipedUp && dy >= clearSwipeThresholdPx) {
                        swipedUp = true
                        stopRepeatDelete()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    stopRepeatDelete()
                    if (swipedUp) {
                        performHaptic(v)
                        clearComposingBuffer()
                    }
                    swipedUp = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    stopRepeatDelete()
                    swipedUp = false
                    true
                }
                else -> false
            }
        }
        return view
    }

    private fun startRepeatDelete() {
        stopRepeatDelete()
        isRepeatDeleting = true
        mainHandler.postDelayed(repeatDeleteRunnable, REPEAT_DELETE_INITIAL_DELAY_MS)
    }

    private fun stopRepeatDelete() {
        isRepeatDeleting = false
        mainHandler.removeCallbacks(repeatDeleteRunnable)
    }

    private fun showKeyPopup(anchor: View, label: String) {
        if (!typingPrefs.keyPopup || !anchor.isAttachedToWindow) return
        val dark = isDarkMode()
        val popupBg = GradientDrawable().apply {
            setColor(if (dark) Color.parseColor("#334155") else Color.WHITE)
            setStroke(dp(1f), if (dark) Color.parseColor("#475569") else Color.parseColor("#CBD5E1"))
            cornerRadius = dp(10f).toFloat()
        }
        val tv = keyPopupLabel ?: TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        }.also { keyPopupLabel = it }

        tv.text = label
        tv.setTextColor(if (dark) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A"))
        tv.background = popupBg

        val pw = keyPopupWindow ?: PopupWindow(
            tv,
            dp(50f),
            dp(54f),
            false,
        ).apply {
            isTouchable = false
            elevation = dp(6f).toFloat()
        }.also { keyPopupWindow = it }

        runCatching {
            val loc = IntArray(2)
            anchor.getLocationInWindow(loc)
            val x = loc[0] + (anchor.width - dp(50f)) / 2
            val y = (loc[1] - dp(58f)).coerceAtLeast(0)
            if (pw.isShowing) {
                pw.update(x, y, dp(50f), dp(54f))
            } else {
                pw.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
            }
        }
    }

    private fun dismissKeyPopup() {
        runCatching {
            if (keyPopupWindow?.isShowing == true) {
                keyPopupWindow?.dismiss()
            }
        }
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

    private fun buildClipboardPanel(
        body: LinearLayout,
        panelHeight: Int,
        keyBg: Int,
        funcBg: Int,
        keyText: Int,
        subTextColor: Int,
        accentText: Int,
        dark: Boolean,
    ) {
        val entries = clipboardStore.getSnapshot()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                panelHeight.coerceAtLeast(dp(150f)),
            )
            setPadding(dp(4f), dp(4f), dp(4f), 0)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42f),
            ).apply { bottomMargin = dp(6f) }
        }
        val backBtn = TextView(this).apply {
            text = "← 返回键盘"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(keyText)
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            background = GradientDrawable().apply {
                setColor(funcBg)
                cornerRadius = dp(10f).toFloat()
            }
            setOnClickListener {
                performHaptic(this)
                isClipboardMode = false
                refreshKeyboardColorsAndKeys()
            }
        }
        header.addView(backBtn)

        val title = TextView(this).apply {
            text = "剪贴板 · ${entries.size} 条"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(keyText)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)

        val hasUnpinned = entries.any { !it.isPinned }
        val clearBg = if (dark) Color.parseColor("#7F1D1D") else Color.parseColor("#FEE2E2")
        val clearFg = if (dark) Color.parseColor("#FECACA") else Color.parseColor("#991B1B")
        val clearBtn = TextView(this).apply {
            text = "清空"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (hasUnpinned) clearFg else subTextColor)
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            background = GradientDrawable().apply {
                setColor(if (hasUnpinned) clearBg else funcBg)
                cornerRadius = dp(10f).toFloat()
            }
            isEnabled = hasUnpinned
            setOnClickListener {
                performHaptic(this)
                clipboardStore.clearUnpinned()
                refreshKeyboardColorsAndKeys()
            }
        }
        header.addView(clearBtn)
        container.addView(header)

        if (entries.isEmpty()) {
            val empty = TextView(this).apply {
                text = "剪贴板为空\n复制或剪切文字后会自动保存在这里"
                textSize = 13.5f
                setTextColor(subTextColor)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
            }
            container.addView(empty)
        } else {
            val scroll = ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
            }
            val list = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            for (entry in entries) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(48f)
                    setPadding(dp(12f), dp(6f), dp(4f), dp(6f))
                    background = GradientDrawable().apply {
                        setColor(keyBg)
                        cornerRadius = dp(10f).toFloat()
                        if (entry.isPinned) setStroke(dp(1f), accentText)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = dp(6f) }
                    setOnClickListener {
                        performHaptic(this)
                        commitTextDirect(entry.text)
                        clipboardStore.capture(entry.text)
                        updateCandidates()
                    }
                }
                val textView = TextView(this).apply {
                    text = if (entry.isPinned) "📌 ${entry.text}" else entry.text
                    textSize = 14.5f
                    setTextColor(keyText)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                card.addView(textView)

                val pinBtn = TextView(this).apply {
                    text = if (entry.isPinned) "取消" else "置顶"
                    textSize = 11.5f
                    setTextColor(if (entry.isPinned) accentText else subTextColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                    setOnClickListener {
                        performHaptic(this)
                        clipboardStore.togglePin(entry.id)
                        refreshKeyboardColorsAndKeys()
                    }
                }
                card.addView(pinBtn)

                val delBtn = TextView(this).apply {
                    text = "删"
                    textSize = 12f
                    setTextColor(subTextColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    setOnClickListener {
                        performHaptic(this)
                        clipboardStore.delete(entry.id)
                        refreshKeyboardColorsAndKeys()
                    }
                }
                card.addView(delBtn)

                list.addView(card)
            }
            scroll.addView(list)
            container.addView(scroll)
        }
        body.addView(container)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildEditCursorPanel(
        body: LinearLayout,
        keyHeight: Int,
        keyBg: Int,
        keyShadow: Int,
        funcBg: Int,
        funcShadow: Int,
        accentBg: Int,
        accentShadow: Int,
        activeBg: Int,
        keyText: Int,
        accentText: Int,
    ) {
        val actionHeight = (keyHeight * 0.88f).toInt().coerceAtLeast(dp(36f))
        val dpadHeight = (keyHeight * 1.02f).toInt().coerceAtLeast(dp(40f))

        // Row 1: Select / Select All / Copy / Cut / Paste
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4f) }
        }
        topRow.addView(
            makeKeyView(
                label = if (isSelectMode) "选择中" else "选择",
                weight = 1.15f,
                heightPx = actionHeight,
                bg = if (isSelectMode) accentBg else funcBg,
                shadow = if (isSelectMode) accentShadow else funcShadow,
                textColor = if (isSelectMode) Color.WHITE else keyText,
                textSizeSp = 13.5f,
            ) {
                isSelectMode = !isSelectMode
                refreshKeyboardColorsAndKeys()
            },
        )
        topRow.addView(
            makeKeyView(
                label = "全选",
                weight = 1f,
                heightPx = actionHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 13.5f,
            ) {
                currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
            },
        )
        if (!isPasswordField) {
            topRow.addView(
                makeKeyView(
                    label = "复制",
                    weight = 1f,
                    heightPx = actionHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                    textSizeSp = 13.5f,
                ) {
                    performCopyAction()
                },
            )
            topRow.addView(
                makeKeyView(
                    label = "剪切",
                    weight = 1f,
                    heightPx = actionHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                    textSizeSp = 13.5f,
                ) {
                    performCutAction()
                },
            )
        }
        topRow.addView(
            makeKeyView(
                label = "粘贴",
                weight = 1f,
                heightPx = actionHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = accentText,
                textSizeSp = 13.5f,
            ) {
                performPasteLatest()
            },
        )
        body.addView(topRow)

        fun makeArrowRepeatKey(label: String, keyCode: Int, weight: Float): View {
            val view = makeKeyView(
                label = label,
                weight = weight,
                heightPx = dpadHeight,
                bg = if (isSelectMode) activeBg else keyBg,
                shadow = if (isSelectMode) accentBg else keyShadow,
                textColor = if (isSelectMode) accentText else keyText,
                textSizeSp = 24f,
            ) {
                sendCursorKeyEvent(keyCode)
            }
            view.setOnClickListener(null)
            view.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        performHaptic(v)
                        sendCursorKeyEvent(keyCode)
                        startRepeatArrow(keyCode)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        stopRepeatArrow()
                        true
                    }
                    else -> false
                }
            }
            return view
        }

        // Middle: D-pad + Backspace/Enter
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5f) }
        }
        val dpadCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3.1f)
        }
        val upRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        upRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        upRow.addView(makeArrowRepeatKey("↑", KeyEvent.KEYCODE_DPAD_UP, 1.2f))
        upRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        dpadCol.addView(upRow)

        val lrdRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5f) }
        }
        lrdRow.addView(makeArrowRepeatKey("←", KeyEvent.KEYCODE_DPAD_LEFT, 1f))
        lrdRow.addView(makeArrowRepeatKey("↓", KeyEvent.KEYCODE_DPAD_DOWN, 1.2f))
        lrdRow.addView(makeArrowRepeatKey("→", KeyEvent.KEYCODE_DPAD_RIGHT, 1f))
        dpadCol.addView(lrdRow)
        middle.addView(dpadCol)

        val sideCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.05f).apply {
                marginStart = dp(4f)
            }
        }
        sideCol.addView(
            makeBackspaceKeyView(
                weight = 0f,
                heightPx = dpadHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
            ).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpadHeight)
            },
        )
        sideCol.addView(
            makeKeyView(
                label = enterActionLabel(),
                weight = 0f,
                heightPx = dpadHeight,
                bg = accentBg,
                shadow = accentShadow,
                textColor = Color.WHITE,
                textSizeSp = 15f,
            ) {
                onEnterPressed()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpadHeight).apply {
                    topMargin = dp(5f)
                }
            },
        )
        middle.addView(sideCol)
        body.addView(middle)

        // Bottom row: Home / Back to keyboard / End
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5f) }
        }
        bottomRow.addView(
            makeKeyView(
                label = "行首",
                weight = 1f,
                heightPx = actionHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 14f,
            ) {
                sendCursorKeyEvent(KeyEvent.KEYCODE_MOVE_HOME)
            },
        )
        bottomRow.addView(
            makeKeyView(
                label = "← 返回键盘",
                weight = 2f,
                heightPx = actionHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 15f,
            ) {
                isEditCursorMode = false
                isSelectMode = false
                refreshKeyboardColorsAndKeys()
            },
        )
        bottomRow.addView(
            makeKeyView(
                label = "行尾",
                weight = 1f,
                heightPx = actionHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 14f,
            ) {
                sendCursorKeyEvent(KeyEvent.KEYCODE_MOVE_END)
            },
        )
        body.addView(bottomRow)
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

    private fun buildEmojiKaomojiPanel(
        body: LinearLayout,
        panelHeight: Int,
        keyBg: Int,
        funcBg: Int,
        activeBg: Int,
        keyText: Int,
        subTextColor: Int,
        accentText: Int,
    ) {
        val snap = emojiKaomojiStore.getSnapshot()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                panelHeight.coerceAtLeast(dp(180f)),
            )
            setPadding(dp(4f), dp(2f), dp(4f), 0)
        }

        // Top row: Back | [Emoji | 颜文字] | Refresh | Backspace
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(38f),
            ).apply { bottomMargin = dp(4f) }
        }
        fun chipBtn(
            text: String,
            bg: Int,
            fg: Int,
            weight: Float = 0f,
            onClick: () -> Unit,
        ): TextView = TextView(this).apply {
            this.text = text
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fg)
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(9f).toFloat()
            }
            layoutParams = if (weight > 0f) {
                LinearLayout.LayoutParams(0, dp(34f), weight).apply { marginEnd = dp(4f) }
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34f)).apply { marginEnd = dp(4f) }
            }
            setOnClickListener {
                performHaptic(this)
                onClick()
            }
        }
        header.addView(chipBtn("← 返回", funcBg, keyText) {
            isEmojiMode = false
            refreshKeyboardColorsAndKeys()
        })
        header.addView(
            chipBtn(
                text = "Emoji",
                bg = if (!emojiTabIsKaomoji) activeBg else funcBg,
                fg = if (!emojiTabIsKaomoji) accentText else keyText,
                weight = 1f,
            ) {
                emojiTabIsKaomoji = false
                refreshKeyboardColorsAndKeys()
            },
        )
        header.addView(
            chipBtn(
                text = "颜文字",
                bg = if (emojiTabIsKaomoji) activeBg else funcBg,
                fg = if (emojiTabIsKaomoji) accentText else keyText,
                weight = 1f,
            ) {
                emojiTabIsKaomoji = true
                refreshKeyboardColorsAndKeys()
            },
        )
        header.addView(
            chipBtn(
                text = if (isEmojiUpdating) "更新中" else "更新",
                bg = funcBg,
                fg = if (isEmojiUpdating) accentText else keyText,
            ) {
                syncEmojiKaomojiInIme(silent = false)
            },
        )
        header.addView(
            chipBtn("⌫", funcBg, keyText) {
                onBackspace()
            }.apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
            },
        )
        container.addView(header)

        // Category strip
        val catScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(30f),
            ).apply { bottomMargin = dp(4f) }
        }
        val catRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (!emojiTabIsKaomoji) {
            val safeIdx = emojiCatIndex.coerceIn(0, (snap.emojiCategories.size - 1).coerceAtLeast(0))
            emojiCatIndex = safeIdx
            snap.emojiCategories.forEachIndexed { idx, cat ->
                val selected = idx == safeIdx
                val tv = TextView(this).apply {
                    text = cat.label
                    textSize = 11.5f
                    typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (selected) accentText else subTextColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
                    background = GradientDrawable().apply {
                        setColor(if (selected) activeBg else funcBg)
                        cornerRadius = dp(8f).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        dp(28f),
                    ).apply { marginEnd = dp(4f) }
                    setOnClickListener {
                        performHaptic(this)
                        emojiCatIndex = idx
                        refreshKeyboardColorsAndKeys()
                    }
                }
                catRow.addView(tv)
            }
        } else {
            val safeIdx = kaomojiCatIndex.coerceIn(0, (snap.kaomojiCategories.size - 1).coerceAtLeast(0))
            kaomojiCatIndex = safeIdx
            snap.kaomojiCategories.forEachIndexed { idx, cat ->
                val selected = idx == safeIdx
                val tv = TextView(this).apply {
                    text = cat.label
                    textSize = 11.5f
                    typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (selected) accentText else subTextColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(3f), dp(10f), dp(3f))
                    background = GradientDrawable().apply {
                        setColor(if (selected) activeBg else funcBg)
                        cornerRadius = dp(8f).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        dp(28f),
                    ).apply { marginEnd = dp(4f) }
                    setOnClickListener {
                        performHaptic(this)
                        kaomojiCatIndex = idx
                        refreshKeyboardColorsAndKeys()
                    }
                }
                catRow.addView(tv)
            }
        }
        catScroll.addView(catRow)
        container.addView(catScroll)

        // Scrollable grid
        val gridScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        if (!emojiTabIsKaomoji) {
            val items = snap.emojiCategories.getOrNull(emojiCatIndex)?.items.orEmpty()
            val cols = 7
            items.chunked(cols).forEach { chunk ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(44f),
                    )
                }
                chunk.forEach { glyph ->
                    val tv = TextView(this).apply {
                        text = glyph
                        textSize = 23f
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        setOnClickListener {
                            performHaptic(this)
                            emojiKaomojiStore.recordEmojiUsed(glyph)
                            commitTextDirect(glyph)
                        }
                    }
                    row.addView(tv)
                }
                repeat(cols - chunk.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
                grid.addView(row)
            }
        } else {
            val items = snap.kaomojiCategories.getOrNull(kaomojiCatIndex)?.items.orEmpty()
            val cols = 3
            items.chunked(cols).forEach { chunk ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(44f),
                    ).apply { bottomMargin = dp(4f) }
                }
                chunk.forEach { text ->
                    val tv = TextView(this).apply {
                        this.text = text
                        textSize = 13f
                        setTextColor(keyText)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
                        background = GradientDrawable().apply {
                            setColor(keyBg)
                            cornerRadius = dp(9f).toFloat()
                        }
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                            marginEnd = dp(4f)
                        }
                        setOnClickListener {
                            performHaptic(this)
                            emojiKaomojiStore.recordKaomojiUsed(text)
                            commitTextDirect(text)
                        }
                    }
                    row.addView(tv)
                }
                repeat(cols - chunk.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
                grid.addView(row)
            }
        }
        gridScroll.addView(grid)
        container.addView(gridScroll)

        // Slim version footer
        val footer = TextView(this).apply {
            text = "Emoji ${snap.meta.emojiVersion} (${snap.meta.emojiCount}) · 颜文字 (${snap.meta.kaomojiCount})"
            textSize = 10f
            setTextColor(subTextColor)
            setPadding(dp(4f), dp(2f), dp(4f), 0)
        }
        container.addView(footer)

        body.addView(container)
    }

    companion object {
        private const val TAG = "ZhiJianIME"
        private const val REPEAT_DELETE_INITIAL_DELAY_MS = 380L
        private const val REPEAT_DELETE_INTERVAL_MS = 55L
        private const val REPEAT_ARROW_INITIAL_DELAY_MS = 340L
        private const val REPEAT_ARROW_INTERVAL_MS = 80L
    }
}

package com.example.ime

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.data.AppDatabase
import com.example.data.AiRepository
import com.example.data.DictionaryRepository
import com.example.data.DomesticAiRepository
import com.example.data.PrefsManager
import com.example.engine.CandidateItem
import com.example.engine.SmartTypingEngine
import com.example.engine.TypingPreferences
import com.example.ui.theme.ThemeMode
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
    private lateinit var prefsManager: PrefsManager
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
    private var isChineseMode = true
    private var isShiftOn = false
    private var isSymbolMode = false
    private var lastCommittedText = ""

    private var rootLayout: LinearLayout? = null
    private var composingLabel: TextView? = null
    private var candidatesRow: LinearLayout? = null
    private var aiChipView: TextView? = null
    private var keyboardBody: LinearLayout? = null

    override fun onCreate() {
        super.onCreate()
        prefsManager = PrefsManager(this)
        val db = AppDatabase.getInstance(this)
        dictionaryRepository = DictionaryRepository(db.customPhraseDao(), db.correctionLogDao())
        reloadSettingsAndDict()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        reloadSettingsAndDict()
        composingBuffer.clear()
        refreshKeyboardColorsAndKeys()
        updateCandidates()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        composingBuffer.clear()
        aiJob?.cancel()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        aiJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun reloadSettingsAndDict() {
        typingPrefs = prefsManager.readTypingPrefs()
        serviceScope.launch {
            try {
                customShortcuts = dictionaryRepository.getShortcutsSnapshot()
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(4f), dp(6f), dp(4f), dp(10f))
        }
        rootLayout = root

        // Top composing preview strip
        val composingBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(2f), dp(10f), dp(2f))
        }
        composingLabel = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            visibility = View.GONE
        }
        composingBar.addView(composingLabel)
        root.addView(composingBar)

        // Candidate + AI bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44f),
            )
            setPadding(dp(4f), dp(2f), dp(4f), dp(4f))
        }

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        candidatesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        scroll.addView(candidatesRow)
        topBar.addView(scroll)

        aiChipView = TextView(this).apply {
            text = "✨ AI纠错"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            minHeight = dp(36f)
            setOnClickListener {
                performHaptic(this)
                triggerAiCorrectionOnCursor()
            }
        }
        val aiLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(36f),
        ).apply { marginStart = dp(6f) }
        topBar.addView(aiChipView, aiLp)

        root.addView(topBar)

        // Keyboard rows container
        keyboardBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        root.addView(keyboardBody)

        refreshKeyboardColorsAndKeys()
        updateCandidates()
        return root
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
        val aiText = if (dark) Color.parseColor("#FED7AA") else Color.parseColor("#9A3412")
        val aiBg = if (dark) Color.parseColor("#4A2008") else Color.parseColor("#FFEDD5")

        rootLayout?.setBackgroundColor(trayBg)
        composingLabel?.setTextColor(if (dark) Color.parseColor("#93C5FD") else Color.parseColor("#2563EB"))
        aiChipView?.apply {
            setTextColor(aiText)
            background = GradientDrawable().apply {
                setColor(aiBg)
                cornerRadius = dp(18f).toFloat()
            }
        }

        val body = keyboardBody ?: return
        body.removeAllViews()

        val keyHeight = dp(48f * typingPrefs.keyHeightScale)

        val rows = if (isSymbolMode) {
            listOf(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                listOf("，", "。", "！", "？", "：", "；", "、", "“", "”", "@"),
                listOf("（", "）", "-", "_", "/", "+", "=", "*", "#", "…"),
            )
        } else {
            buildList {
                if (typingPrefs.showNumberRow) {
                    add(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"))
                }
                add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"))
                add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"))
                add(listOf("z", "x", "c", "v", "b", "n", "m"))
            }
        }

        rows.forEachIndexed { rowIdx, keys ->
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(5f) }
            }

            if (!isSymbolMode && rowIdx == rows.lastIndex) {
                // Shift key
                rowView.addView(
                    makeKeyView(
                        label = if (isShiftOn) "⇧" else "↑",
                        weight = 1.45f,
                        heightPx = keyHeight,
                        bg = if (isShiftOn) accentBg else funcBg,
                        shadow = if (isShiftOn) accentShadow else funcShadow,
                        textColor = if (isShiftOn) Color.WHITE else keyText,
                        textSizeSp = 17f,
                    ) {
                        isShiftOn = !isShiftOn
                        refreshKeyboardColorsAndKeys()
                    },
                )
            }

            if (!isSymbolMode && keys.size == 9) {
                rowView.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.35f))
            }

            for (key in keys) {
                val display = if (!isSymbolMode && isShiftOn && key.length == 1 && key[0].isLetter()) {
                    key.uppercase()
                } else key
                rowView.addView(
                    makeKeyView(
                        label = display,
                        weight = 1f,
                        heightPx = keyHeight,
                        bg = keyBg,
                        shadow = keyShadow,
                        textColor = keyText,
                        textSizeSp = if (isSymbolMode) 16f else 18f,
                    ) {
                        onCharPressed(display)
                    },
                )
            }

            if (!isSymbolMode && keys.size == 9) {
                rowView.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.35f))
            }

            if (!isSymbolMode && rowIdx == rows.lastIndex) {
                // Backspace key
                rowView.addView(
                    makeKeyView(
                        label = "⌫",
                        weight = 1.45f,
                        heightPx = keyHeight,
                        bg = funcBg,
                        shadow = funcShadow,
                        textColor = keyText,
                        textSizeSp = 17f,
                    ) {
                        onBackspace()
                    },
                )
            }

            body.addView(rowView)
        }

        // Bottom control row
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
                label = if (isSymbolMode) "返回" else "123",
                weight = 1.35f,
                heightPx = keyHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = keyText,
                textSizeSp = 14f,
            ) {
                isSymbolMode = !isSymbolMode
                refreshKeyboardColorsAndKeys()
            },
        )

        bottomRow.addView(
            makeKeyView(
                label = if (isChineseMode) "中" else "EN",
                weight = 1.1f,
                heightPx = keyHeight,
                bg = funcBg,
                shadow = funcShadow,
                textColor = if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB"),
                textSizeSp = 14f,
            ) {
                flushComposingRaw()
                isChineseMode = !isChineseMode
                refreshKeyboardColorsAndKeys()
                updateCandidates()
            },
        )

        bottomRow.addView(
            makeKeyView(
                label = if (isChineseMode) "智键拼音 · 防误触" else "English · Smart",
                weight = 4.2f,
                heightPx = keyHeight,
                bg = keyBg,
                shadow = keyShadow,
                textColor = if (dark) Color.parseColor("#94A3B8") else Color.parseColor("#64748B"),
                textSizeSp = 12f,
            ) {
                onSpacePressed()
            },
        )

        if (isSymbolMode) {
            bottomRow.addView(
                makeKeyView(
                    label = "⌫",
                    weight = 1.15f,
                    heightPx = keyHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                    textSizeSp = 17f,
                ) {
                    onBackspace()
                },
            )
        } else {
            bottomRow.addView(
                makeKeyView(
                    label = if (isChineseMode) "，" else ",",
                    weight = 0.9f,
                    heightPx = keyHeight,
                    bg = funcBg,
                    shadow = funcShadow,
                    textColor = keyText,
                    textSizeSp = 16f,
                ) {
                    commitTextDirect(if (isChineseMode) "，" else ",")
                },
            )
        }

        bottomRow.addView(
            makeKeyView(
                label = "完成",
                weight = 1.65f,
                heightPx = keyHeight,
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

    private fun makeKeyView(
        label: String,
        weight: Float,
        heightPx: Int,
        bg: Int,
        shadow: Int,
        textColor: Int,
        textSizeSp: Float,
        onClick: () -> Unit,
    ): TextView {
        val radius = dp(8f).toFloat()
        val shadowLayer = GradientDrawable().apply {
            setColor(shadow)
            cornerRadius = radius
        }
        val topLayer = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = radius
        }
        val drawable = LayerDrawable(arrayOf(shadowLayer, topLayer)).apply {
            setLayerInset(1, 0, 0, 0, dp(2f))
        }

        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            textSize = textSizeSp
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = drawable
            layoutParams = LinearLayout.LayoutParams(0, heightPx, weight).apply {
                marginStart = dp(2.5f)
                marginEnd = dp(2.5f)
            }
            setOnClickListener {
                performHaptic(this)
                onClick()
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

    private fun onCharPressed(ch: String) {
        if (isSymbolMode || (ch.length == 1 && !ch[0].isLetter())) {
            flushComposingRaw()
            commitTextDirect(ch)
            return
        }
        if (isChineseMode) {
            composingBuffer.append(ch.lowercase())
            if (isShiftOn) {
                isShiftOn = false
                refreshKeyboardColorsAndKeys()
            }
            updateCandidates()
        } else {
            composingBuffer.append(ch)
            if (isShiftOn) {
                isShiftOn = false
                refreshKeyboardColorsAndKeys()
            }
            updateCandidates()
        }
    }

    private fun onBackspace() {
        if (composingBuffer.isNotEmpty()) {
            composingBuffer.deleteCharAt(composingBuffer.length - 1)
            updateCandidates()
        } else {
            val ic = currentInputConnection ?: return
            ic.deleteSurroundingText(1, 0)
            if (lastCommittedText.isNotEmpty()) {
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
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    private fun flushComposingRaw() {
        if (composingBuffer.isEmpty()) return
        val raw = composingBuffer.toString()
        composingBuffer.clear()
        commitTextDirect(raw)
    }

    private fun commitTextDirect(text: String) {
        currentInputConnection?.commitText(text, 1)
        lastCommittedText = (lastCommittedText + text).takeLast(24)
        updateCandidates()
    }

    private fun commitCandidate(item: CandidateItem) {
        val raw = composingBuffer.toString()
        composingBuffer.clear()
        val output = if (!isChineseMode && typingPrefs.smartSpace && !item.text.endsWith(" ")) {
            "${item.text} "
        } else {
            item.text
        }
        currentInputConnection?.commitText(output, 1)
        lastCommittedText = (lastCommittedText + item.text).takeLast(24)

        if (item.isAutoFixed && raw.isNotBlank() && item.text != raw) {
            serviceScope.launch(Dispatchers.IO) {
                try {
                    dictionaryRepository.logCorrection(
                        originalInput = raw,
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
        return if (raw.isNotEmpty()) {
            if (isChineseMode) {
                SmartTypingEngine.getChineseCandidates(
                    rawBuffer = raw,
                    customShortcuts = customShortcuts,
                    prefs = typingPrefs,
                    isT9 = false,
                    maxResults = 10,
                )
            } else {
                SmartTypingEngine.getEnglishCandidates(
                    currentWord = raw,
                    customShortcuts = customShortcuts,
                    prefs = typingPrefs,
                    maxResults = 8,
                )
            }
        } else {
            SmartTypingEngine.getLocalPredictions(lastCommittedText, isChineseMode)
        }
    }

    private fun updateCandidates() {
        val raw = composingBuffer.toString()
        composingLabel?.apply {
            if (raw.isNotEmpty()) {
                text = raw
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }

        val row = candidatesRow ?: return
        row.removeAllViews()

        val dark = isDarkMode()
        val chipBg = if (dark) Color.parseColor("#1E293B") else Color.WHITE
        val chipFixedBg = if (dark) Color.parseColor("#4A2008") else Color.parseColor("#FFEDD5")
        val chipFixedText = if (dark) Color.parseColor("#FED7AA") else Color.parseColor("#9A3412")
        val chipText = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
        val accentText = if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB")

        val items = computeCurrentCandidates()
        items.forEachIndexed { idx, item ->
            val label = if (item.isAutoFixed && !item.fixHint.isNullOrBlank()) {
                "${item.text}·改"
            } else item.text

            val tv = TextView(this).apply {
                text = label
                textSize = 14f
                typeface = if (idx == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(
                    when {
                        item.isAutoFixed -> chipFixedText
                        idx == 0 && raw.isNotEmpty() -> accentText
                        else -> chipText
                    },
                )
                gravity = Gravity.CENTER
                setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
                background = GradientDrawable().apply {
                    setColor(if (item.isAutoFixed) chipFixedBg else chipBg)
                    cornerRadius = dp(16f).toFloat()
                }
                setOnClickListener {
                    performHaptic(this)
                    commitCandidate(item)
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(34f),
            ).apply { marginEnd = dp(6f) }
            row.addView(tv, lp)
        }
    }

    private fun triggerAiCorrectionOnCursor() {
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
                    if (before.isNotEmpty()) {
                        ic.deleteSurroundingText(before.length, 0)
                    }
                    composingBuffer.clear()
                    ic.commitText(result.correctedText, 1)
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
                    "AI 纠错失败：${e.localizedMessage ?: "请先打开主应用初始化"}",
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                aiChipView?.text = "✨ AI纠错"
                updateCandidates()
            }
        }
    }

    companion object {
        private const val TAG = "ZhiJianIME"
    }
}

package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AiCorrectionResult
import com.example.data.AiPredictionResult
import com.example.data.AiTaskState
import com.example.engine.CandidateItem
import com.example.engine.PinyinLexicon
import com.example.engine.TypingPreferences
import com.example.ui.LastFixBanner
import com.example.ui.TypingLabState
import com.example.ui.components.TactileComposeKeyboard
import com.example.data.ClipboardEntry
import com.example.data.EmojiKaomojiSnapshot
import com.example.ui.CursorDirection
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalKeyboardColors

@Composable
fun TypingLabScreen(
    state: TypingLabState,
    prefs: TypingPreferences,
    aiProviderName: String,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onEnter: () -> Unit,
    onToggleShift: () -> Unit,
    onToggleLanguage: () -> Unit,
    onToggleT9: () -> Unit,
    onToggleSymbols: () -> Unit,
    onCandidateClick: (CandidateItem) -> Unit,
    onPinCandidate: (CandidateItem) -> Unit = {},
    onBoostCandidate: (CandidateItem) -> Unit = {},
    onSuppressCandidate: (CandidateItem) -> Unit = {},
    onQuickDemoClick: (PinyinLexicon.QuickDemo) -> Unit,
    onSampleSentenceClick: (String) -> Unit,
    onAppendPhrase: (String) -> Unit,
    onAiCorrectClick: () -> Unit,
    onAiPredictClick: () -> Unit,
    onApplyAiCorrection: (AiCorrectionResult) -> Unit,
    onDismissAiCorrection: () -> Unit,
    onDismissAiPrediction: () -> Unit,
    onClearDraft: () -> Unit,
    clipboardEntries: List<ClipboardEntry> = emptyList(),
    onOpenClipboard: () -> Unit = {},
    onOpenEditCursor: () -> Unit = {},
    onBackToKeyboard: () -> Unit = {},
    onQuickPaste: () -> String? = { null },
    onPasteClipboardText: (String) -> Unit = {},
    onToggleClipboardPin: (String) -> Unit = {},
    onDeleteClipboardEntry: (String) -> Unit = {},
    onClearUnpinnedClipboard: () -> Unit = {},
    onMoveCursor: (CursorDirection) -> Unit = {},
    onToggleSelectMode: () -> Unit = {},
    onSelectAll: () -> Unit = {},
    onCopy: () -> String? = { null },
    onCut: () -> String? = { null },
    emojiKaomojiSnapshot: EmojiKaomojiSnapshot = EmojiKaomojiSnapshot(),
    isEmojiUpdating: Boolean = false,
    onOpenEmoji: () -> Unit = {},
    onInsertEmoji: (String) -> Unit = {},
    onInsertKaomoji: (String) -> Unit = {},
    onCheckEmojiUpdate: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val kb = LocalKeyboardColors.current
    var tuningCandidate by remember { mutableStateOf<CandidateItem?>(null) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompactHeight = maxHeight < 500.dp
        val maxKeyboardHeight = if (isCompactHeight) {
            (maxHeight - 86.dp).coerceAtLeast(180.dp)
        } else {
            (maxHeight * 0.58f).coerceAtLeast(280.dp)
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Upper interactive workspace
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = if (isCompactHeight) 4.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 4.dp else 10.dp),
            ) {
                if (!isCompactHeight) {
                    // Header row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary),
                                )
                                Text(
                                    text = "本地离线拼音 + $aiProviderName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val text = state.committedText + state.composingBuffer
                            if (text.isNotEmpty()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("智键输入内容", text))
                                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = state.committedText.isNotEmpty() || state.composingBuffer.isNotEmpty(),
                        modifier = Modifier.testTag("copy_draft_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_draft),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onClearDraft,
                        enabled = state.committedText.isNotEmpty() || state.composingBuffer.isNotEmpty(),
                        modifier = Modifier.testTag("clear_draft_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.cd_clear_draft),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            }

            // Live Drafting Canvas Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = if (state.composingBuffer.isNotEmpty()) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = MaterialTheme.shapes.large,
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(if (isCompactHeight) 8.dp else 16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isCompactHeight) 44.dp else 108.dp),
                    ) {
                        if (state.committedText.isEmpty() && state.composingBuffer.isEmpty()) {
                            Text(
                                text = if (isCompactHeight) "用下方键盘打字试试…" else "用下方键盘极速打字试试！\n现在已内置完整 400+ 标准拼音音节与防误触纠错（比如 mao → 猫/毛，jintain → 今天）。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 22.sp,
                            )
                        } else {
                            val cursorPos = (state.committedText.length - state.cursorBackFromEnd)
                                .coerceIn(0, state.committedText.length)
                            val selRange = state.activeSelectionRange()
                            val annotated = buildAnnotatedString {
                                if (selRange != null && state.composingBuffer.isEmpty()) {
                                    val (selStart, selEnd) = selRange
                                    append(state.committedText.substring(0, selStart))
                                    if (cursorPos == selStart) {
                                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                                            append("▏")
                                        }
                                    }
                                    withStyle(
                                        SpanStyle(
                                            background = MaterialTheme.colorScheme.primaryContainer,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                    ) {
                                        append(state.committedText.substring(selStart, selEnd))
                                    }
                                    if (cursorPos == selEnd) {
                                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                                            append("▏")
                                        }
                                    }
                                    append(state.committedText.substring(selEnd))
                                } else {
                                    val beforeCursor = state.committedText.substring(0, cursorPos)
                                    val afterCursor = state.committedText.substring(cursorPos)
                                    append(beforeCursor)
                                    if (state.composingBuffer.isNotEmpty()) {
                                        withStyle(
                                            SpanStyle(
                                                color = MaterialTheme.colorScheme.primary,
                                                textDecoration = TextDecoration.Underline,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = JetBrainsMono,
                                            ),
                                        ) {
                                            append(state.composingBuffer)
                                        }
                                    }
                                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                                        append("▏")
                                    }
                                    append(afterCursor)
                                }
                            }
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 30.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Inline stats + explicit manual AI buttons (far from keyboard keys!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val count = state.committedText.count { !it.isWhitespace() }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$count 字 · ${if (state.isChinese) "拼音" else "EN"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            AnimatedVisibility(
                                visible = state.lastFixBanner != null,
                                enter = fadeIn() + slideInVertically(),
                                exit = fadeOut() + slideOutVertically(),
                            ) {
                                state.lastFixBanner?.let { banner ->
                                    FixBadgePill(banner = banner, fixBg = kb.fixBadgeBg, fixText = kb.fixBadgeText)
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = onAiPredictClick,
                                enabled = state.aiPredictionState !is AiTaskState.Loading,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ai_predict_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lightbulb,
                                        contentDescription = stringResource(R.string.action_ai_predict),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = if (state.aiPredictionState is AiTaskState.Loading) "联想中" else "智能联想",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }

                            Surface(
                                onClick = onAiCorrectClick,
                                enabled = state.aiCorrectionState !is AiTaskState.Loading,
                                shape = RoundedCornerShape(12.dp),
                                color = kb.fixBadgeBg,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ai_correct_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = stringResource(R.string.cd_ai_sparkle),
                                        tint = kb.fixBadgeText,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = if (state.aiCorrectionState is AiTaskState.Loading) "纠错中" else "AI 纠错",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = kb.fixBadgeText,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Quick interactive test strip ("手滑挑战" + "AI整句纠错")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = {
                        onSampleSentenceClick("我今天在路上大字太快拉，十个字错乐九个，真的好烦啊帮我看看有没有错别字")
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = kb.fixBadgeBg,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("sample_ai_sentence_chip"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = kb.fixBadgeText,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "试一句AI纠错",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = kb.fixBadgeText,
                        )
                    }
                }

                PinyinLexicon.quickDemos.forEach { demo ->
                    Surface(
                        onClick = { onQuickDemoClick(demo) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(12.dp),
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = demo.rawInput,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = demo.hint,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Helpful idle showcase cards when AI panels aren't open yet (avoids empty void)
            if (state.aiCorrectionState is AiTaskState.Idle && state.aiPredictionState is AiTaskState.Idle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        onClick = {
                            onQuickDemoClick(
                                PinyinLexicon.QuickDemo("连拼词库", "xiaomao", true, "→ 小猫"),
                            )
                        },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier
                            .weight(1f)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "完整拼音连拼",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            Text(
                                text = "试试 xiaomao → 小猫",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            onSampleSentenceClick("明天上午开会，我晚一点把方案发给你哈")
                        },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier
                            .weight(1f)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lightbulb,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "AI 语气润色",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            Text(
                                text = "载入句子后点「联想」",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // AI Correction Panel
            when (val aiState = state.aiCorrectionState) {
                is AiTaskState.Idle -> Unit
                is AiTaskState.Loading -> AiLoadingCard("$aiProviderName 正在逐字排查错别字与语病…")
                is AiTaskState.Error -> AiErrorCard(
                    message = aiState.message,
                    onRetry = onAiCorrectClick,
                    onDismiss = onDismissAiCorrection,
                )
                is AiTaskState.Success -> AiCorrectionCard(
                    result = aiState.data,
                    onApply = { onApplyAiCorrection(aiState.data) },
                    onAppendSuggestion = onAppendPhrase,
                    onDismiss = onDismissAiCorrection,
                )
            }

            // AI Prediction Panel
            when (val predState = state.aiPredictionState) {
                is AiTaskState.Idle -> Unit
                is AiTaskState.Loading -> AiLoadingCard("$aiProviderName 正在生成上下文智能联想…")
                is AiTaskState.Error -> AiErrorCard(
                    message = predState.message,
                    onRetry = onAiPredictClick,
                    onDismiss = onDismissAiPrediction,
                )
                is AiTaskState.Success -> AiPredictionCard(
                    result = predState.data,
                    onAppendPhrase = onAppendPhrase,
                    onUseRewrite = onSampleSentenceClick,
                    onDismiss = onDismissAiPrediction,
                )
            }
        }

        // Docked interactive tactile keyboard
        TactileComposeKeyboard(
            composingBuffer = state.composingBuffer,
            candidates = state.candidates,
            isChinese = state.isChinese,
            layoutMode = state.layoutMode,
            isShiftOn = state.isShiftOn,
            prefs = prefs,
            onKeyPress = onKeyPress,
            onBackspace = onBackspace,
            onSpace = onSpace,
            onEnter = onEnter,
            onToggleShift = onToggleShift,
            onToggleLanguage = onToggleLanguage,
            onToggleT9 = onToggleT9,
            onToggleSymbols = onToggleSymbols,
            onCandidateClick = onCandidateClick,
            onCandidateLongClick = { item ->
                if (!item.isPrediction && item.score < 90f && state.composingBuffer.isNotEmpty()) {
                    tuningCandidate = item
                }
            },
            clipboardEntries = clipboardEntries,
            isSelectMode = state.isSelectMode,
            hasSelection = state.activeSelectionRange() != null,
            onOpenClipboard = onOpenClipboard,
            onOpenEditCursor = onOpenEditCursor,
            onBackToKeyboard = onBackToKeyboard,
            onQuickPaste = {
                val pasted = onQuickPaste()
                if (pasted.isNullOrEmpty()) {
                    Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                }
            },
            onPasteClipboardText = { text ->
                onPasteClipboardText(text)
            },
            onToggleClipboardPin = onToggleClipboardPin,
            onDeleteClipboardEntry = onDeleteClipboardEntry,
            onClearUnpinnedClipboard = onClearUnpinnedClipboard,
            onMoveCursor = onMoveCursor,
            onToggleSelectMode = onToggleSelectMode,
            onSelectAll = onSelectAll,
            onCopy = {
                val copied = onCopy()
                Toast.makeText(
                    context,
                    if (copied.isNullOrEmpty()) "没有可复制的内容" else "已复制（${copied.length} 字）",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onCut = {
                val cut = onCut()
                Toast.makeText(
                    context,
                    if (cut.isNullOrEmpty()) "没有可剪切的内容" else "已剪切（${cut.length} 字）",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            emojiKaomojiSnapshot = emojiKaomojiSnapshot,
            isEmojiUpdating = isEmojiUpdating,
            onOpenEmoji = onOpenEmoji,
            onInsertEmoji = onInsertEmoji,
            onInsertKaomoji = onInsertKaomoji,
            onCheckEmojiUpdate = onCheckEmojiUpdate,
            onClearDraft = onClearDraft,
            maxKeyboardHeight = maxKeyboardHeight,
        )
        }
    }

    tuningCandidate?.let { target ->
        CandidateTuneDialog(
            candidate = target,
            composingBuffer = state.composingBuffer,
            onPin = {
                onPinCandidate(target)
                Toast.makeText(context, "已将「${target.text}」设为首选置顶", Toast.LENGTH_SHORT).show()
                tuningCandidate = null
            },
            onBoost = {
                onBoostCandidate(target)
                Toast.makeText(context, "已提高「${target.text}」本地权重", Toast.LENGTH_SHORT).show()
                tuningCandidate = null
            },
            onSuppress = {
                onSuppressCandidate(target)
                Toast.makeText(context, "已屏蔽「${target.text}」，可在 词库→词频 恢复", Toast.LENGTH_SHORT).show()
                tuningCandidate = null
            },
            onDismiss = { tuningCandidate = null },
        )
    }
}

@Composable
private fun CandidateTuneDialog(
    candidate: CandidateItem,
    composingBuffer: String,
    onPin: () -> Unit,
    onBoost: () -> Unit,
    onSuppress: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调教候选词「${candidate.text}」") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "编码：${candidate.matchedInput.ifBlank { composingBuffer }}\n规则会立即写入本地 UserDB，重启后永久生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onPin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("candidate_tune_pin"),
                ) {
                    Icon(Icons.Filled.VerticalAlignTop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("设为首选置顶")
                }
                FilledTonalButton(
                    onClick = onBoost,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("candidate_tune_boost"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("记忆权重 +1")
                }
                OutlinedButton(
                    onClick = onSuppress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("candidate_tune_suppress"),
                ) {
                    Icon(
                        Icons.Filled.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("屏蔽此候选词", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun FixBadgePill(
    banner: LastFixBanner,
    fixBg: androidx.compose.ui.graphics.Color,
    fixText: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(fixBg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = fixText,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = "${banner.original} → ${banner.fixed}",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fixText,
        )
    }
}

@Composable
private fun AiLoadingCard(message: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp)),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun AiErrorCard(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f), MaterialTheme.shapes.medium),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_dismiss))
                }
                TextButton(onClick = onRetry) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_retry))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiCorrectionCard(
    result: AiCorrectionResult,
    onApply: () -> Unit,
    onAppendSuggestion: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val kb = LocalKeyboardColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (result.hasChanges) MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
                MaterialTheme.shapes.medium,
            )
            .testTag("ai_correction_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (result.hasChanges) Icons.Filled.AutoAwesome else Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = if (result.hasChanges) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (result.hasChanges) "AI 发现可优化之处" else "语句非常准确",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_dismiss),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Text(
                text = result.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (result.hasChanges) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = result.correctedText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (result.changes.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    result.changes.forEach { change ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(kb.fixBadgeBg)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = change.wrong,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    textDecoration = TextDecoration.LineThrough,
                                ),
                                color = kb.fixBadgeText.copy(alpha = 0.75f),
                            )
                            Text(
                                text = "→ ${change.right}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = kb.fixBadgeText,
                            )
                            if (change.reason.isNotBlank()) {
                                Text(
                                    text = "· ${change.reason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = kb.fixBadgeText.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }
                }
            }

            if (result.hasChanges) {
                Button(
                    onClick = onApply,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("apply_ai_correction_button"),
                ) {
                    Text(stringResource(R.string.action_apply_fix))
                }
            }

            if (result.suggestions.isNotEmpty()) {
                Text(
                    text = "顺手接一句：",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    result.suggestions.forEach { phrase ->
                        Surface(
                            onClick = { onAppendSuggestion(phrase) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text(
                                text = phrase,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiPredictionCard(
    result: AiPredictionResult,
    onAppendPhrase: (String) -> Unit,
    onUseRewrite: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
            .testTag("ai_prediction_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "AI 智能联想",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_dismiss),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (result.continuations.isNotEmpty()) {
                Text(
                    text = "点击直接续写：",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    result.continuations.forEach { item ->
                        Surface(
                            onClick = { onAppendPhrase(item) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Text(
                                text = item,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            if (result.toneRewrites.isNotEmpty()) {
                Text(
                    text = "整句润色（点击替换）：",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.toneRewrites.forEach { rewrite ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onUseRewrite(rewrite) },
                        ) {
                            Text(
                                text = rewrite,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

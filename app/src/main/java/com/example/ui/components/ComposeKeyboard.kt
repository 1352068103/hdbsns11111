package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardCapslock
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.example.R
import com.example.data.ClipboardEntry
import com.example.data.EmojiKaomojiSnapshot
import com.example.engine.CandidateItem
import com.example.engine.KeySwipeSymbols
import com.example.engine.TypingPreferences
import com.example.ui.CursorDirection
import com.example.ui.KeyboardLayoutMode
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalKeyboardColors

@Composable
fun TactileComposeKeyboard(
    composingBuffer: String,
    candidates: List<CandidateItem>,
    isChinese: Boolean,
    layoutMode: KeyboardLayoutMode,
    isShiftOn: Boolean,
    prefs: TypingPreferences,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onEnter: () -> Unit,
    onToggleShift: () -> Unit,
    onToggleLanguage: () -> Unit,
    onToggleT9: () -> Unit,
    onToggleSymbols: () -> Unit,
    onCandidateClick: (CandidateItem) -> Unit,
    onCandidateLongClick: (CandidateItem) -> Unit = {},
    clipboardEntries: List<ClipboardEntry> = emptyList(),
    isSelectMode: Boolean = false,
    hasSelection: Boolean = false,
    onOpenClipboard: () -> Unit = {},
    onOpenEditCursor: () -> Unit = {},
    onBackToKeyboard: () -> Unit = {},
    onQuickPaste: () -> Unit = {},
    onPasteClipboardText: (String) -> Unit = {},
    onToggleClipboardPin: (String) -> Unit = {},
    onDeleteClipboardEntry: (String) -> Unit = {},
    onClearUnpinnedClipboard: () -> Unit = {},
    onMoveCursor: (CursorDirection) -> Unit = {},
    onToggleSelectMode: () -> Unit = {},
    onSelectAll: () -> Unit = {},
    onCopy: () -> Unit = {},
    onCut: () -> Unit = {},
    emojiKaomojiSnapshot: EmojiKaomojiSnapshot = EmojiKaomojiSnapshot(),
    isEmojiUpdating: Boolean = false,
    onOpenEmoji: () -> Unit = {},
    onInsertEmoji: (String) -> Unit = {},
    onInsertKaomoji: (String) -> Unit = {},
    onCheckEmojiUpdate: () -> Unit = {},
    onClearDraft: () -> Unit = {},
    onAiCorrection: () -> Unit = {},
    maxKeyboardHeight: Dp? = null,
    modifier: Modifier = Modifier,
) {
    val kb = LocalKeyboardColors.current
    val haptic = LocalHapticFeedback.current
    var showMoreSymbols by remember { mutableStateOf(false) }
    val isCompactHeight = maxKeyboardHeight != null && maxKeyboardHeight < 300.dp
    val toolbarHeight = if (isCompactHeight) 32.dp else 38.dp
    val candidateHeight = if (isCompactHeight) 34.dp else 46.dp
    val trayVertPad = if (isCompactHeight) 3.dp else 5.dp
    val keyGap = (3f * prefs.keySpacingScale / prefs.keyWidthScale).dp.coerceIn(1.dp, 6.dp)
    val rowGap = ((if (isCompactHeight) 3f else 6f) * prefs.keySpacingScale).dp.coerceIn(2.dp, 8.dp)
    val isSymbolLayout = layoutMode == KeyboardLayoutMode.SYMBOLS
    val isExpandedSymbolLayout = isSymbolLayout && showMoreSymbols
    val rowCount = when {
        isExpandedSymbolLayout -> 3
        isSymbolLayout -> 4
        layoutMode == KeyboardLayoutMode.QWERTY && prefs.showNumberRow -> 5
        else -> 4
    }
    val desiredBaseKeyHeight = (50f * prefs.keyHeightScale).dp
    val budgetPerRow = if (maxKeyboardHeight != null) {
        val symbolCategoryHeight = if (isExpandedSymbolLayout) 28.dp else 0.dp
        val chrome = (trayVertPad * 2) + toolbarHeight + candidateHeight + symbolCategoryHeight + 3.dp + (rowGap * rowCount)
        ((maxKeyboardHeight - chrome) / rowCount).coerceAtLeast(32.dp)
    } else {
        desiredBaseKeyHeight + 3.dp
    }
    val keyHeight: Dp = minOf(desiredBaseKeyHeight, budgetPerRow)
    val letterExtra: Dp = if (isCompactHeight) 0.dp else (budgetPerRow - keyHeight).coerceIn(0.dp, 3.dp)
    val allowCompactFloor = maxKeyboardHeight != null && budgetPerRow < 48.dp

    fun tapHaptic() {
        if (prefs.hapticFeedback) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(kb.tray, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            )
            .padding(horizontal = 1.dp, vertical = trayVertPad),
    ) {
        val candidateScrollState = rememberScrollState()
        var showAllCandidates by remember { mutableStateOf(false) }
        LaunchedEffect(layoutMode) {
            if (layoutMode != KeyboardLayoutMode.SYMBOLS) {
                showMoreSymbols = false
            }
        }
        LaunchedEffect(composingBuffer) {
            candidateScrollState.scrollTo(0)
        }
        if (showAllCandidates) {
            AlertDialog(
                onDismissRequest = { showAllCandidates = false },
                title = { Text("选择候选字") },
                text = {
                    Column(
                        modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        candidates.forEach { item ->
                            Text(
                                text = if (item.isAutoFixed && !item.fixHint.isNullOrBlank()) item.text + "·改" else item.text,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        showAllCandidates = false
                                        tapHaptic()
                                        onCandidateClick(item)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("candidate_more_item"),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAllCandidates = false }) { Text("关闭") }
                },
            )
        }

        // Row 1: Pinyin composing readout OR quick utility strip (clipboard / paste / copy / cursor arrows)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(toolbarHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (composingBuffer.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = composingBuffer,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isCompactHeight) 11.5.sp else 13.sp,
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                }
            } else {
                KeyboardQuickToolStrip(
                    layoutMode = layoutMode,
                    isSelectMode = isSelectMode,
                    onOpenEmoji = {
                        tapHaptic()
                        onOpenEmoji()
                    },
                    onOpenClipboard = {
                        tapHaptic()
                        onOpenClipboard()
                    },
                    onQuickPaste = {
                        tapHaptic()
                        onQuickPaste()
                    },
                    onQuickCopy = {
                        tapHaptic()
                        onCopy()
                    },
                    onOpenEditCursor = {
                        tapHaptic()
                        onOpenEditCursor()
                    },
                    onAiCorrection = {
                        tapHaptic()
                        onAiCorrection()
                    },
                )
            }
        }

        // Row 2: Scrollable candidate bar + pinned apostrophe split chip when composing Chinese
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(candidateHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(candidateScrollState)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (candidates.isEmpty()) {
                    Text(
                        text = if (isChinese) "输入拼音即可选词…" else "Type to see suggestions…",
                        style = MaterialTheme.typography.bodySmall,
                        color = kb.keySubText,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                } else {
                    candidates.forEachIndexed { idx, item ->
                        CandidatePill(
                            item = item,
                            isTop = idx == 0 && composingBuffer.isNotEmpty(),
                            onClick = {
                                tapHaptic()
                                onCandidateClick(item)
                            },
                            onLongClick = {
                                tapHaptic()
                                onCandidateLongClick(item)
                            },
                        )
                    }
                }
            }
            if (composingBuffer.isNotEmpty() && candidates.size > 3) {
                Text(
                    text = "更多",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAllCandidates = true }
                        .padding(horizontal = 9.dp, vertical = 8.dp)
                        .testTag("candidate_more"),
                )
            }
        }

        Spacer(modifier = Modifier.height(3.dp))

        if (layoutMode == KeyboardLayoutMode.EMOJI) {
            EmojiKaomojiPanel(
                snapshot = emojiKaomojiSnapshot,
                panelHeight = (keyHeight * 4f) + (rowGap * 3f),
                isUpdating = isEmojiUpdating,
                onInsertEmoji = {
                    tapHaptic()
                    onInsertEmoji(it)
                },
                onInsertKaomoji = {
                    tapHaptic()
                    onInsertKaomoji(it)
                },
                onBackspace = {
                    tapHaptic()
                    onBackspace()
                },
                onCheckUpdate = {
                    tapHaptic()
                    onCheckEmojiUpdate()
                },
                onBackToKeyboard = {
                    tapHaptic()
                    onBackToKeyboard()
                },
            )
        } else if (layoutMode == KeyboardLayoutMode.CLIPBOARD) {
            ClipboardHistoryPanel(
                entries = clipboardEntries,
                panelHeight = (keyHeight * 4f) + (rowGap * 3f),
                onPasteText = {
                    tapHaptic()
                    onPasteClipboardText(it)
                },
                onTogglePin = {
                    tapHaptic()
                    onToggleClipboardPin(it)
                },
                onDelete = {
                    tapHaptic()
                    onDeleteClipboardEntry(it)
                },
                onClearUnpinned = {
                    tapHaptic()
                    onClearUnpinnedClipboard()
                },
                onBackToKeyboard = {
                    tapHaptic()
                    onBackToKeyboard()
                },
            )
        } else if (layoutMode == KeyboardLayoutMode.EDIT_CURSOR) {
            CursorEditPadPanel(
                keyHeight = keyHeight,
                isSelectMode = isSelectMode,
                hasSelection = hasSelection,
                onMoveCursor = {
                    tapHaptic()
                    onMoveCursor(it)
                },
                onToggleSelectMode = {
                    tapHaptic()
                    onToggleSelectMode()
                },
                onSelectAll = {
                    tapHaptic()
                    onSelectAll()
                },
                onCopy = {
                    tapHaptic()
                    onCopy()
                },
                onCut = {
                    tapHaptic()
                    onCut()
                },
                onPaste = {
                    tapHaptic()
                    onQuickPaste()
                },
                onBackspace = {
                    tapHaptic()
                    onBackspace()
                },
                onEnter = {
                    tapHaptic()
                    onEnter()
                },
                onBackToKeyboard = {
                    tapHaptic()
                    onBackToKeyboard()
                },
            )
        } else if (layoutMode == KeyboardLayoutMode.SYMBOLS && !showMoreSymbols) {
            NumpadNineGridSection(
                keyHeight = keyHeight + letterExtra,
                rowGap = rowGap,
                allowCompactFloor = allowCompactFloor,
                showPopup = prefs.keyPopup,
                keyWidthScale = prefs.keyWidthScale,
                keyGap = keyGap,
                onKeyPress = {
                    tapHaptic()
                    onKeyPress(it)
                },
                onBackspace = {
                    tapHaptic()
                    onBackspace()
                },
                onSpace = {
                    tapHaptic()
                    onSpace()
                },
                onEnter = {
                    tapHaptic()
                    onEnter()
                },
                onBackToLetters = {
                    tapHaptic()
                    onToggleSymbols()
                },
                onOpenMoreSymbols = {
                    tapHaptic()
                    showMoreSymbols = true
                },
            )
        } else {
            when (layoutMode) {
                KeyboardLayoutMode.QWERTY -> QwertyKeysSection(
                    composingBuffer = composingBuffer,
                    isChinese = isChinese,
                    isShiftOn = isShiftOn,
                    keyHeight = keyHeight,
                    letterExtra = letterExtra,
                    rowGap = rowGap,
                    allowCompactFloor = allowCompactFloor,
                    prefs = prefs,
                    keyGap = keyGap,
                    onKeyPress = {
                        tapHaptic()
                        onKeyPress(it)
                    },
                    onToggleShift = {
                        tapHaptic()
                        onToggleShift()
                    },
                    onBackspace = {
                        tapHaptic()
                        onBackspace()
                    },
                    onClearDraft = {
                        tapHaptic()
                        onClearDraft()
                    },
                )

                KeyboardLayoutMode.T9 -> T9KeysSection(
                    keyHeight = keyHeight + letterExtra,
                    keyWidthScale = prefs.keyWidthScale,
                    keyGap = keyGap,
                    onKeyPress = {
                        tapHaptic()
                        onKeyPress(it)
                    },
                    onBackspace = {
                        tapHaptic()
                        onBackspace()
                    },
                )

                KeyboardLayoutMode.SYMBOLS -> SymbolKeysSection(
                    keyHeight = keyHeight,
                    rowGap = rowGap,
                    keyWidthScale = prefs.keyWidthScale,
                    keyGap = keyGap,
                    allowCompactFloor = allowCompactFloor,
                    onKeyPress = {
                        tapHaptic()
                        onKeyPress(it)
                    },
                    onBackspace = {
                        tapHaptic()
                        onBackspace()
                    },
                )

                KeyboardLayoutMode.CLIPBOARD,
                KeyboardLayoutMode.EDIT_CURSOR,
                KeyboardLayoutMode.EMOJI,
                -> Unit
            }

            Spacer(modifier = Modifier.height(rowGap))

            // Bottom control row with wider, easier-to-hit buttons (no unused 9-key button)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(keyGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val bottomRowHeight = (keyHeight - 2.dp).coerceAtLeast(if (allowCompactFloor) 32.dp else 48.dp)
                MechanicalKey(
                    label = if (layoutMode == KeyboardLayoutMode.SYMBOLS) "返回" else "123",
                    height = bottomRowHeight,
                    allowCompactFloor = allowCompactFloor,
                    isFunction = true,
                    textSizeSp = 14f,
                    onClick = {
                        tapHaptic()
                        if (layoutMode == KeyboardLayoutMode.SYMBOLS) {
                            showMoreSymbols = false
                            onToggleSymbols()
                        } else {
                            showMoreSymbols = true
                            onToggleSymbols()
                        }
                    },
                    modifier = Modifier
                        .weight(1.22f / prefs.keyWidthScale)
                        .testTag("key_symbols"),
                    contentDesc = stringResource(R.string.cd_switch_symbol),
                )

                if (layoutMode == KeyboardLayoutMode.SYMBOLS) {
                    MechanicalKey(
                        label = "123",
                        height = bottomRowHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        textSizeSp = 14f,
                        labelColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            tapHaptic()
                            showMoreSymbols = false
                        },
                        modifier = Modifier
                            .weight(1.12f / prefs.keyWidthScale)
                            .testTag("key_back_to_numpad"),
                        contentDesc = "九宫格数字键盘",
                    )
                } else {
                    MechanicalKey(
                        label = if (isChinese) "中" else "EN",
                        height = bottomRowHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        textSizeSp = 14.5f,
                        labelColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            tapHaptic()
                            onToggleLanguage()
                        },
                        modifier = Modifier
                            .weight(1.12f)
                            .testTag("key_lang_toggle"),
                        contentDesc = stringResource(R.string.cd_switch_lang),
                    )
                }

                MechanicalKey(
                    label = if (isChinese) "智键拼音" else "English",
                    subIcon = Icons.Filled.SpaceBar,
                    height = bottomRowHeight,
                    allowCompactFloor = allowCompactFloor,
                    onClick = {
                        tapHaptic()
                        onSpace()
                    },
                    modifier = Modifier
                        .weight(4.20f * prefs.keyWidthScale)
                        .testTag("key_space"),
                    contentDesc = stringResource(R.string.cd_space),
                )

                val commaChar = if (isChinese) "，" else ","
                val periodChar = if (isChinese) "。" else "."
                MechanicalKey(
                    label = commaChar,
                    swipeHint = periodChar,
                    height = bottomRowHeight,
                    allowCompactFloor = allowCompactFloor,
                    isFunction = true,
                    textSizeSp = 18f,
                    onClick = {
                        tapHaptic()
                        onKeyPress(commaChar)
                    },
                    onSwipeUp = {
                        tapHaptic()
                        onKeyPress(periodChar)
                    },
                    modifier = Modifier
                        .weight(1.0f / prefs.keyWidthScale)
                        .testTag("key_comma"),
                )

                MechanicalKey(
                    label = "",
                    icon = Icons.AutoMirrored.Filled.KeyboardReturn,
                    height = bottomRowHeight,
                    allowCompactFloor = allowCompactFloor,
                    isAccent = true,
                    onClick = {
                        tapHaptic()
                        onEnter()
                    },
                    modifier = Modifier
                        .weight(1.46f / prefs.keyWidthScale)
                        .testTag("key_enter"),
                    contentDesc = stringResource(R.string.cd_enter),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CandidatePill(
    item: CandidateItem,
    isTop: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val kb = LocalKeyboardColors.current
    val bgColor = when {
        item.isCustomShortcut -> MaterialTheme.colorScheme.tertiaryContainer
        isTop && item.isAutoFixed -> kb.fixBadgeBg
        isTop -> MaterialTheme.colorScheme.primaryContainer
        else -> kb.keyCap
    }
    val textColor = when {
        item.isCustomShortcut -> MaterialTheme.colorScheme.onTertiaryContainer
        isTop && item.isAutoFixed -> kb.fixBadgeText
        isTop -> MaterialTheme.colorScheme.onPrimaryContainer
        item.isAutoFixed -> kb.fixBadgeText
        else -> kb.keyText
    }
    val borderColor = when {
        item.isAutoFixed -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
        isTop -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("candidate_chip"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (item.isAutoFixed) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary),
                )
            }
            Text(
                text = item.text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = if (isTop) FontWeight.Bold else FontWeight.Medium,
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.isCustomShortcut) {
                Text(
                    text = "短语",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = textColor.copy(alpha = 0.85f),
                )
            } else if (item.isAutoFixed && isTop) {
                Text(
                    text = "纠",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = textColor.copy(alpha = 0.9f),
                )
            }
        }
    }
}

@Composable
private fun QwertyKeysSection(
    composingBuffer: String,
    isChinese: Boolean,
    isShiftOn: Boolean,
    keyHeight: Dp,
    letterExtra: Dp,
    rowGap: Dp,
    allowCompactFloor: Boolean,
    prefs: TypingPreferences,
    keyGap: Dp,
    onKeyPress: (String) -> Unit,
    onToggleShift: () -> Unit,
    onBackspace: () -> Unit,
    onClearDraft: () -> Unit,
) {
    val rows = remember(prefs.showNumberRow) {
        buildList {
            if (prefs.showNumberRow) {
                add(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"))
            }
            add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"))
            add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"))
            add(listOf("z", "x", "c", "v", "b", "n", "m"))
        }
    }

    val letterKeyHeight = keyHeight + letterExtra

    Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
        rows.forEachIndexed { rowIdx, keys ->
            val isLetterRow = keys.firstOrNull()?.firstOrNull()?.isLetter() == true
            val rowHeight = if (isLetterRow) letterKeyHeight else keyHeight
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(keyGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (rowIdx == rows.lastIndex) {
                    MechanicalKey(
                        label = if (isChinese) "分词" else "",
                        icon = if (isChinese) null else if (isShiftOn) Icons.Filled.KeyboardCapslock else Icons.Filled.KeyboardArrowUp,
                        height = rowHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = isChinese || !isShiftOn,
                        isAccent = !isChinese && isShiftOn,
                        textSizeSp = if (isChinese) 14.5f else null,
                        onClick = {
                            if (isChinese) {
                                if (composingBuffer.isNotEmpty() && !composingBuffer.endsWith("'")) onKeyPress("'")
                            } else {
                                onToggleShift()
                            }
                        },
                        modifier = Modifier
                            .weight(1.28f / prefs.keyWidthScale)
                            .testTag(if (isChinese) "key_pinyin_split" else "key_shift"),
                        contentDesc = if (isChinese) "拼音分词" else stringResource(R.string.cd_shift),
                    )
                }

                if (keys.size == 9) {
                    Spacer(modifier = Modifier.weight(0.35f / prefs.keyWidthScale))
                }

                keys.forEach { key ->
                    val isLetter = key[0].isLetter()
                    val display = if (isShiftOn && isLetter && !isChinese) {
                        key.uppercase()
                    } else key
                    val swipeSym = if (isLetter) KeySwipeSymbols.forKey(key, isChinese) else null
                    MechanicalKey(
                        label = display,
                        swipeHint = swipeSym,
                        height = rowHeight,
                        allowCompactFloor = allowCompactFloor,
                        textSizeSp = if (isLetter) 22f else 18f,
                        showPopup = prefs.keyPopup,
                        onClick = { onKeyPress(display) },
                        onSwipeUp = swipeSym?.let { sym -> { onKeyPress(sym) } },
                        modifier = Modifier
                            .weight(prefs.keyWidthScale)
                            .testTag("key_$key"),
                    )
                }

                if (keys.size == 9) {
                    Spacer(modifier = Modifier.weight(0.35f / prefs.keyWidthScale))
                }

                if (rowIdx == rows.lastIndex) {
                    MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = rowHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        repeatOnHold = true,
                        onClick = onBackspace,
                        onSwipeUp = onClearDraft,
                        modifier = Modifier
                            .weight(1.28f / prefs.keyWidthScale)
                            .testTag("key_backspace"),
                        contentDesc = stringResource(R.string.cd_backspace) + "，上滑清空",
                    )
                }
            }
        }
    }
}

@Composable
private fun T9KeysSection(
    keyHeight: Dp,
    keyWidthScale: Float,
    keyGap: Dp,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val t9Grid = listOf(
        listOf("1" to "，。", "2" to "ABC", "3" to "DEF"),
        listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
        listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
    )

    Column(verticalArrangement = Arrangement.spacedBy(keyGap)) {
        t9Grid.forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(keyGap),
            ) {
                row.forEach { (digit, letters) ->
                    MechanicalKey(
                        label = if (digit == "1") "标点" else letters,
                        subText = if (digit == "1") "，。？" else digit,
                        height = keyHeight,
                        onClick = {
                            if (digit == "1") onKeyPress("。") else onKeyPress(digit)
                        },
                        modifier = Modifier
                            .weight(keyWidthScale)
                            .testTag("key_t9_$digit"),
                    )
                }
                if (rowIdx == 0) {
                    MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = keyHeight,
                        isFunction = true,
                        repeatOnHold = true,
                        onClick = onBackspace,
                        modifier = Modifier
                            .weight(0.75f / keyWidthScale)
                            .testTag("key_t9_backspace"),
                        contentDesc = stringResource(R.string.cd_backspace),
                    )
                } else {
                    val quickPunct = if (rowIdx == 1) "！" else "？"
                    MechanicalKey(
                        label = quickPunct,
                        height = keyHeight,
                        isFunction = true,
                        onClick = { onKeyPress(quickPunct) },
                        modifier = Modifier.weight(0.75f / keyWidthScale),
                    )
                }
            }
        }
    }
}

@Composable
private fun NumpadNineGridSection(
    keyHeight: Dp,
    rowGap: Dp,
    keyWidthScale: Float,
    keyGap: Dp,
    allowCompactFloor: Boolean,
    showPopup: Boolean,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onEnter: () -> Unit,
    onBackToLetters: () -> Unit,
    onOpenMoreSymbols: () -> Unit,
) {
    val digitRows = listOf(
        Triple("+", listOf("1", "2", "3"), "BACKSPACE"),
        Triple("-", listOf("4", "5", "6"), "SPACE"),
        Triple("*", listOf("7", "8", "9"), "/"),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("numpad_grid"),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        digitRows.forEach { (leftOp, digits, rightKey) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(keyGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MechanicalKey(
                    label = leftOp,
                    height = keyHeight,
                    allowCompactFloor = allowCompactFloor,
                    isFunction = true,
                    textSizeSp = 22f,
                    onClick = { onKeyPress(leftOp) },
                    modifier = Modifier.weight(1f / keyWidthScale),
                )
                digits.forEach { digit ->
                    MechanicalKey(
                        label = digit,
                        height = keyHeight,
                        allowCompactFloor = allowCompactFloor,
                        textSizeSp = 30f,
                        showPopup = showPopup,
                        onClick = { onKeyPress(digit) },
                        modifier = Modifier
                            .weight(1.45f * keyWidthScale)
                            .testTag("key_num_$digit"),
                    )
                }
                when (rightKey) {
                    "BACKSPACE" -> MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = keyHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        repeatOnHold = true,
                        onClick = onBackspace,
                        modifier = Modifier
                            .weight(1.05f / keyWidthScale)
                            .testTag("key_num_backspace"),
                        contentDesc = stringResource(R.string.cd_backspace),
                    )
                    "SPACE" -> MechanicalKey(
                        label = "",
                        icon = Icons.Filled.SpaceBar,
                        height = keyHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        onClick = onSpace,
                        modifier = Modifier
                            .weight(1.05f / keyWidthScale)
                            .testTag("key_num_space"),
                        contentDesc = stringResource(R.string.cd_space),
                    )
                    else -> MechanicalKey(
                        label = rightKey,
                        height = keyHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        textSizeSp = 22f,
                        onClick = { onKeyPress(rightKey) },
                        modifier = Modifier.weight(1.05f / keyWidthScale),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(keyGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MechanicalKey(
                label = "返回",
                height = keyHeight,
                allowCompactFloor = allowCompactFloor,
                isFunction = true,
                textSizeSp = 15.5f,
                onClick = onBackToLetters,
                modifier = Modifier
                    .weight(1f / keyWidthScale)
                    .testTag("key_symbols"),
                contentDesc = stringResource(R.string.cd_switch_symbol),
            )
            MechanicalKey(
                label = "符号",
                height = keyHeight,
                allowCompactFloor = allowCompactFloor,
                isFunction = true,
                textSizeSp = 15.5f,
                labelColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenMoreSymbols,
                modifier = Modifier
                    .weight(1.45f * keyWidthScale)
                    .testTag("key_more_symbols"),
                contentDesc = "更多标点符号",
            )
            MechanicalKey(
                label = "0",
                height = keyHeight,
                allowCompactFloor = allowCompactFloor,
                textSizeSp = 30f,
                showPopup = showPopup,
                onClick = { onKeyPress("0") },
                modifier = Modifier
                    .weight(1.45f * keyWidthScale)
                    .testTag("key_num_0"),
            )
            MechanicalKey(
                label = ".",
                height = keyHeight,
                allowCompactFloor = allowCompactFloor,
                isFunction = true,
                textSizeSp = 26f,
                onClick = { onKeyPress(".") },
                modifier = Modifier
                    .weight(1.45f * keyWidthScale)
                    .testTag("key_num_dot"),
            )
            MechanicalKey(
                label = "",
                icon = Icons.AutoMirrored.Filled.KeyboardReturn,
                height = keyHeight,
                allowCompactFloor = allowCompactFloor,
                isAccent = true,
                onClick = onEnter,
                modifier = Modifier
                    .weight(1.05f / keyWidthScale)
                    .testTag("key_num_enter"),
                contentDesc = stringResource(R.string.cd_enter),
            )
        }
    }
}

@Composable
private fun SymbolKeysSection(
    keyHeight: Dp,
    rowGap: Dp,
    keyWidthScale: Float,
    keyGap: Dp,
    allowCompactFloor: Boolean,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val categories = listOf(
        "常用" to listOf("，", "。", "！", "？", "：", "；", "、", "…", "—", "·", "“”", "‘’", "（）", "【】", "《》", "「」", "『』", "～", "＠", "＃"),
        "数学" to listOf("+", "−", "×", "÷", "=", "≠", "≈", "<", ">", "≤", "≥", "±", "%", "‰", "√", "∞", "π", "^", "∑", "∫"),
        "括号" to listOf("(", ")", "[", "]", "{", "}", "<", ">", "（）", "【】", "《》", "「」", "『』", "〔〕", "〖〗", "〈〉", "﹝﹞", "⟨⟩", "⟦⟧", "⦅⦆"),
        "货币" to listOf("¥", "$", "€", "£", "₽", "₩", "₹", "¢", "₫", "₱", "฿", "₴", "₦", "₡", "₲", "₵", "₸", "₪", "₭", "₮"),
        "特殊" to listOf("@", "#", "&", "*", "_", "-", "/", "\\", "|", "~", "•", "★", "☆", "♡", "♥", "→", "←", "↑", "↓", "✓"),
    )
    var selectedCategory by remember { mutableStateOf(0) }
    val symbols = categories[selectedCategory].second

    Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(keyGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            categories.forEachIndexed { index, category ->
                Text(
                    text = category.first,
                    color = if (selectedCategory == index) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selectedCategory == index) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .clickable { selectedCategory = index }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("symbol_category_$index"),
                )
            }
        }
        symbols.chunked(10).forEachIndexed { rowIdx, keys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(keyGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                keys.forEach { sym ->
                    MechanicalKey(
                        label = sym,
                        height = keyHeight,
                        allowCompactFloor = allowCompactFloor,
                        textSizeSp = if (sym.length >= 2) 14.5f else 19f,
                        onClick = { onKeyPress(sym) },
                        modifier = Modifier.weight(keyWidthScale),
                    )
                }
                if (rowIdx == 1) {
                    MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = keyHeight,
                        allowCompactFloor = allowCompactFloor,
                        isFunction = true,
                        repeatOnHold = true,
                        onClick = onBackspace,
                        modifier = Modifier.weight(1.15f / keyWidthScale),
                        contentDesc = stringResource(R.string.cd_backspace),
                    )
                }
            }
        }
    }
}

@Composable
private fun MechanicalKey(
    label: String,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subText: String? = null,
    swipeHint: String? = null,
    onSwipeUp: (() -> Unit)? = null,
    labelColor: Color? = null,
    textSizeSp: Float? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    subIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    isFunction: Boolean = false,
    isAccent: Boolean = false,
    showPopup: Boolean = false,
    repeatOnHold: Boolean = false,
    allowCompactFloor: Boolean = false,
    contentDesc: String? = null,
) {
    val kb = LocalKeyboardColors.current
    var isPressed by remember { mutableStateOf(false) }
    var isSwipingUp by remember { mutableStateOf(false) }
    val repeatScope = rememberCoroutineScope()

    val baseColor = when {
        isAccent -> kb.accentKey
        isFunction -> kb.funcKeyCap
        else -> kb.keyCap
    }
    val shadowColor = when {
        isAccent -> kb.accentKeyShadow
        isFunction -> kb.funcKeyShadow
        else -> kb.keyShadow
    }
    val animatedBg by animateColorAsState(
        targetValue = if (isPressed) kb.keyCapPressed else baseColor,
        animationSpec = spring(stiffness = 700f),
        label = "key_bg",
    )
    val textColor = labelColor ?: when {
        isAccent -> kb.accentText
        else -> kb.keyText
    }
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnSwipeUp by rememberUpdatedState(onSwipeUp)
    val effectiveHeight = height.coerceAtLeast(if (allowCompactFloor) 32.dp else 48.dp)
    val isCompactKey = effectiveHeight < 50.dp
    val fontScale = (effectiveHeight.value / 58f).coerceIn(0.72f, 1.0f)
    val popupOffsetY = with(LocalDensity.current) { (-60).dp.roundToPx() }

    Box(
        modifier = modifier
            .height(effectiveHeight)
            .semantics {
                if (contentDesc != null) contentDescription = contentDesc
                onClick {
                    currentOnClick()
                    true
                }
            }
            .clip(RoundedCornerShape(9.dp))
            .background(shadowColor)
            .pointerInput(repeatOnHold, swipeHint) {
                val releaseSlopPx = 18.dp.toPx()
                val swipeThresholdPx = 30.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    isSwipingUp = false
                    var shouldTriggerOnRelease = !repeatOnHold
                    var shouldTriggerSwipe = false
                    val repeatJob = if (repeatOnHold) {
                        currentOnClick()
                        repeatScope.launch {
                            delay(380L)
                            while (true) {
                                currentOnClick()
                                delay(55L)
                            }
                        }
                    } else null

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.pressed) {
                                if (currentOnSwipeUp != null) {
                                    val dy = change.position.y - down.position.y
                                    val dx = change.position.x - down.position.x
                                    isSwipingUp = dy <= -swipeThresholdPx && abs(dy) > abs(dx) * 1.1f
                                }
                            } else {
                                if (isSwipingUp && currentOnSwipeUp != null) {
                                    shouldTriggerSwipe = true
                                    shouldTriggerOnRelease = false
                                } else if (!repeatOnHold) {
                                    shouldTriggerOnRelease =
                                        change.position.x in -releaseSlopPx..(size.width + releaseSlopPx) &&
                                            change.position.y in -releaseSlopPx..(size.height + releaseSlopPx)
                                }
                                change.consume()
                                break
                            }
                        }
                    } finally {
                        repeatJob?.cancel()
                        isPressed = false
                        isSwipingUp = false
                    }
                    if (shouldTriggerSwipe) {
                        currentOnSwipeUp?.invoke()
                    } else if (shouldTriggerOnRelease) {
                        currentOnClick()
                    }
                }
            }
            .padding(bottom = if (isPressed) 0.dp else 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(effectiveHeight)
                .offset(y = if (isPressed) 1.dp else 0.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(animatedBg),
            contentAlignment = Alignment.Center,
        ) {
            when {
                icon != null -> Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(if (isCompactKey) 19.dp else 24.dp),
                )

                subText != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontSize = (10f * fontScale).sp,
                        ),
                        color = kb.keySubText,
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = (13f * fontScale).sp,
                        ),
                        color = textColor,
                    )
                }

                subIcon != null -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = subIcon,
                        contentDescription = null,
                        tint = kb.keySubText,
                        modifier = Modifier.size(if (isCompactKey) 15.dp else 18.dp),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = if (isCompactKey) 11.sp else 12.sp,
                        ),
                        color = kb.keySubText,
                        maxLines = 1,
                    )
                }

                swipeHint != null -> Box(modifier = Modifier.fillMaxWidth().height(effectiveHeight)) {
                    if (effectiveHeight >= 36.dp) {
                        Text(
                            text = swipeHint,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = ((if (swipeHint.length >= 2) 8f else 9f) * fontScale).sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = kb.keySubText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = if (isCompactKey) 1.dp else 2.dp, end = 2.5.dp),
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = ((textSizeSp ?: 22f) * fontScale).sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = textColor,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(top = if (isCompactKey) 2.dp else 5.dp),
                    )
                }

                else -> Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = ((textSizeSp ?: if (label.length > 2) 13f else 20f) * fontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }
        }

        val popupText = if (isSwipingUp && swipeHint != null) swipeHint else label
        if (showPopup && isPressed && (label.length == 1 || (isSwipingUp && swipeHint != null))) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, popupOffsetY),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 8.dp,
                ) {
                    Box(
                        modifier = Modifier.size(
                            width = if (popupText.length >= 2) 68.dp else 54.dp,
                            height = 60.dp,
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = popupText,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = if (popupText.length >= 2) 24.sp else 28.sp,
                            ),
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

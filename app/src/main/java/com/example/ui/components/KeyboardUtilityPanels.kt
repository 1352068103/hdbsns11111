package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ClipboardEntry
import com.example.ui.CursorDirection
import com.example.ui.KeyboardLayoutMode
import com.example.ui.theme.LocalKeyboardColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun KeyboardQuickToolStrip(
    layoutMode: KeyboardLayoutMode,
    isSelectMode: Boolean,
    onOpenEmoji: () -> Unit = {},
    onOpenClipboard: () -> Unit,
    onQuickPaste: () -> Unit,
    onQuickCopy: () -> Unit,
    onOpenEditCursor: () -> Unit,
    onAiCorrection: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ToolbarPillButton(
            label = "表情",
            icon = Icons.Filled.SentimentSatisfiedAlt,
            selected = layoutMode == KeyboardLayoutMode.EMOJI,
            onClick = onOpenEmoji,
            contentDesc = stringResource(R.string.cd_emoji_panel),
            modifier = Modifier
                .weight(0.95f)
                .testTag("toolbar_emoji"),
        )
        ToolbarPillButton(
            label = "剪贴板",
            icon = Icons.Filled.ContentPaste,
            selected = layoutMode == KeyboardLayoutMode.CLIPBOARD,
            onClick = onOpenClipboard,
            contentDesc = stringResource(R.string.cd_clipboard),
            modifier = Modifier
                .weight(1.05f)
                .testTag("toolbar_clipboard"),
        )
        ToolbarPillButton(
            label = "粘贴",
            icon = Icons.Filled.ContentPaste,
            selected = false,
            onClick = onQuickPaste,
            contentDesc = stringResource(R.string.cd_paste),
            modifier = Modifier
                .weight(0.85f)
                .testTag("toolbar_paste"),
        )
        ToolbarPillButton(
            label = "复制",
            icon = Icons.Filled.ContentCopy,
            selected = false,
            onClick = onQuickCopy,
            contentDesc = stringResource(R.string.cd_copy),
            modifier = Modifier
                .weight(0.85f)
                .testTag("toolbar_copy"),
        )
        ToolbarPillButton(
            label = if (isSelectMode) "选择中" else "方向/选",
            icon = Icons.Filled.OpenWith,
            selected = layoutMode == KeyboardLayoutMode.EDIT_CURSOR || isSelectMode,
            onClick = onOpenEditCursor,
            contentDesc = stringResource(R.string.cd_edit_cursor),
            modifier = Modifier
                .weight(1.15f)
                .testTag("toolbar_edit_cursor"),
        )
        ToolbarPillButton(
            label = "AI纠错",
            icon = Icons.Filled.Edit,
            selected = false,
            onClick = onAiCorrection,
            contentDesc = "AI纠错",
            modifier = Modifier
                .weight(0.9f)
                .testTag("toolbar_ai_correction"),
        )
    }
}

@Composable
private fun ToolbarPillButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    contentDesc: String,
    modifier: Modifier = Modifier,
) {
    val kb = LocalKeyboardColors.current
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else kb.funcKeyCap
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else kb.keyText
    val borderColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else Color.Transparent

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ClipboardHistoryPanel(
    entries: List<ClipboardEntry>,
    panelHeight: Dp,
    onPasteText: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearUnpinned: () -> Unit,
    onBackToKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kb = LocalKeyboardColors.current
    val effectiveHeight = panelHeight.coerceAtLeast(150.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(effectiveHeight)
            .padding(horizontal = 4.dp)
            .testTag("clipboard_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                onClick = onBackToKeyboard,
                shape = RoundedCornerShape(10.dp),
                color = kb.funcKeyCap,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("clipboard_back_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = kb.keyText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "返回键盘",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = kb.keyText,
                    )
                }
            }

            Text(
                text = "剪贴板 · ${entries.size} 条",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = kb.keyText,
            )

            Surface(
                onClick = onClearUnpinned,
                enabled = entries.any { !it.isPinned },
                shape = RoundedCornerShape(10.dp),
                color = if (entries.any { !it.isPinned }) MaterialTheme.colorScheme.errorContainer else kb.funcKeyCap.copy(alpha = 0.5f),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("clipboard_clear_button"),
            ) {
                Text(
                    text = "清空",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (entries.any { !it.isPinned }) MaterialTheme.colorScheme.onErrorContainer else kb.keySubText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(kb.keyCap.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentPaste,
                        contentDescription = null,
                        tint = kb.keySubText,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "剪贴板还是空的",
                        style = MaterialTheme.typography.titleSmall,
                        color = kb.keyText,
                    )
                    Text(
                        text = "复制或剪切文字后，点这里即可一键粘贴",
                        style = MaterialTheme.typography.bodySmall,
                        color = kb.keySubText,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(entries, key = { it.id }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = kb.keyCap,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (entry.isPinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable { onPasteText(entry.text) }
                            .testTag("clipboard_item"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                if (entry.isPinned) {
                                    Text(
                                        text = "已置顶 · 点击粘贴",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = entry.text,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                    color = kb.keyText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onTogglePin(entry.id) },
                                modifier = Modifier.testTag("clipboard_pin_button"),
                            ) {
                                Icon(
                                    imageVector = if (entry.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = if (entry.isPinned) "取消置顶" else "置顶",
                                    tint = if (entry.isPinned) MaterialTheme.colorScheme.primary else kb.keySubText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { onDelete(entry.id) },
                                modifier = Modifier.testTag("clipboard_delete_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete_history),
                                    tint = kb.keySubText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CursorEditPadPanel(
    keyHeight: Dp,
    isSelectMode: Boolean,
    hasSelection: Boolean,
    onMoveCursor: (CursorDirection) -> Unit,
    onToggleSelectMode: () -> Unit,
    onSelectAll: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onPaste: () -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onBackToKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actionHeight = (keyHeight * 0.90f).coerceAtLeast(36.dp)
    val dpadHeight = (keyHeight * 1.02f).coerceAtLeast(40.dp)
    val rowGap = if (keyHeight < 50.dp) 3.dp else 5.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 3.dp)
            .testTag("cursor_edit_panel"),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        // Row 1: Select / Select All / Copy / Cut / Paste
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            PadActionKey(
                label = if (isSelectMode) "选择中" else "选择",
                icon = null,
                height = actionHeight,
                isAccent = isSelectMode,
                onClick = onToggleSelectMode,
                modifier = Modifier
                    .weight(1.1f)
                    .testTag("edit_key_select"),
            )
            PadActionKey(
                label = "全选",
                icon = Icons.Filled.SelectAll,
                height = actionHeight,
                onClick = onSelectAll,
                modifier = Modifier
                    .weight(1f)
                    .testTag("edit_key_select_all"),
            )
            PadActionKey(
                label = if (hasSelection) "复制选中" else "复制",
                icon = Icons.Filled.ContentCopy,
                height = actionHeight,
                onClick = onCopy,
                modifier = Modifier
                    .weight(1.1f)
                    .testTag("edit_key_copy"),
            )
            PadActionKey(
                label = "剪切",
                icon = Icons.Filled.ContentCut,
                height = actionHeight,
                onClick = onCut,
                modifier = Modifier
                    .weight(1f)
                    .testTag("edit_key_cut"),
            )
            PadActionKey(
                label = "粘贴",
                icon = Icons.Filled.ContentPaste,
                height = actionHeight,
                onClick = onPaste,
                modifier = Modifier
                    .weight(1f)
                    .testTag("edit_key_paste"),
            )
        }

        // Middle: Big D-Pad (Up / Down / Left / Right with hold-to-repeat) + Right Backspace/Enter
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(
                modifier = Modifier.weight(3.1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    RepeatPadKey(
                        icon = Icons.Filled.KeyboardArrowUp,
                        contentDesc = stringResource(R.string.cd_arrow_up),
                        height = dpadHeight,
                        isSelectActive = isSelectMode,
                        onStep = { onMoveCursor(CursorDirection.UP) },
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("arrow_up"),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RepeatPadKey(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDesc = stringResource(R.string.cd_arrow_left),
                        height = dpadHeight,
                        isSelectActive = isSelectMode,
                        onStep = { onMoveCursor(CursorDirection.LEFT) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("arrow_left"),
                    )
                    RepeatPadKey(
                        icon = Icons.Filled.KeyboardArrowDown,
                        contentDesc = stringResource(R.string.cd_arrow_down),
                        height = dpadHeight,
                        isSelectActive = isSelectMode,
                        onStep = { onMoveCursor(CursorDirection.DOWN) },
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("arrow_down"),
                    )
                    RepeatPadKey(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDesc = stringResource(R.string.cd_arrow_right),
                        height = dpadHeight,
                        isSelectActive = isSelectMode,
                        onStep = { onMoveCursor(CursorDirection.RIGHT) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("arrow_right"),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1.05f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                RepeatPadKey(
                    icon = Icons.AutoMirrored.Filled.Backspace,
                    contentDesc = stringResource(R.string.cd_backspace),
                    height = dpadHeight,
                    isFunction = true,
                    onStep = onBackspace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_key_backspace"),
                )
                PadActionKey(
                    label = "",
                    icon = Icons.AutoMirrored.Filled.KeyboardReturn,
                    height = dpadHeight,
                    isAccent = true,
                    onClick = onEnter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_key_enter"),
                )
            }
        }

        // Bottom bar: Home / Back to keyboard / End
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PadActionKey(
                label = "行首",
                icon = null,
                height = actionHeight,
                onClick = { onMoveCursor(CursorDirection.HOME) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("arrow_home"),
            )
            PadActionKey(
                label = "返回键盘",
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                height = actionHeight,
                onClick = onBackToKeyboard,
                modifier = Modifier
                    .weight(2f)
                    .testTag("edit_back_button"),
            )
            PadActionKey(
                label = "行尾",
                icon = null,
                height = actionHeight,
                onClick = { onMoveCursor(CursorDirection.END) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("arrow_end"),
            )
        }
    }
}

@Composable
private fun PadActionKey(
    label: String,
    icon: ImageVector?,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isAccent: Boolean = false,
) {
    val kb = LocalKeyboardColors.current
    val bg = if (isAccent) kb.accentKey else kb.funcKeyCap
    val shadow = if (isAccent) kb.accentKeyShadow else kb.funcKeyShadow
    val fg = if (isAccent) kb.accentText else kb.keyText

    Box(
        modifier = modifier
            .height(height.coerceAtLeast(48.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(shadow)
            .clickable(onClick = onClick)
            .padding(bottom = 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = if (label.isEmpty()) stringResource(R.string.cd_enter) else null,
                        tint = fg,
                        modifier = Modifier.size(if (label.isEmpty()) 24.dp else 18.dp),
                    )
                }
                if (label.isNotEmpty()) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RepeatPadKey(
    icon: ImageVector,
    contentDesc: String,
    height: Dp,
    onStep: () -> Unit,
    modifier: Modifier = Modifier,
    isFunction: Boolean = false,
    isSelectActive: Boolean = false,
) {
    val kb = LocalKeyboardColors.current
    var isPressed by remember { mutableStateOf(false) }
    val repeatScope = rememberCoroutineScope()
    val currentOnStep by rememberUpdatedState(onStep)

    val baseBg = when {
        isPressed -> kb.keyCapPressed
        isSelectActive -> MaterialTheme.colorScheme.primaryContainer
        isFunction -> kb.funcKeyCap
        else -> kb.keyCap
    }
    val shadow = when {
        isSelectActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        isFunction -> kb.funcKeyShadow
        else -> kb.keyShadow
    }
    val fg = if (isSelectActive) MaterialTheme.colorScheme.onPrimaryContainer else kb.keyText

    Box(
        modifier = modifier
            .height(height.coerceAtLeast(48.dp))
            .semantics {
                contentDescription = contentDesc
                onClick {
                    currentOnStep()
                    true
                }
            }
            .clip(RoundedCornerShape(10.dp))
            .background(shadow)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    currentOnStep()
                    val job = repeatScope.launch {
                        delay(340L)
                        while (true) {
                            currentOnStep()
                            delay(80L)
                        }
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                        }
                    } finally {
                        job.cancel()
                        isPressed = false
                    }
                }
            }
            .padding(bottom = if (isPressed) 0.dp else 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(baseBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardCapslock
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.example.R
import com.example.engine.CandidateItem
import com.example.engine.TypingPreferences
import com.example.ui.KeyboardLayoutMode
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
    isAiCorrecting: Boolean,
    isAiPredicting: Boolean,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onEnter: () -> Unit,
    onToggleShift: () -> Unit,
    onToggleLanguage: () -> Unit,
    onToggleT9: () -> Unit,
    onToggleSymbols: () -> Unit,
    onCandidateClick: (CandidateItem) -> Unit,
    onAiCorrectClick: () -> Unit,
    onAiPredictClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kb = LocalKeyboardColors.current
    val haptic = LocalHapticFeedback.current
    val keyHeight: Dp = (46f * prefs.keyHeightScale).dp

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
            .padding(horizontal = 5.dp, vertical = 6.dp),
    ) {
        // Row 1: Calm Pinyin composing readout (no accidental AI triggers near keys!)
        if (composingBuffer.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = composingBuffer,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                }
            }
        }

        // Row 2: Full-width clean scrollable candidate bar (room for 6–8 crisp choices!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .horizontalScroll(rememberScrollState())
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
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(3.dp))

        when (layoutMode) {
            KeyboardLayoutMode.QWERTY -> QwertyKeysSection(
                isChinese = isChinese,
                isShiftOn = isShiftOn,
                keyHeight = keyHeight,
                prefs = prefs,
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
            )

            KeyboardLayoutMode.T9 -> T9KeysSection(
                keyHeight = (keyHeight.value * 1.1f).dp,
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
                onKeyPress = {
                    tapHaptic()
                    onKeyPress(it)
                },
                onBackspace = {
                    tapHaptic()
                    onBackspace()
                },
            )
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Bottom control row with uniform crisp typography
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MechanicalKey(
                label = if (layoutMode == KeyboardLayoutMode.SYMBOLS) "返回" else "123",
                height = keyHeight,
                isFunction = true,
                textSizeSp = 13f,
                onClick = {
                    tapHaptic()
                    onToggleSymbols()
                },
                modifier = Modifier
                    .weight(1.25f)
                    .testTag("key_symbols"),
                contentDesc = stringResource(R.string.cd_switch_symbol),
            )

            MechanicalKey(
                label = if (layoutMode == KeyboardLayoutMode.T9) "26键" else "9键",
                height = keyHeight,
                isFunction = true,
                textSizeSp = 13f,
                labelColor = if (layoutMode == KeyboardLayoutMode.T9) MaterialTheme.colorScheme.primary else kb.keyText,
                onClick = {
                    tapHaptic()
                    onToggleT9()
                },
                modifier = Modifier
                    .weight(1.15f)
                    .testTag("key_layout_toggle"),
                contentDesc = stringResource(R.string.cd_switch_layout),
            )

            MechanicalKey(
                label = if (isChinese) "中/英" else "EN/中",
                height = keyHeight,
                isFunction = true,
                textSizeSp = 12.5f,
                labelColor = MaterialTheme.colorScheme.primary,
                onClick = {
                    tapHaptic()
                    onToggleLanguage()
                },
                modifier = Modifier
                    .weight(1.25f)
                    .testTag("key_lang_toggle"),
                contentDesc = stringResource(R.string.cd_switch_lang),
            )

            MechanicalKey(
                label = if (isChinese) "智键拼音" else "English",
                subIcon = Icons.Filled.SpaceBar,
                height = keyHeight,
                onClick = {
                    tapHaptic()
                    onSpace()
                },
                modifier = Modifier
                    .weight(3.05f)
                    .testTag("key_space"),
                contentDesc = stringResource(R.string.cd_space),
            )

            MechanicalKey(
                label = if (isChinese) "，" else ",",
                height = keyHeight,
                isFunction = true,
                textSizeSp = 16f,
                onClick = {
                    tapHaptic()
                    onKeyPress(if (isChinese) "，" else ",")
                },
                modifier = Modifier.weight(0.95f),
            )

            MechanicalKey(
                label = "",
                icon = Icons.AutoMirrored.Filled.KeyboardReturn,
                height = keyHeight,
                isAccent = true,
                onClick = {
                    tapHaptic()
                    onEnter()
                },
                modifier = Modifier
                    .weight(1.45f)
                    .testTag("key_enter"),
                contentDesc = stringResource(R.string.cd_enter),
            )
        }
    }
}

@Composable
private fun CandidatePill(
    item: CandidateItem,
    isTop: Boolean,
    onClick: () -> Unit,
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
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp)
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
                    fontSize = 15.sp,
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
private fun AiToolbarPill(
    label: String,
    isLoading: Boolean,
    containerColor: Color,
    contentColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    contentDesc: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = !isLoading,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
            .semantics { contentDescription = contentDesc },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 2.dp,
                    color = contentColor,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QwertyKeysSection(
    isChinese: Boolean,
    isShiftOn: Boolean,
    keyHeight: Dp,
    prefs: TypingPreferences,
    onKeyPress: (String) -> Unit,
    onToggleShift: () -> Unit,
    onBackspace: () -> Unit,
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

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEachIndexed { rowIdx, keys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (rowIdx == rows.lastIndex) {
                    MechanicalKey(
                        label = "",
                        icon = if (isShiftOn) Icons.Filled.KeyboardCapslock else Icons.Filled.KeyboardArrowUp,
                        height = keyHeight,
                        isFunction = !isShiftOn,
                        isAccent = isShiftOn,
                        onClick = onToggleShift,
                        modifier = Modifier
                            .weight(1.45f)
                            .testTag("key_shift"),
                        contentDesc = stringResource(R.string.cd_shift),
                    )
                }

                if (keys.size == 9) {
                    Spacer(modifier = Modifier.weight(0.38f))
                }

                keys.forEach { key ->
                    val display = if (isShiftOn && key[0].isLetter() && !isChinese) {
                        key.uppercase()
                    } else key
                    MechanicalKey(
                        label = display,
                        height = keyHeight,
                        showPopup = prefs.keyPopup,
                        onClick = { onKeyPress(display) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("key_$key"),
                    )
                }

                if (keys.size == 9) {
                    Spacer(modifier = Modifier.weight(0.38f))
                }

                if (rowIdx == rows.lastIndex) {
                    MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = keyHeight,
                        isFunction = true,
                        onClick = onBackspace,
                        modifier = Modifier
                            .weight(1.45f)
                            .testTag("key_backspace"),
                        contentDesc = stringResource(R.string.cd_backspace),
                    )
                }
            }
        }
    }
}

@Composable
private fun T9KeysSection(
    keyHeight: Dp,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val t9Grid = listOf(
        listOf("1" to "，。", "2" to "ABC", "3" to "DEF"),
        listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
        listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
    )

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        t9Grid.forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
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
                            .weight(1f)
                            .testTag("key_t9_$digit"),
                    )
                }
                if (rowIdx == 0) {
                    MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = keyHeight,
                        isFunction = true,
                        onClick = onBackspace,
                        modifier = Modifier
                            .weight(0.75f)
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
                        modifier = Modifier.weight(0.75f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SymbolKeysSection(
    keyHeight: Dp,
    onKeyPress: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val rows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("，", "。", "！", "？", "：", "；", "、", "“", "”", "@"),
        listOf("（", "）", "-", "_", "/", "+", "=", "*", "#"),
    )

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEachIndexed { rowIdx, keys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                keys.forEach { sym ->
                    MechanicalKey(
                        label = sym,
                        height = keyHeight,
                        textSizeSp = 15f,
                        onClick = { onKeyPress(sym) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowIdx == rows.lastIndex) {
                    MechanicalKey(
                        label = "",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        height = keyHeight,
                        isFunction = true,
                        onClick = onBackspace,
                        modifier = Modifier.weight(1.3f),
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
    labelColor: Color? = null,
    textSizeSp: Float? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    subIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    isFunction: Boolean = false,
    isAccent: Boolean = false,
    showPopup: Boolean = false,
    contentDesc: String? = null,
) {
    val kb = LocalKeyboardColors.current
    var isPressed by remember { mutableStateOf(false) }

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
    val interactionSource = remember { MutableInteractionSource() }
    val pressState by interactionSource.collectIsPressedAsState()
    val currentOnClick by rememberUpdatedState(onClick)

    Box(
        modifier = modifier
            .height(height.coerceAtLeast(44.dp))
            .semantics {
                if (contentDesc != null) contentDescription = contentDesc
            }
            .clip(RoundedCornerShape(9.dp))
            .background(shadowColor)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onTap = { currentOnClick() },
                )
            }
            .padding(bottom = if (isPressed || pressState) 0.dp else 2.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height.coerceAtLeast(44.dp))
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
                    modifier = Modifier.size(20.dp),
                )

                subText != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontSize = 10.sp,
                        ),
                        color = kb.keySubText,
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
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
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = kb.keySubText,
                        maxLines = 1,
                    )
                }

                else -> Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = (textSizeSp ?: if (label.length > 2) 12f else 18f).sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }
        }

        if (showPopup && isPressed && label.length == 1) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, -145),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 8.dp,
                ) {
                    Box(
                        modifier = Modifier.size(width = 48.dp, height = 54.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

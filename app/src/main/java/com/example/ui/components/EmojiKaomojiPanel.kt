package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.EmojiKaomojiSnapshot
import com.example.ui.theme.LocalKeyboardColors

@Composable
fun EmojiKaomojiPanel(
    snapshot: EmojiKaomojiSnapshot,
    panelHeight: Dp,
    isUpdating: Boolean,
    onInsertEmoji: (String) -> Unit,
    onInsertKaomoji: (String) -> Unit,
    onBackspace: () -> Unit,
    onCheckUpdate: () -> Unit,
    onBackToKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kb = LocalKeyboardColors.current
    val effectiveHeight = panelHeight.coerceAtLeast(180.dp)
    var showKaomoji by remember { mutableStateOf(false) }
    var emojiCatIndex by remember { mutableIntStateOf(0) }
    var kaomojiCatIndex by remember { mutableIntStateOf(0) }

    val emojiCats = snapshot.emojiCategories
    val kaomojiCats = snapshot.kaomojiCategories
    val safeEmojiIdx = emojiCatIndex.coerceIn(0, (emojiCats.size - 1).coerceAtLeast(0))
    val safeKaomojiIdx = kaomojiCatIndex.coerceIn(0, (kaomojiCats.size - 1).coerceAtLeast(0))

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(effectiveHeight)
            .padding(horizontal = 4.dp)
            .testTag("emoji_kaomoji_panel"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Header: Back | [Emoji | 颜文字] | Refresh | Backspace
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                onClick = onBackToKeyboard,
                shape = RoundedCornerShape(10.dp),
                color = kb.funcKeyCap,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("emoji_back_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回键盘",
                        tint = kb.keyText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "返回",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = kb.keyText,
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(kb.funcKeyCap)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ModeSegmentChip(
                    label = "Emoji",
                    selected = !showKaomoji,
                    onClick = { showKaomoji = false },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("emoji_tab_emoji"),
                )
                ModeSegmentChip(
                    label = "颜文字",
                    selected = showKaomoji,
                    onClick = { showKaomoji = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("emoji_tab_kaomoji"),
                )
            }

            IconButton(
                onClick = onCheckUpdate,
                enabled = !isUpdating,
                modifier = Modifier.testTag("emoji_refresh_button"),
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_update_emoji),
                        tint = kb.keyText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            IconButton(
                onClick = onBackspace,
                modifier = Modifier.testTag("emoji_backspace_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = stringResource(R.string.cd_backspace),
                    tint = kb.keyText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Category strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!showKaomoji) {
                emojiCats.forEachIndexed { idx, cat ->
                    val selected = idx == safeEmojiIdx
                    CategoryPillChip(
                        label = cat.label,
                        selected = selected,
                        onClick = { emojiCatIndex = idx },
                        modifier = Modifier.testTag("emoji_cat_${cat.slug}"),
                    )
                }
            } else {
                kaomojiCats.forEachIndexed { idx, cat ->
                    val selected = idx == safeKaomojiIdx
                    CategoryPillChip(
                        label = cat.label,
                        selected = selected,
                        onClick = { kaomojiCatIndex = idx },
                        modifier = Modifier.testTag("kaomoji_cat_${cat.slug}"),
                    )
                }
            }
        }

        // Items Grid
        if (!showKaomoji) {
            val items = emojiCats.getOrNull(safeEmojiIdx)?.items.orEmpty()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 48.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("emoji_grid"),
            ) {
                itemsIndexed(items, key = { index, glyph -> "${safeEmojiIdx}_${index}_$glyph" }) { _, glyph ->
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onInsertEmoji(glyph) }
                            .testTag("emoji_item"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = glyph,
                            fontSize = 25.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            val items = kaomojiCats.getOrNull(safeKaomojiIdx)?.items.orEmpty()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("kaomoji_grid"),
            ) {
                itemsIndexed(items, key = { index, text -> "${safeKaomojiIdx}_${index}_$text" }) { _, text ->
                    Surface(
                        onClick = { onInsertKaomoji(text) },
                        shape = RoundedCornerShape(10.dp),
                        color = kb.keyCap,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .testTag("kaomoji_item"),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = kb.keyText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Subtle footer metadata
        Text(
            text = if (isUpdating) {
                "正在同步最新 Emoji 与颜文字库..."
            } else {
                "Emoji ${snapshot.meta.emojiVersion} (${snapshot.meta.emojiCount}) · 颜文字 (${snapshot.meta.kaomojiCount}) · ${if (snapshot.meta.autoUpdateEnabled) "已开自动更新" else "手动更新"}"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = kb.keySubText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun ModeSegmentChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else LocalKeyboardColors.current.keyText

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.5.sp,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun CategoryPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kb = LocalKeyboardColors.current
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else kb.funcKeyCap
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else kb.keySubText

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else Color.Transparent,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

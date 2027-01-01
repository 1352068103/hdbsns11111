package com.example.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CorrectionLogEntity
import com.example.data.CustomPhraseEntity
import com.example.data.ImportedLexiconStore
import com.example.data.RimeIceSyncMeta
import com.example.data.RimeIceTable
import com.example.data.StarterDictPack
import com.example.engine.ImportedLexEntry
import com.example.engine.ImportedLexiconIndex
import com.example.engine.LearnedWordStat
import com.example.ui.RimeSyncState
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalKeyboardColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DictionaryScreen(
    phrases: List<CustomPhraseEntity>,
    logs: List<CorrectionLogEntity>,
    wordStats: List<LearnedWordStat> = emptyList(),
    importedLexicon: ImportedLexiconIndex = ImportedLexiconIndex.EMPTY,
    installedPacks: Set<String> = emptySet(),
    rimeIceMeta: RimeIceSyncMeta = RimeIceSyncMeta(),
    rimeSyncState: RimeSyncState = RimeSyncState.Idle,
    onAddPhrase: (shortcut: String, expansion: String, note: String) -> Unit,
    onDeletePhrase: (Long) -> Unit,
    onDeleteLog: (Long) -> Unit,
    onClearLogs: () -> Unit,
    onDeleteWordStat: (String, String) -> Unit = { _, _ -> },
    onPinWordStat: (String, String) -> Unit = { _, _ -> },
    onBoostWordStat: (String, String) -> Unit = { _, _ -> },
    onSuppressWordStat: (String, String) -> Unit = { _, _ -> },
    onClearWordStats: () -> Unit = {},
    onImportLexiconText: (rawContent: String, sourceTag: String) -> Int = { _, _ -> 0 },
    onInstallPack: (StarterDictPack) -> Int = { 0 },
    onUninstallPack: (StarterDictPack) -> Unit = {},
    onRemoveImportedEntry: (pinyin: String, word: String) -> Unit = { _, _ -> },
    onClearImportedLexicon: () -> Unit = {},
    onExportLexiconYaml: () -> String = { "" },
    onSyncRimeIce: (List<RimeIceTable>) -> Unit = {},
    onDismissRimeSync: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showPasteImportDialog by remember { mutableStateOf(false) }
    var showManualTuneDialog by remember { mutableStateOf(false) }
    var importFeedback by remember { mutableStateOf<String?>(null) }
    var lexSearchQuery by remember { mutableStateOf("") }

    val openDictFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val fileName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            } ?: "文件导入"
            val tag = fileName
                .substringBefore(".dict.yaml")
                .substringBefore(".yaml")
                .substringBefore(".yml")
                .substringBefore(".txt")
                .take(12)
                .ifBlank { "文件导入" }
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }.orEmpty()
            val added = onImportLexiconText(content, tag)
            importFeedback = if (added > 0) {
                "已从「$fileName」导入 $added 条词条，支持全拼与首字母秒出。"
            } else {
                "未在「$fileName」中解析到有效词条，支持 Rime .yaml 或 .txt 格式。"
            }
        }.onFailure {
            importFeedback = "读取文件失败：${it.localizedMessage ?: "请重试"}"
        }
    }

    val exportDictLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/yaml"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val yaml = onExportLexiconYaml()
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(yaml)
            }
            importFeedback = "已导出 ${importedLexicon.size} 条词条为 Rime .dict.yaml 格式。"
        }.onFailure {
            importFeedback = "导出失败：${it.localizedMessage ?: "请重试"}"
        }
    }

    val aiCount = remember(logs) { logs.count { it.source.contains("AI") } }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "纠错词库",
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (selectedTab == 0 && logs.isNotEmpty()) {
                    TextButton(onClick = onClearLogs) {
                        Text("清空记录")
                    }
                } else if (selectedTab == 2 && wordStats.isNotEmpty()) {
                    TextButton(onClick = onClearWordStats) {
                        Text("清空词频")
                    }
                } else if (selectedTab == 3 && importedLexicon.size > 0) {
                    TextButton(
                        onClick = {
                            onClearImportedLexicon()
                            importFeedback = "已清空本地扩展词库。"
                        },
                    ) {
                        Text("清空扩展库")
                    }
                }
            }

            // Metrics strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatCard(
                    title = "拦截错别字",
                    value = logs.size.toString(),
                    icon = Icons.Filled.Speed,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    title = "AI 纠错",
                    value = aiCount.toString(),
                    icon = Icons.Filled.AutoAwesome,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    title = "扩展词条",
                    value = importedLexicon.size.toString(),
                    icon = Icons.AutoMirrored.Filled.LibraryBooks,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f),
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 4),
                    modifier = Modifier.testTag("tab_correction_logs"),
                ) {
                    Text("纠错", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 4),
                    modifier = Modifier.testTag("tab_custom_phrases"),
                ) {
                    Text("短语", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                SegmentedButton(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 4),
                    modifier = Modifier.testTag("tab_word_freq"),
                ) {
                    Text("词频", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                SegmentedButton(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    shape = SegmentedButtonDefaults.itemShape(index = 3, count = 4),
                    modifier = Modifier.testTag("tab_imported_lex"),
                ) {
                    Text("扩展库", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }

            when (selectedTab) {
                0 -> {
                    if (logs.isEmpty()) {
                        EmptyDictState(
                            icon = Icons.Filled.History,
                            title = "还没有纠错记录",
                            subtitle = "去「打字」页试试故意打错 jintain 或使用 AI 纠错，每次修正都会自动记录在这里。",
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 84.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(logs, key = { it.id }) { log ->
                                CorrectionLogRow(log = log, onDelete = { onDeleteLog(log.id) })
                            }
                        }
                    }
                }

                1 -> {
                    if (phrases.isEmpty()) {
                        EmptyDictState(
                            icon = Icons.Filled.BookmarkAdd,
                            title = "还没有自定义短语",
                            subtitle = "点右下角 + 号添加缩写，例如输入 dz 自动展开为常用地址，在系统键盘中同样生效。",
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 84.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(phrases, key = { it.id }) { phrase ->
                                CustomPhraseRow(phrase = phrase, onDelete = { onDeletePhrase(phrase.id) })
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            UserDbTuneBannerCard(
                                statsCount = wordStats.size,
                                suppressedCount = wordStats.count { it.isSuppressed },
                                onManualTuneClick = { showManualTuneDialog = true },
                            )
                        }
                        if (wordStats.isEmpty()) {
                            item {
                                EmptyDictState(
                                    icon = Icons.Filled.Speed,
                                    title = "还没有个人词频记忆",
                                    subtitle = "选过 2 次自动置顶、分步组词自动造词；也可长按任意候选词或点上方「手动调教」直接置顶或屏蔽。",
                                )
                            }
                        } else {
                            items(wordStats, key = { "${it.pinyinKey}_${it.word}" }) { stat ->
                                WordStatRow(
                                    stat = stat,
                                    onPin = { onPinWordStat(stat.pinyinKey, stat.word) },
                                    onBoost = { onBoostWordStat(stat.pinyinKey, stat.word) },
                                    onSuppress = { onSuppressWordStat(stat.pinyinKey, stat.word) },
                                    onDelete = { onDeleteWordStat(stat.pinyinKey, stat.word) },
                                )
                            }
                        }
                    }
                }

                else -> {
                    val filteredEntries = remember(importedLexicon, lexSearchQuery) {
                        val q = lexSearchQuery.trim().lowercase()
                        val list = if (q.isEmpty()) {
                            importedLexicon.entries
                        } else {
                            importedLexicon.entries.filter {
                                it.word.contains(q, ignoreCase = true) ||
                                    it.pinyin.contains(q) ||
                                    it.initials.contains(q) ||
                                    it.sourceTag.contains(q, ignoreCase = true)
                            }
                        }
                        list.take(150)
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item {
                            RimeIceOfficialCard(
                                meta = rimeIceMeta,
                                syncState = rimeSyncState,
                                onSyncClick = onSyncRimeIce,
                                onDismissStatus = onDismissRimeSync,
                            )
                        }

                        item {
                            ImportedLexActionsCard(
                                entryCount = importedLexicon.size,
                                feedback = importFeedback,
                                onPickFile = {
                                    openDictFileLauncher.launch(
                                        arrayOf("text/*", "application/x-yaml", "application/yaml", "*/*"),
                                    )
                                },
                                onPasteClick = { showPasteImportDialog = true },
                                onExportYaml = {
                                    exportDictLauncher.launch("zhijian_personal.dict.yaml")
                                },
                            )
                        }

                        item {
                            Text(
                                text = "开源底座 & 场景专词包",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }

                        items(ImportedLexiconStore.starterPacks, key = { it.id }) { pack ->
                            val isInstalled = pack.id in installedPacks
                            StarterPackRow(
                                pack = pack,
                                isInstalled = isInstalled,
                                onToggle = {
                                    if (isInstalled) {
                                        onUninstallPack(pack)
                                        importFeedback = "已卸载「${pack.title}」。"
                                    } else {
                                        val count = onInstallPack(pack)
                                        importFeedback = "已挂载「${pack.title}」（$count 条），打全拼或首字母即可秒出。"
                                    }
                                },
                            )
                        }

                        if (importedLexicon.size > 0) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "已生效词条（共 ${importedLexicon.size} 条，展示前 150 条）",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedTextField(
                                        value = lexSearchQuery,
                                        onValueChange = { lexSearchQuery = it },
                                        placeholder = { Text("搜汉字、全拼、首字母缩写或来源标签") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Search, contentDescription = null)
                                        },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("imported_search_input"),
                                    )
                                }
                            }

                            items(filteredEntries, key = { "${it.pinyin}_${it.word}" }) { entry ->
                                ImportedEntryRow(
                                    entry = entry,
                                    onDelete = { onRemoveImportedEntry(entry.pinyin, entry.word) },
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_phrase_fab"),
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.action_add_phrase),
            )
        }
    }

    if (showAddDialog) {
        AddPhraseDialog(
            onDismiss = { showAddDialog = false },
            onSave = { sc, ex, note ->
                onAddPhrase(sc, ex, note)
                selectedTab = 1
                showAddDialog = false
            },
        )
    }

    if (showPasteImportDialog) {
        PasteImportDialog(
            onDismiss = { showPasteImportDialog = false },
            onConfirm = { raw, tag ->
                val count = onImportLexiconText(raw, tag)
                importFeedback = if (count > 0) {
                    "已导入 $count 条词条到「$tag」，支持全拼与首字母秒出。"
                } else {
                    "未识别到有效词条，请检查每行格式。"
                }
                showPasteImportDialog = false
            },
        )
    }

    if (showManualTuneDialog) {
        ManualTuneDialog(
            onDismiss = { showManualTuneDialog = false },
            onConfirm = { py, word, suppress ->
                if (suppress) {
                    onSuppressWordStat(py, word)
                } else {
                    onPinWordStat(py, word)
                }
                showManualTuneDialog = false
            },
        )
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMono),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CorrectionLogRow(
    log: CorrectionLogEntity,
    onDelete: () -> Unit,
) {
    val kb = LocalKeyboardColors.current
    val timeText = remember(log.timestamp) {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(log.timestamp))
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (log.source.contains("AI")) MaterialTheme.colorScheme.primaryContainer
                                else kb.fixBadgeBg,
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = log.source,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (log.source.contains("AI")) MaterialTheme.colorScheme.onPrimaryContainer
                            else kb.fixBadgeText,
                        )
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = log.originalInput,
                    style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.LineThrough),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "→ ${log.correctedText}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (log.reason.isNotBlank()) {
                    Text(
                        text = log.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_history),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CustomPhraseRow(
    phrase: CustomPhraseEntity,
    onDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = phrase.shortcut,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = phrase.expansion,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (phrase.note.isNotBlank()) {
                    Text(
                        text = phrase.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_phrase),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UserDbTuneBannerCard(
    statsCount: Int,
    suppressedCount: Int,
    onManualTuneClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), MaterialTheme.shapes.medium),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "本地 UserDB 词库调教",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "共 $statsCount 条记忆（含 $suppressedCount 条屏蔽）· 打字时长按候选词可直接置顶或屏蔽",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = onManualTuneClick,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("add_tune_word_button"),
            ) {
                Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("手动调教", maxLines = 1)
            }
        }
    }
}

@Composable
private fun WordStatRow(
    stat: LearnedWordStat,
    onPin: () -> Unit,
    onBoost: () -> Unit,
    onSuppress: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (stat.isSuppressed) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.primaryContainer,
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stat.pinyinKey,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = if (stat.isSuppressed) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stat.word,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (stat.isSuppressed) TextDecoration.LineThrough else TextDecoration.None,
                        ),
                        color = if (stat.isSuppressed) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    if (stat.isSuppressed) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "已屏蔽",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    } else if (stat.count >= 2) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.tertiaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "首选置顶",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                    if (stat.isBuzzword) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "热词",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
                Text(
                    text = if (stat.isSuppressed) "该词已被屏蔽，不再出现在候选栏" else "本地权重 ${stat.count} 次",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (stat.isSuppressed) {
                IconButton(onClick = onBoost) {
                    Icon(
                        imageVector = Icons.Filled.Restore,
                        contentDescription = "恢复并提高权重",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = onPin) {
                    Icon(
                        imageVector = Icons.Filled.VerticalAlignTop,
                        contentDescription = "设为首选置顶",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onSuppress) {
                    Icon(
                        imageVector = Icons.Filled.Block,
                        contentDescription = "屏蔽该词",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "删除词频记录",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ManualTuneDialog(
    onDismiss: () -> Unit,
    onConfirm: (pinyinKey: String, word: String, suppress: Boolean) -> Unit,
) {
    var pinyinKey by remember { mutableStateOf("") }
    var word by remember { mutableStateOf("") }
    var suppressMode by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动调教本地词库") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pinyinKey,
                    onValueChange = { pinyinKey = it.filter { c -> c.isLetter() }.lowercase() },
                    label = { Text("拼音/简拼编码（如 linyuan 或 zx）") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tune_pinyin_input"),
                )
                OutlinedTextField(
                    value = word,
                    onValueChange = { word = it.trim() },
                    label = { Text("目标词条（如 林渊 或 真香）") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tune_word_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !suppressMode,
                        onClick = { suppressMode = false },
                        label = { Text("设为首选置顶") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tune_mode_pin"),
                    )
                    FilterChip(
                        selected = suppressMode,
                        onClick = { suppressMode = true },
                        label = { Text("屏蔽该候选词") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tune_mode_suppress"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pinyinKey, word, suppressMode) },
                enabled = pinyinKey.isNotBlank() && word.isNotBlank(),
                modifier = Modifier.testTag("save_tune_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun EmptyDictState(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(48.dp),
        )
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AddPhraseDialog(
    onDismiss: () -> Unit,
    onSave: (shortcut: String, expansion: String, note: String) -> Unit,
) {
    var shortcut by remember { mutableStateOf("") }
    var expansion by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增自定义短语") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = shortcut,
                    onValueChange = { shortcut = it.filter { c -> c.isLetterOrDigit() }.lowercase() },
                    label = { Text("触发缩写（如 dz / yx）") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phrase_shortcut_input"),
                )
                OutlinedTextField(
                    value = expansion,
                    onValueChange = { expansion = it },
                    label = { Text("展开内容") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phrase_expansion_input"),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(shortcut, expansion, note) },
                enabled = shortcut.isNotBlank() && expansion.isNotBlank(),
                modifier = Modifier.testTag("save_phrase_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ImportedLexActionsCard(
    entryCount: Int,
    feedback: String?,
    onPickFile: () -> Unit,
    onPasteClick: () -> Unit,
    onExportYaml: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "挂载 Rime (.dict.yaml) / 私人专属词表 (.txt)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "支持雾凇拼音/白霜格式（词\t拼音\t权重）、缩写映射（xy=萧炎）及纯汉字词表，导入后打全拼或首字母秒出，并同步到系统键盘。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onPickFile,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("file_import_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("选文件", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onPasteClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("paste_import_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("粘贴导入", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportYaml,
                    enabled = entryCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("export_yaml_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("导出", maxLines = 1)
                }
            }
            if (!feedback.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = feedback,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StarterPackRow(
    pack: StarterDictPack,
    isInstalled: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (isInstalled) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "已挂载",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = pack.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isInstalled) {
                OutlinedButton(
                    onClick = onToggle,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("pack_toggle_${pack.id}"),
                ) {
                    Text("已挂载", maxLines = 1)
                }
            } else {
                FilledTonalButton(
                    onClick = onToggle,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("pack_toggle_${pack.id}"),
                ) {
                    Text("一键挂载", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ImportedEntryRow(
    entry: ImportedLexEntry,
    onDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = entry.initials.ifEmpty { entry.pinyin },
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.word,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = entry.sourceTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
                Text(
                    text = "全拼 ${entry.pinyin} · 权重 ${entry.weight}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "删除扩展词条",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PasteImportDialog(
    onDismiss: () -> Unit,
    onConfirm: (rawContent: String, sourceTag: String) -> Unit,
) {
    var sourceTag by remember { mutableStateOf("专属词库") }
    var rawText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴导入 Rime / TXT 词库") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "每行一条，兼容以下格式：\n• 雾凇格式：萧炎\\txiao yan\\t1000\n• 缩写映射：xy=萧炎 或 dz\\t常用地址\n• 纯汉字词表：剑气纵横（自动标音）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = sourceTag,
                    onValueChange = { sourceTag = it },
                    label = { Text("词库分组标签") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("粘贴词条内容") },
                    placeholder = { Text("例如：\n林渊\tlin yuan\t1200\nyw=没问题，我马上看下") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("paste_import_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(rawText, sourceTag.trim().ifBlank { "专属词库" }) },
                enabled = rawText.isNotBlank(),
                modifier = Modifier.testTag("confirm_paste_import_button"),
            ) {
                Text("解析并挂载")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RimeIceOfficialCard(
    meta: RimeIceSyncMeta,
    syncState: RimeSyncState,
    onSyncClick: (List<RimeIceTable>) -> Unit,
    onDismissStatus: () -> Unit,
) {
    var selectedTables by remember {
        mutableStateOf(
            RimeIceTable.entries
                .filter { it.defaultSelected }
                .map { it.id }
                .toSet(),
        )
    }
    val isSyncing = syncState is RimeSyncState.Syncing
    val lastTimeText = remember(meta.lastSyncedAt) {
        if (meta.lastSyncedAt > 0L) {
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(meta.lastSyncedAt))
        } else null
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "雾凇拼音官方词库直连 (iDvel/rime-ice)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (lastTimeText != null) {
                            "上次同步 $lastTimeText · ${meta.lastEntryCount} 词（${meta.lastMirror}）"
                        } else {
                            "在线拉取 8105 字表 + base 核心高频词库，自动适配全拼、简拼与系统键盘"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RimeIceTable.entries.forEach { table ->
                    val checked = table.id in selectedTables
                    FilterChip(
                        selected = checked,
                        enabled = !isSyncing,
                        onClick = {
                            selectedTables = if (checked && selectedTables.size > 1) {
                                selectedTables - table.id
                            } else {
                                selectedTables + table.id
                            }
                        },
                        label = { Text(table.title, maxLines = 1) },
                        modifier = Modifier.testTag("rime_table_chip_${table.id}"),
                    )
                }
            }

            if (syncState is RimeSyncState.Syncing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = {
                            if (syncState.totalSteps > 0) {
                                (syncState.currentStep.toFloat() / syncState.totalSteps.toFloat()).coerceIn(0.08f, 1f)
                            } else 0.2f
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = syncState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else if (syncState is RimeSyncState.Success) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "同步成功：已挂载 ${syncState.summary.totalImportedEntries} 条雾凇词条（${syncState.summary.usedMirror}）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissStatus) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭提示",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            } else if (syncState is RimeSyncState.Error) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = syncState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissStatus) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭提示",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val chosen = RimeIceTable.entries.filter { it.id in selectedTables }
                    onSyncClick(chosen)
                },
                enabled = !isSyncing && selectedTables.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("sync_rime_ice_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isSyncing) "正在同步雾凇拼音词库..." else "一键在线同步雾凇拼音 (rime-ice)",
                    maxLines = 1,
                )
            }
        }
    }
}



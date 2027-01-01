package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CharacterShortcut
import com.example.data.NovelWorkspaceState
import com.example.data.PunctuationShortcut
import com.example.ui.theme.JetBrainsMono

@Composable
fun NovelScreen(
    workspace: NovelWorkspaceState,
    onUpdateChapter: (title: String?, body: String?) -> Unit,
    onSelectChapter: (String) -> Unit,
    onCreateChapter: (String) -> Unit,
    onDeleteChapter: (String) -> Unit,
    onUpsertCharacter: (id: String?, label: String, name: String) -> Unit,
    onDeleteCharacter: (String) -> Unit,
    onAddPunctuation: (label: String, insertText: String, cursorBack: Int) -> Unit,
    onDeletePunctuation: (String) -> Unit,
    onResetPunctuations: () -> Unit,
    onOpenAiChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activeChapter = workspace.activeChapter
    val bodyFocusRequester = remember { FocusRequester() }
    val canvasInteractionSource = remember { MutableInteractionSource() }

    var titleValue by remember(activeChapter.id) {
        mutableStateOf(
            TextFieldValue(
                text = activeChapter.title,
                selection = TextRange(activeChapter.title.length),
            ),
        )
    }

    var bodyValue by remember(activeChapter.id) {
        mutableStateOf(
            TextFieldValue(
                text = activeChapter.body,
                selection = TextRange(activeChapter.body.length),
            ),
        )
    }

    // Keep editor in sync ONLY when chapter switches, resets, or external text is appended (e.g., AI Chat)
    LaunchedEffect(activeChapter.id, workspace.syncVersion) {
        if (activeChapter.title != titleValue.text) {
            titleValue = TextFieldValue(
                text = activeChapter.title,
                selection = TextRange(activeChapter.title.length),
            )
        }
        if (activeChapter.body != bodyValue.text) {
            bodyValue = TextFieldValue(
                text = activeChapter.body,
                selection = TextRange(activeChapter.body.length),
            )
        }
    }

    var showChapterMenu by remember { mutableStateOf(false) }
    var showCharacterDialog by remember { mutableStateOf(false) }
    var editingCharacterId by remember { mutableStateOf<String?>(null) }
    var showPunctuationDialog by remember { mutableStateOf(false) }

    val wordCount = remember(bodyValue.text) {
        bodyValue.text.count { !it.isWhitespace() }
    }

    fun insertAtCursor(snippet: String, cursorBack: Int = 0) {
        val text = bodyValue.text
        val start = bodyValue.selection.min.coerceIn(0, text.length)
        val end = bodyValue.selection.max.coerceIn(start, text.length)
        val nextText = text.replaceRange(start, end, snippet)
        val cursorPos = (start + snippet.length - cursorBack).coerceIn(0, nextText.length)
        bodyValue = TextFieldValue(text = nextText, selection = TextRange(cursorPos))
        onUpdateChapter(null, nextText)
        runCatching { bodyFocusRequester.requestFocus() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        // Top studio header: chapter switcher, live word count, copy & jump to AI chat
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f, fill = false)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .clickable { showChapterMenu = true }
                            .testTag("novel_chapter_menu"),
                    ) {
                        Text(
                            text = "${activeChapter.title} ▾",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = showChapterMenu,
                        onDismissRequest = { showChapterMenu = false },
                    ) {
                        workspace.chapters.forEach { ch ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${ch.title}（${ch.body.count { !it.isWhitespace() }}字）",
                                        fontWeight = if (ch.id == activeChapter.id) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    showChapterMenu = false
                                    onSelectChapter(ch.id)
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("＋ 新建章节") },
                            onClick = {
                                showChapterMenu = false
                                onCreateChapter("")
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (workspace.chapters.size > 1) "删除当前章" else "清空当前章",
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                showChapterMenu = false
                                onDeleteChapter(activeChapter.id)
                            },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "$wordCount 字",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onOpenAiChat,
                    modifier = Modifier.testTag("novel_open_chat_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "打开 AI 对话找灵感",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }

                IconButton(
                    onClick = {
                        val full = buildString {
                            if (titleValue.text.isNotBlank()) appendLine(titleValue.text)
                            append(bodyValue.text)
                        }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("novel_chapter", full))
                        Toast.makeText(context, "已复制本章（$wordCount 字）", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("novel_copy_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "复制章节",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Chapter title editor
        BasicTextField(
            value = titleValue,
            onValueChange = { next ->
                val textChanged = next.text != titleValue.text
                titleValue = next
                if (textChanged) {
                    onUpdateChapter(next.text, null)
                }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    if (titleValue.text.isEmpty()) {
                        Text(
                            text = "章节标题",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                    inner()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("novel_title_input"),
        )

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        // Main spacious novel writing canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clickable(
                    interactionSource = canvasInteractionSource,
                    indication = null,
                ) {
                    runCatching { bodyFocusRequester.requestFocus() }
                }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            BasicTextField(
                value = bodyValue,
                onValueChange = { next ->
                    val textChanged = next.text != bodyValue.text
                    bodyValue = next
                    if (textChanged) {
                        onUpdateChapter(null, next.text)
                    }
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onBackground,
                    lineHeight = 28.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (bodyValue.text.isEmpty()) {
                            Text(
                                text = "开始码字… 点击下方主角名或标点即可插入到光标处。",
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp)
                    .focusRequester(bodyFocusRequester)
                    .testTag("novel_body_input"),
            )
        }

        // Docked writer shortcut bar: Character Name Shortcuts + Quick Punctuation
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Row 1: Character / Protagonist Name Shortcuts
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "角色",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                    workspace.characterShortcuts.forEach { character ->
                        val configured = character.name.isNotBlank()
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (configured) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    if (configured) {
                                        insertAtCursor(character.name)
                                    } else {
                                        editingCharacterId = character.id
                                        showCharacterDialog = true
                                    }
                                }
                                .testTag("novel_char_chip_${character.id}"),
                        ) {
                            Text(
                                text = if (configured) "${character.label}·${character.name}" else "${character.label}(点击编辑)",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (configured) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .clickable {
                                editingCharacterId = null
                                showCharacterDialog = true
                            }
                            .testTag("novel_edit_characters_button"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonAdd,
                                contentDescription = "编辑主角名快捷键",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "编辑主角名",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Row 2: Quick Punctuation Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "标点",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 2.dp),
                    )
                    workspace.quickPunctuations.forEach { punc ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                .clickable { insertAtCursor(punc.insertText, punc.cursorBack) }
                                .testTag("novel_punc_${punc.id}"),
                        ) {
                            Text(
                                text = punc.label,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .clickable { showPunctuationDialog = true }
                            .testTag("novel_edit_punctuations_button"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "编辑快捷标点",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "编辑标点",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCharacterDialog) {
        CharacterShortcutsDialog(
            characters = workspace.characterShortcuts,
            initialEditId = editingCharacterId,
            onUpsert = onUpsertCharacter,
            onDelete = onDeleteCharacter,
            onDismiss = {
                showCharacterDialog = false
                editingCharacterId = null
            },
        )
    }

    if (showPunctuationDialog) {
        PunctuationShortcutsDialog(
            punctuations = workspace.quickPunctuations,
            onAdd = onAddPunctuation,
            onDelete = onDeletePunctuation,
            onReset = onResetPunctuations,
            onDismiss = { showPunctuationDialog = false },
        )
    }
}

@Composable
private fun CharacterShortcutsDialog(
    characters: List<CharacterShortcut>,
    initialEditId: String?,
    onUpsert: (id: String?, label: String, name: String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = remember(initialEditId, characters) {
        characters.firstOrNull { it.id == initialEditId }
    }
    var editId by remember(initialEditId) { mutableStateOf(initial?.id) }
    var labelInput by remember(initialEditId) { mutableStateOf(initial?.label.orEmpty()) }
    var nameInput by remember(initialEditId) { mutableStateOf(initial?.name.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑主角名快捷键") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (characters.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(characters, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (editId == item.id) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (item.name.isNotBlank()) "${item.label} → ${item.name}" else "${item.label}（未设名字）",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    IconButton(
                                        onClick = {
                                            editId = item.id
                                            labelInput = item.label
                                            nameInput = item.name
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = "编辑",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (editId == item.id) {
                                                editId = null
                                                labelInput = ""
                                                nameInput = ""
                                            }
                                            onDelete(item.id)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "删除",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }

                Text(
                    text = if (editId != null) "修改当前角色快捷键" else "新增角色快捷键",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                )
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    label = { Text("快捷标签（如：主角 / 反派）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("点击插入的名字（如：林渊）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (labelInput.isNotBlank() || nameInput.isNotBlank()) {
                                onUpsert(editId, labelInput, nameInput)
                                editId = null
                                labelInput = ""
                                nameInput = ""
                            }
                        },
                        enabled = labelInput.isNotBlank() || nameInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (editId != null) "保存修改" else "添加")
                    }
                    if (editId != null) {
                        TextButton(
                            onClick = {
                                editId = null
                                labelInput = ""
                                nameInput = ""
                            },
                        ) {
                            Text("改为新增")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
    )
}

@Composable
private fun PunctuationShortcutsDialog(
    punctuations: List<PunctuationShortcut>,
    onAdd: (label: String, insertText: String, cursorBack: Int) -> Unit,
    onDelete: (String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var symbolInput by remember { mutableStateOf("") }
    var labelInput by remember { mutableStateOf("") }
    var placeCursorInside by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑快捷标点符号") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(punctuations, key = { it.id }) { p ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (p.cursorBack > 0) "${p.label}（光标居中）" else p.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onDelete(p.id) }) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "删除标点",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = symbolInput,
                    onValueChange = { symbolInput = it },
                    label = { Text("要插入的符号（如：【】 / ()）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    label = { Text("按钮显示名（可选，默认同符号）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { placeCursorInside = !placeCursorInside },
                ) {
                    Checkbox(
                        checked = placeCursorInside,
                        onCheckedChange = { placeCursorInside = it },
                    )
                    Text(
                        text = "成对符号：插入后光标放到中间",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (symbolInput.isNotEmpty()) {
                                val back = if (placeCursorInside && symbolInput.length >= 2) symbolInput.length / 2 else 0
                                onAdd(labelInput.ifBlank { symbolInput }, symbolInput, back)
                                symbolInput = ""
                                labelInput = ""
                                placeCursorInside = false
                            }
                        },
                        enabled = symbolInput.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("添加标点")
                    }
                    TextButton(onClick = onReset) {
                        Text("恢复默认")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
    )
}

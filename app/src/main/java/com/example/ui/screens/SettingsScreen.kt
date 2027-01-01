package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AiProvider
import com.example.data.EmojiKaomojiMeta
import com.example.engine.TypingPreferences
import com.example.ui.EmojiSyncState
import com.example.ui.ModelFetchState
import com.example.ui.components.ModelPickerDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.ThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    aiProvider: AiProvider,
    savedKeyGroups: Set<String>,
    customModels: Map<String, String>,
    modelFetchState: ModelFetchState,
    prefs: TypingPreferences,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAiProviderChange: (AiProvider) -> Unit,
    onSaveApiKey: (AiProvider, String) -> Boolean,
    onClearApiKey: (AiProvider) -> Unit,
    onFetchModels: (AiProvider, String) -> Unit,
    onSelectCustomModel: (AiProvider, String) -> Unit,
    onResetCustomModel: (AiProvider) -> Unit,
    onDismissModelFetch: () -> Unit,
    onOpenSetup: () -> Unit,
    onUpdatePrefs: ((TypingPreferences) -> TypingPreferences) -> Unit,
    emojiMeta: EmojiKaomojiMeta = EmojiKaomojiMeta(),
    emojiSyncState: EmojiSyncState = EmojiSyncState.Idle,
    onToggleEmojiAutoUpdate: (Boolean) -> Unit = {},
    onSyncEmojiKaomoji: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val currentKeySaved = aiProvider.keyGroup in savedKeyGroups
    val currentCustomModel = customModels[aiProvider.name]
    var keyDraft by remember(aiProvider.keyGroup) { mutableStateOf("") }
    var showKey by remember(aiProvider.keyGroup) { mutableStateOf(false) }
    var keyFeedback by remember(aiProvider.keyGroup) { mutableStateOf<String?>(null) }
    var keyFeedbackIsError by remember(aiProvider.keyGroup) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "偏好设置",
            style = MaterialTheme.typography.headlineMedium,
        )

        // Entry card to enable & test the system keyboard
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), MaterialTheme.shapes.large)
                .clickable(onClick = onOpenSetup)
                .testTag("open_setup_card"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Keyboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "启用系统键盘与测试",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "在系统设置中开启智键输入法并实测打字",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "进入启用键盘页",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // AI Provider Switcher (Domestic models direct-connect, user-entered API keys)
        SettingsSectionCard(title = "AI 模型引擎（国内直连）", icon = Icons.Filled.AutoAwesome) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "当前模型密钥状态",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (currentKeySaved) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.secondaryContainer,
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = if (currentKeySaved) "已保存 ✓" else "未配置密钥",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (currentKeySaved) MaterialTheme.colorScheme.onTertiaryContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProvider.entries.forEach { provider ->
                    val selected = aiProvider == provider
                    val hasKey = provider.keyGroup in savedKeyGroups
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable { onAiProviderChange(provider) }
                            .testTag("ai_provider_${provider.name.lowercase()}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = provider.displayName,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                    val customModel = customModels[provider.name]
                                    val effectiveModel = customModel ?: provider.modelName
                                    Text(
                                        text = effectiveModel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = if (customModel != null) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = provider.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (hasKey) {
                                        Text(
                                            text = "· 已填Key",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "已选中",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Per-provider API Key input (stored encrypted on device via Android Keystore)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${aiProvider.displayName} API Key",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                }

                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = {
                        keyDraft = it
                        keyFeedback = null
                    },
                    placeholder = {
                        Text(
                            text = if (currentKeySaved) "已保存密钥，输入新 Key 可覆盖" else aiProvider.keyHint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showKey = !showKey },
                            modifier = Modifier.testTag("toggle_api_key_visibility"),
                        ) {
                            Icon(
                                imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showKey) "隐藏密钥" else "显示密钥",
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val trimmed = keyDraft.trim()
                            if (trimmed.isEmpty()) {
                                keyFeedback = "请先粘贴或输入 API Key"
                                keyFeedbackIsError = true
                            } else {
                                val ok = onSaveApiKey(aiProvider, trimmed)
                                if (ok) {
                                    keyDraft = ""
                                    keyFeedback = "已加密保存到本机，现在可以直接使用 AI 纠错/联想"
                                    keyFeedbackIsError = false
                                } else {
                                    keyFeedback = "本机安全存储初始化失败，请重试"
                                    keyFeedbackIsError = true
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_api_key_button"),
                    ) {
                        Text("保存密钥")
                    }

                    if (currentKeySaved) {
                        OutlinedButton(
                            onClick = {
                                onClearApiKey(aiProvider)
                                keyDraft = ""
                                keyFeedback = "已清除当前模型密钥"
                                keyFeedbackIsError = false
                            },
                            modifier = Modifier.testTag("clear_api_key_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text("清除")
                        }
                    }
                }

                if (!keyFeedback.isNullOrBlank()) {
                    Text(
                        text = keyFeedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (keyFeedbackIsError) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.tertiary,
                    )
                }

                // Live model list fetcher & custom model override
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val isFetching = modelFetchState is ModelFetchState.Loading
                    OutlinedButton(
                        onClick = { onFetchModels(aiProvider, keyDraft) },
                        enabled = !isFetching,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("fetch_models_button"),
                    ) {
                        if (isFetching) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("正在拉取模型…")
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("拉取可用模型")
                        }
                    }

                    if (currentCustomModel != null) {
                        TextButton(
                            onClick = { onResetCustomModel(aiProvider) },
                            modifier = Modifier.testTag("reset_model_button"),
                        ) {
                            Text("恢复默认")
                        }
                    }
                }

                if (modelFetchState is ModelFetchState.Error && modelFetchState.provider == aiProvider) {
                    Text(
                        text = modelFetchState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (modelFetchState is ModelFetchState.Success) {
                ModelPickerDialog(
                    provider = modelFetchState.provider,
                    models = modelFetchState.models,
                    activeModel = customModels[modelFetchState.provider.name] ?: modelFetchState.provider.modelName,
                    onSelectModel = { modelId -> onSelectCustomModel(modelFetchState.provider, modelId) },
                    onDismiss = onDismissModelFetch,
                )
            }

            Text(
                text = "安装包不内置任何默认 Key（也不含 Gemini 默认密钥）。密钥仅使用系统 Keystore 加密保存在本机，随时可替换或清除；平时拼音打字、选词和防误触完全离线可用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Theme selector
        SettingsSectionCard(title = "键盘外观", icon = Icons.Filled.Palette) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = ThemeMode.entries.size),
                        modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}"),
                    ) {
                        Text(mode.label, maxLines = 1)
                    }
                }
            }
        }

        // Anti-typo engine toggles
        SettingsSectionCard(title = "防误触与纠错引擎", icon = Icons.Filled.Tune) {
            SettingToggleRow(
                title = "邻键手滑防误触",
                subtitle = "自动纠正颠倒、漏键、双敲及邻键误触（如 jintain、nihsp）",
                checked = prefs.neighborTypoFix,
                testTag = "toggle_neighbor_fix",
                onCheckedChange = { checked -> onUpdatePrefs { it.copy(neighborTypoFix = checked) } },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "模糊音容错",
                subtitle = "兼容 zh/z、ch/c、sh/s、ing/in、eng/en、l/n",
                checked = prefs.fuzzyPinyin,
                testTag = "toggle_fuzzy_pinyin",
                onCheckedChange = { checked -> onUpdatePrefs { it.copy(fuzzyPinyin = checked) } },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "英文自动加空格",
                subtitle = "选择英文候选词后自动补一个空格，连续输入更顺滑",
                checked = prefs.smartSpace,
                testTag = "toggle_smart_space",
                onCheckedChange = { checked -> onUpdatePrefs { it.copy(smartSpace = checked) } },
            )
        }

        // Emoji & Kaomoji auto-update card
        SettingsSectionCard(title = "Emoji 与颜文字（自动更新）", icon = Icons.Filled.SentimentSatisfiedAlt) {
            val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
            val lastUpdatedLabel = if (emojiMeta.lastUpdatedAt > 0L) {
                dateFmt.format(Date(emojiMeta.lastUpdatedAt))
            } else {
                "使用安装包内置最新快照"
            }
            Text(
                text = "当前已就绪：Emoji ${emojiMeta.emojiVersion}（${emojiMeta.emojiCount} 个）· 颜文字 ${emojiMeta.kaomojiCount} 个\n上次更新：$lastUpdatedLabel（来源：${emojiMeta.lastMirror}）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "每周自动更新最新表情与颜文字",
                subtitle = "开启后打开应用时在后台静默检查最新 Unicode Emoji 与颜文字库，断网不受影响",
                checked = emojiMeta.autoUpdateEnabled,
                testTag = "toggle_emoji_auto_update",
                onCheckedChange = onToggleEmojiAutoUpdate,
            )
            val isEmojiSyncing = emojiSyncState is EmojiSyncState.Syncing
            OutlinedButton(
                onClick = onSyncEmojiKaomoji,
                enabled = !isEmojiSyncing,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_emoji_button"),
            ) {
                if (isEmojiSyncing) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text((emojiSyncState as EmojiSyncState.Syncing).statusText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("立即检查更新")
                }
            }
            when (emojiSyncState) {
                is EmojiSyncState.Success -> Text(
                    text = "更新完成：Emoji ${emojiSyncState.result.emojiVersion}（${emojiSyncState.result.emojiCount} 个），颜文字 ${emojiSyncState.result.kaomojiCount} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                is EmojiSyncState.Error -> Text(
                    text = emojiSyncState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> Unit
            }
        }

        // Tactile feel
        SettingsSectionCard(title = "按键手感与大小", icon = Icons.Filled.TouchApp) {
            val scalePct = (prefs.keyHeightScale * 100).roundToInt()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("按键高度", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "$scalePct% · ${
                        when {
                            prefs.keyHeightScale < 0.95f -> "紧凑"
                            prefs.keyHeightScale >= 1.20f -> "超大防误触"
                            prefs.keyHeightScale > 1.06f -> "大键舒适"
                            else -> "标准比例"
                        }
                    }",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = prefs.keyHeightScale,
                onValueChange = { value -> onUpdatePrefs { it.copy(keyHeightScale = value) } },
                valueRange = 0.85f..1.30f,
                modifier = Modifier.testTag("key_height_slider"),
            )
            Text(
                text = "按键宽度",
                style = MaterialTheme.typography.titleSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("窄一些", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = "${(prefs.keyWidthScale * 100).roundToInt()}% · 字母键横向加宽",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text("更宽", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(
                value = prefs.keyWidthScale,
                onValueChange = { value -> onUpdatePrefs { it.copy(keyWidthScale = value) } },
                valueRange = 0.90f..1.30f,
                modifier = Modifier.testTag("key_width_slider"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("按键间距", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${(prefs.keySpacingScale * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = prefs.keySpacingScale,
                onValueChange = { value -> onUpdatePrefs { it.copy(keySpacingScale = value) } },
                valueRange = 0.60f..1.60f,
                modifier = Modifier.testTag("key_spacing_slider"),
            )
            val presets = listOf(
                Triple(1.00f, 1.12f, "标准"),
                Triple(1.00f, 1.20f, "加宽"),
                Triple(1.05f, 1.28f, "超宽"),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                presets.forEachIndexed { index, (heightScale, widthScale, label) ->
                    val selected = kotlin.math.abs(prefs.keyHeightScale - heightScale) < 0.03f &&
                        kotlin.math.abs(prefs.keyWidthScale - widthScale) < 0.03f
                    SegmentedButton(
                        selected = selected,
                        onClick = {
                            onUpdatePrefs {
                                it.copy(keyHeightScale = heightScale, keyWidthScale = widthScale)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = presets.size),
                        modifier = Modifier.testTag("key_size_preset_${(widthScale * 100).roundToInt()}"),
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "按键震动反馈",
                subtitle = "轻触按键时提供干脆的机械触感回馈",
                checked = prefs.hapticFeedback,
                testTag = "toggle_haptic",
                onCheckedChange = { checked -> onUpdatePrefs { it.copy(hapticFeedback = checked) } },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "按键放大气泡",
                subtitle = "按下字母时弹出放大的预览气泡，减少盲打误差",
                checked = prefs.keyPopup,
                testTag = "toggle_popup",
                onCheckedChange = { checked -> onUpdatePrefs { it.copy(keyPopup = checked) } },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingToggleRow(
                title = "常驻数字行",
                subtitle = "在 26 键顶部额外显示一行 1-0 数字键",
                checked = prefs.showNumberRow,
                testTag = "toggle_number_row",
                onCheckedChange = { checked -> onUpdatePrefs { it.copy(showNumberRow = checked) } },
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

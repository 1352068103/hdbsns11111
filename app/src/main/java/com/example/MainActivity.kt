package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainViewModel
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DictionaryScreen
import com.example.ui.screens.NovelScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.screens.TypingLabScreen
import com.example.ui.theme.ZhiJianTheme

private enum class AppDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    LAB("lab", R.string.nav_lab, Icons.Filled.TouchApp, Icons.Outlined.TouchApp),
    NOVEL("novel", R.string.nav_novel, Icons.Filled.EditNote, Icons.Outlined.EditNote),
    CHAT("chat", R.string.nav_chat, Icons.AutoMirrored.Filled.Chat, Icons.AutoMirrored.Outlined.Chat),
    DICT("dict", R.string.nav_dict, Icons.Filled.Book, Icons.Outlined.Book),
    SETTINGS("settings", R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val viewModel: MainViewModel = viewModel()
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

            ZhiJianTheme(themeMode = themeMode) {
                ZhiJianAppShell(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZhiJianAppShell(viewModel: MainViewModel) {
    var currentTab by rememberSaveable { mutableStateOf(AppDestination.LAB) }
    var showSetupSubscreen by rememberSaveable { mutableStateOf(false) }

    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val aiProvider by viewModel.aiProvider.collectAsStateWithLifecycle()
    val savedKeyGroups by viewModel.savedKeyGroups.collectAsStateWithLifecycle()
    val customModels by viewModel.customModels.collectAsStateWithLifecycle()
    val modelFetchState by viewModel.modelFetchState.collectAsStateWithLifecycle()
    val typingPrefs by viewModel.typingPrefs.collectAsStateWithLifecycle()
    val labState by viewModel.labState.collectAsStateWithLifecycle()
    val phrases by viewModel.customPhrases.collectAsStateWithLifecycle()
    val logs by viewModel.correctionLogs.collectAsStateWithLifecycle()
    val wordStats by viewModel.learnedWordStats.collectAsStateWithLifecycle()
    val importedLexicon by viewModel.importedLexiconIndex.collectAsStateWithLifecycle()
    val installedPacks by viewModel.installedStarterPacks.collectAsStateWithLifecycle()
    val rimeIceMeta by viewModel.rimeIceMeta.collectAsStateWithLifecycle()
    val rimeSyncState by viewModel.rimeSyncState.collectAsStateWithLifecycle()
    val clipboardEntries by viewModel.clipboardEntries.collectAsStateWithLifecycle()
    val emojiKaomojiSnapshot by viewModel.emojiKaomojiSnapshot.collectAsStateWithLifecycle()
    val emojiSyncState by viewModel.emojiSyncState.collectAsStateWithLifecycle()
    val novelState by viewModel.novelState.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isChatSending by viewModel.isChatSending.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val imeVisible = WindowInsets.isImeVisible

    if (showSetupSubscreen) {
        BackHandler { showSetupSubscreen = false }
    } else if (currentTab != AppDestination.LAB) {
        BackHandler { currentTab = AppDestination.LAB }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = (maxWidth > maxHeight && maxHeight < 560.dp) || maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.systemBars,
            bottomBar = {
                if (!showSetupSubscreen && !imeVisible && !useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        maxLines = 1,
                                    )
                                },
                                modifier = Modifier.testTag("nav_${dest.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            ) {
                if (!showSetupSubscreen && !imeVisible && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        maxLines = 1,
                                    )
                                },
                                modifier = Modifier.testTag("nav_${dest.route}"),
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
            if (showSetupSubscreen) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            IconButton(
                                onClick = { showSetupSubscreen = false },
                                modifier = Modifier.testTag("setup_back_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回设置",
                                )
                            }
                            Text(
                                text = stringResource(R.string.nav_setup),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                    SetupScreen(modifier = Modifier.weight(1f))
                }
            } else {
                when (currentTab) {
                    AppDestination.LAB -> TypingLabScreen(
                        state = labState,
                        prefs = typingPrefs,
                        aiProviderName = aiProvider.displayName,
                        onKeyPress = viewModel::onKeyPressed,
                        onBackspace = viewModel::onBackspace,
                        onSpace = viewModel::onSpace,
                        onEnter = viewModel::onEnter,
                        onToggleShift = viewModel::toggleShift,
                        onToggleLanguage = viewModel::toggleLanguage,
                        onToggleT9 = viewModel::toggleT9Layout,
                        onToggleSymbols = viewModel::toggleSymbolLayout,
                        onCandidateClick = viewModel::onCandidateSelected,
                        onPinCandidate = viewModel::pinCandidate,
                        onBoostCandidate = viewModel::boostCandidate,
                        onSuppressCandidate = viewModel::suppressCandidate,
                        onQuickDemoClick = viewModel::loadQuickDemo,
                        onSampleSentenceClick = viewModel::setSampleSentenceForAi,
                        onAppendPhrase = viewModel::appendPredictedPhrase,
                        onAiCorrectClick = viewModel::runAiCorrection,
                        onAiPredictClick = viewModel::runAiPrediction,
                        onApplyAiCorrection = viewModel::applyAiCorrection,
                        onDismissAiCorrection = viewModel::dismissAiCorrection,
                        onDismissAiPrediction = viewModel::dismissAiPrediction,
                        onClearDraft = viewModel::clearDraft,
                        clipboardEntries = clipboardEntries,
                        onOpenClipboard = viewModel::openClipboardPanel,
                        onOpenEditCursor = viewModel::openEditCursorPanel,
                        onBackToKeyboard = viewModel::returnToMainKeyboard,
                        onQuickPaste = viewModel::pasteFromLatestClipboard,
                        onPasteClipboardText = viewModel::pasteClipboardText,
                        onToggleClipboardPin = viewModel::toggleClipboardPin,
                        onDeleteClipboardEntry = viewModel::deleteClipboardEntry,
                        onClearUnpinnedClipboard = viewModel::clearUnpinnedClipboard,
                        onMoveCursor = viewModel::moveCursor,
                        onToggleSelectMode = viewModel::toggleSelectMode,
                        onSelectAll = viewModel::selectAllText,
                        onCopy = viewModel::copySelectedOrAll,
                        onCut = viewModel::cutSelectedOrAll,
                        emojiKaomojiSnapshot = emojiKaomojiSnapshot,
                        isEmojiUpdating = emojiSyncState is com.example.ui.EmojiSyncState.Syncing,
                        onOpenEmoji = viewModel::openEmojiPanel,
                        onInsertEmoji = viewModel::insertEmoji,
                        onInsertKaomoji = viewModel::insertKaomoji,
                        onCheckEmojiUpdate = { viewModel.syncEmojiKaomoji(silent = false) },
                    )

                    AppDestination.NOVEL -> NovelScreen(
                        workspace = novelState,
                        onUpdateChapter = viewModel::updateNovelChapter,
                        onSelectChapter = viewModel::selectNovelChapter,
                        onCreateChapter = viewModel::createNovelChapter,
                        onDeleteChapter = viewModel::deleteNovelChapter,
                        onUpsertCharacter = viewModel::upsertCharacterShortcut,
                        onDeleteCharacter = viewModel::deleteCharacterShortcut,
                        onAddPunctuation = viewModel::addPunctuationShortcut,
                        onDeletePunctuation = viewModel::deletePunctuationShortcut,
                        onResetPunctuations = viewModel::resetPunctuationShortcuts,
                        onOpenAiChat = { currentTab = AppDestination.CHAT },
                    )

                    AppDestination.CHAT -> ChatScreen(
                        aiProvider = aiProvider,
                        savedKeyGroups = savedKeyGroups,
                        customModels = customModels,
                        modelFetchState = modelFetchState,
                        messages = chatMessages,
                        isSending = isChatSending,
                        chatError = chatError,
                        onAiProviderChange = viewModel::setAiProvider,
                        onFetchModels = viewModel::fetchModels,
                        onSelectCustomModel = viewModel::selectCustomModel,
                        onDismissModelFetch = viewModel::clearModelFetchState,
                        onSendMessage = viewModel::sendChatMessage,
                        onClearChat = viewModel::clearChat,
                        onInsertIntoNovel = { reply ->
                            viewModel.insertTextIntoNovel(reply)
                            currentTab = AppDestination.NOVEL
                        },
                        onGoToSettings = { currentTab = AppDestination.SETTINGS },
                    )

                    AppDestination.DICT -> DictionaryScreen(
                        phrases = phrases,
                        logs = logs,
                        wordStats = wordStats,
                        importedLexicon = importedLexicon,
                        installedPacks = installedPacks,
                        rimeIceMeta = rimeIceMeta,
                        rimeSyncState = rimeSyncState,
                        onAddPhrase = viewModel::addCustomPhrase,
                        onDeletePhrase = viewModel::deleteCustomPhrase,
                        onDeleteLog = viewModel::deleteCorrectionLog,
                        onClearLogs = viewModel::clearCorrectionLogs,
                        onDeleteWordStat = viewModel::deleteWordFrequency,
                        onPinWordStat = viewModel::pinWordFrequency,
                        onBoostWordStat = viewModel::boostWordFrequency,
                        onSuppressWordStat = viewModel::suppressWordFrequency,
                        onClearWordStats = viewModel::clearWordFrequencies,
                        onImportLexiconText = viewModel::importLexiconText,
                        onInstallPack = viewModel::installStarterPack,
                        onUninstallPack = viewModel::uninstallStarterPack,
                        onRemoveImportedEntry = viewModel::removeImportedEntry,
                        onClearImportedLexicon = viewModel::clearImportedLexicon,
                        onExportLexiconYaml = viewModel::exportLexiconYaml,
                        onSyncRimeIce = viewModel::syncRimeIce,
                        onDismissRimeSync = viewModel::dismissRimeSyncState,
                    )

                    AppDestination.SETTINGS -> SettingsScreen(
                        themeMode = themeMode,
                        aiProvider = aiProvider,
                        savedKeyGroups = savedKeyGroups,
                        customModels = customModels,
                        modelFetchState = modelFetchState,
                        prefs = typingPrefs,
                        onThemeModeChange = viewModel::setThemeMode,
                        onAiProviderChange = viewModel::setAiProvider,
                        onSaveApiKey = viewModel::saveApiKey,
                        onClearApiKey = viewModel::clearApiKey,
                        onFetchModels = viewModel::fetchModels,
                        onSelectCustomModel = viewModel::selectCustomModel,
                        onResetCustomModel = viewModel::resetCustomModel,
                        onDismissModelFetch = viewModel::clearModelFetchState,
                        onOpenSetup = { showSetupSubscreen = true },
                        onUpdatePrefs = viewModel::updateTypingPrefs,
                        emojiMeta = emojiKaomojiSnapshot.meta,
                        emojiSyncState = emojiSyncState,
                        onToggleEmojiAutoUpdate = viewModel::setEmojiAutoUpdate,
                        onSyncEmojiKaomoji = { viewModel.syncEmojiKaomoji(silent = false) },
                    )
                    }
                }
            }
        }
    }
    }
}


package jp.miyavi.android.sumahoclaw.feature.chat

import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPill
import jp.miyavi.android.sumahoclaw.core.designsystem.fadeEndOnOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBars
import jp.miyavi.android.sumahoclaw.core.designsystem.statusBarFade
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import jp.miyavi.android.sumahoclaw.core.data.Agent
import jp.miyavi.android.sumahoclaw.core.data.LocalInboundImages
import jp.miyavi.android.sumahoclaw.core.data.InboundImageSource
import jp.miyavi.android.sumahoclaw.core.data.InboundImageLoader
import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DismissibleNavigationDrawer
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import jp.miyavi.android.sumahoclaw.core.designsystem.hazeSurface
import androidx.compose.ui.Modifier
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.feature.editor.EditTarget
import jp.miyavi.android.sumahoclaw.feature.editor.HandoffContent
import jp.miyavi.android.sumahoclaw.feature.editor.openEditor
import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import jp.miyavi.android.sumahoclaw.core.data.ModelCatalog
import jp.miyavi.android.sumahoclaw.core.data.ProviderUsage
import jp.miyavi.android.sumahoclaw.core.data.SessionSetting
import jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.FloatingIconButton
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassDropdownMenu
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassSnackbarHost
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import jp.miyavi.android.sumahoclaw.feature.chat.composer.ComposerPill
import jp.miyavi.android.sumahoclaw.feature.chat.composer.ComposerSessionSheet
import jp.miyavi.android.sumahoclaw.feature.chat.composer.SettingAvailability
import jp.miyavi.android.sumahoclaw.feature.chat.composer.rememberVoiceInput
import jp.miyavi.android.sumahoclaw.feature.chat.message.AssistantMessage
import jp.miyavi.android.sumahoclaw.feature.chat.message.ImageOverlay
import jp.miyavi.android.sumahoclaw.feature.chat.message.LiveAssistantMessage
import jp.miyavi.android.sumahoclaw.feature.chat.message.ModelChangeDivider
import jp.miyavi.android.sumahoclaw.feature.chat.message.SystemNoticeDivider
import jp.miyavi.android.sumahoclaw.feature.chat.message.ToolGroup
import jp.miyavi.android.sumahoclaw.feature.chat.message.UserMessage
import jp.miyavi.android.sumahoclaw.feature.chat.message.VideoPreviewSheet
import jp.miyavi.android.sumahoclaw.feature.chat.message.rememberChatLinkOpener
import jp.miyavi.android.sumahoclaw.feature.chat.message.webUri
import jp.miyavi.android.sumahoclaw.core.designsystem.FastScroller
import jp.miyavi.android.sumahoclaw.feature.chat.sidebar.SidePanel
import kotlinx.coroutines.launch

/** 会話の画面の外への操作。 */
data class ChatNavigation(
    val openSettings: () -> Unit,
    val openAutomations: (Agent) -> Unit,
    val openTerminal: (sessionKey: String?, agentId: String?, cwd: String?) -> Unit,
    val openFiles: (sessionKey: String, agentId: String) -> Unit,
    val restartGateway: () -> Unit,
    /** Git の履歴（作業フォルダ）。 */
    val openHistory: (sessionKey: String, agentId: String?, cwd: String) -> Unit = { _, _, _ -> },
    /** 履歴を読めるか（ターミナルを開ける接続か）。メニューを開くたびに見る。 */
    val historyAvailable: () -> Boolean = { false },
    /** エージェントの設定（spec 004）。 */
    val openAgentSettings: (agentId: String) -> Unit = {},
    /** 会話の検索の画面（すべてのエージェントの会話を探す）。 */
    val openSearch: (() -> Unit)? = null,
)

@Composable
internal fun ChatScreen(
    viewModel: ChatViewModel,
    navigation: ChatNavigation,
    questions: jp.miyavi.android.sumahoclaw.core.data.QuestionsRepository? = null,
    timeLabel: (Long) -> String,
    inboundImages: InboundImageLoader? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val composer by viewModel.composer.collectAsStateWithLifecycle()
    val slashCommands by viewModel.slashCommands.collectAsStateWithLifecycle()
    val messageSearch by viewModel.messageSearch.collectAsStateWithLifecycle()
    val searchRevealFailed = stringResource(R.string.chat_search_reveal_failed)
    // あとで答えることにした、この会話への質問（入力欄の上から開き直す）
    val questionRequests = questions?.requests?.collectAsStateWithLifecycle()?.value.orEmpty()
    val snoozedQuestions = questions?.snoozed?.collectAsStateWithLifecycle()?.value.orEmpty()
    val snoozedQuestion = questionRequests.firstOrNull { it.id in snoozedQuestions && it.belongsTo(state.currentSessionKey) }
    val snackbar = remember { SnackbarHostState() }
    val sendFailed = stringResource(R.string.chat_send_failed)
    val pendingAlreadyTaken = stringResource(R.string.chat_pending_already_taken)
    val reactionFailed = stringResource(R.string.chat_reaction_failed)
    val attachmentTooLarge = stringResource(R.string.chat_attach_too_large)
    val retry = stringResource(R.string.action_retry)
    val pastedAsAttachment = stringResource(R.string.chat_text_pasted)
    val expandLabel = stringResource(R.string.chat_text_expand)
    val worktreeCreating = stringResource(R.string.worktree_creating)
    val worktreePreserved = stringResource(R.string.worktree_preserved)
    val worktreeMerged = stringResource(R.string.worktree_merged)
    val worktreeMergeUnfinished = stringResource(R.string.worktree_merge_unfinished)
    val worktreeMergeUnverified = stringResource(R.string.worktree_merge_unverified)
    val worktreeArchiveFailed = stringResource(R.string.worktree_archive_failed)
    val grouping by viewModel.sessionGrouping.collectAsStateWithLifecycle()
    // 会話の画面が見えているあいだだけ「開いている」とする（ほかの画面を重ねた・裏に回ったら外す。spec 006 FR-011）
    androidx.lifecycle.compose.LifecycleResumeEffect(viewModel) {
        viewModel.setVisible(true)
        onPauseOrDispose { viewModel.setVisible(false) }
    }
    val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
    LaunchedEffect(viewModel, haptics) {
        viewModel.events.collect { event ->
            // 自分の操作が失敗したら、知らせと同時に指へも返す（AGENTS.md 2.12）
            when (event) {
                ChatEvent.SendFailed, is ChatEvent.SettingFailed, is ChatEvent.Error, ChatEvent.AttachmentTooLarge, ChatEvent.ReactionFailed -> haptics.failure()
                else -> Unit
            }
            when (event) {
                ChatEvent.SendFailed -> if (snackbar.showSnackbar(sendFailed, retry, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) viewModel.send()
                // 長い貼り付けを添付にした。すぐ文字に戻せるようにする（マスター指定 2026-11-26）
                is ChatEvent.PastedAsAttachment -> if (
                    snackbar.showSnackbar(pastedAsAttachment, expandLabel, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
                ) viewModel.expandText(event.id)
                ChatEvent.PendingAlreadyTaken -> snackbar.showSnackbar(pendingAlreadyTaken)
                ChatEvent.ReactionFailed -> snackbar.showSnackbar(reactionFailed)
                ChatEvent.SearchRevealFailed -> snackbar.showSnackbar(searchRevealFailed)
                ChatEvent.AttachmentTooLarge -> snackbar.showSnackbar(attachmentTooLarge)
                ChatEvent.WorktreeCreating -> snackbar.showSnackbar(worktreeCreating)
                is ChatEvent.WorktreePreserved -> snackbar.showSnackbar(
                    String.format(worktreePreserved, event.branch.orEmpty()), duration = SnackbarDuration.Long,
                )
                ChatEvent.WorktreeMerged -> snackbar.showSnackbar(worktreeMerged)
                ChatEvent.WorktreeMergeUnfinished -> snackbar.showSnackbar(worktreeMergeUnfinished, duration = SnackbarDuration.Long)
                ChatEvent.WorktreeMergeUnverified -> snackbar.showSnackbar(worktreeMergeUnverified, duration = SnackbarDuration.Long)
                is ChatEvent.WorktreeArchiveFailed -> if (
                    snackbar.showSnackbar(worktreeArchiveFailed, retry, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
                ) viewModel.retryWorktreeArchive(event.session)
                is ChatEvent.Error -> snackbar.showSnackbar(event.message ?: sendFailed)
                // 設定は元の値に戻したうえで知らせ、同じ値で再試行できるようにする（マスター指定 2026-11-26）
                is ChatEvent.SettingFailed -> if (
                    snackbar.showSnackbar(event.message ?: sendFailed, retry, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
                ) viewModel.updateSessionSetting(event.setting, event.value)
            }
        }
    }
    // 作業フォルダごとの今のブランチ（サイドパネルの行に出す）
    val headBranches by viewModel.headBranches.collectAsStateWithLifecycle()
    val folderDiffs by viewModel.folderDiffs.collectAsStateWithLifecycle()
    val automationCounts by viewModel.automationCounts.collectAsStateWithLifecycle()
    val automationBusy by viewModel.automationBusy.collectAsStateWithLifecycle()
    val automationLabels by viewModel.automationLabels.collectAsStateWithLifecycle()
    val reactionsSupported by viewModel.reactionsSupported.collectAsStateWithLifecycle()
    // サイドパネルの下の使用枠（マスター指定 2026-12-11）
    val panelUsage by viewModel.panelUsage.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalAutomationBusy provides automationBusy,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalAutomationCounts provides automationCounts,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalAutomationCountLoader provides viewModel::refreshAutomationCount,
        LocalAutomationLabels provides automationLabels,
        LocalAutomationLabelLoader provides viewModel::loadAutomationLabels,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalHeadBranches provides headBranches,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalFolderDiffs provides folderDiffs,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalDiffLoader provides viewModel::diffSummary,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalPanelUsage provides panelUsage,
        jp.miyavi.android.sumahoclaw.feature.chat.sidebar.LocalPanelUsageRefresh provides viewModel::refreshPanelUsage,
        // メッセージの下の「見た」のリアクション（マスター指定 2026-12-08）
        jp.miyavi.android.sumahoclaw.feature.chat.message.LocalReactions provides
            if (!reactionsSupported) null
            else jp.miyavi.android.sumahoclaw.feature.chat.message.MessageReactions(state.chat?.reactions.orEmpty(), viewModel::pickReaction),
        // 会話の「学習済み」の行の「元に戻す」
        jp.miyavi.android.sumahoclaw.feature.chat.message.LocalSkillUndo provides viewModel::undoLearnedSkills,
        LocalWorktreeNaming provides WorktreeNaming(
            takenNames = viewModel::takenWorktreeNames,
            archived = { agentId -> state.sessionsByAgent[agentId]?.archived.orEmpty() },
            restore = viewModel::restoreWorktree,
        ),
    ) {
    // サイドパネルの存在を初回だけ知らせる（パネルを少しのぞかせる）。見せたか・自分で開いたかを端末に残す（マスター指定 2026-11-26）
    val context = androidx.compose.ui.platform.LocalContext.current
    val hintPrefs = remember(context) { context.getSharedPreferences(HINT_PREFS, android.content.Context.MODE_PRIVATE) }
    var panelHintPending by remember { mutableStateOf(!hintPrefs.getBoolean(KEY_PANEL_HINT_SHOWN, false)) }
    val endpoint by viewModel.endpoint.collectAsStateWithLifecycle()
    ChatContent(
        endpoint = endpoint,
        panelHintPending = panelHintPending,
        onPanelHintDone = {
            panelHintPending = false
            hintPrefs.edit().putBoolean(KEY_PANEL_HINT_SHOWN, true).apply()
        },
        grouping = grouping,
        inboundImages = inboundImages,
        search = messageSearch,
        searchActions = remember(viewModel) {
            ChatSearchActions(
                onQuery = viewModel::setMessageSearchQuery,
                onSubmit = viewModel::submitMessageSearch,
                onStep = viewModel::stepMessageSearch,
                onClose = viewModel::closeMessageSearch,
            )
        },
        onOpenSearch = viewModel::openMessageSearch,
        state = state,
        composer = composer,
        slashCommands = slashCommands,
        hasQuestion = snoozedQuestion != null,
        onOpenQuestion = { snoozedQuestion?.let { questions?.reopen(it.id) } },
        snackbar = snackbar,
        timeLabel = timeLabel,
        navigation = navigation,
        actions = ChatActions(
            selectAgent = viewModel::selectAgent,
            selectSession = viewModel::selectSession,
            newChat = viewModel::newChat,
            rename = viewModel::rename,
            archive = viewModel::setArchived,
            finishWorktree = viewModel::finishWorktree,
            mergeAndFinishWorktree = viewModel::mergeAndFinishWorktree,
            delete = viewModel::delete,
            textChange = viewModel::onTextChange,
            reuse = viewModel::reuse,
            reply = viewModel::startReply,
            cancelReply = viewModel::cancelReply,
            addQuote = viewModel::addQuote,
            addPastedText = viewModel::addPastedText,
            removeText = viewModel::removeText,
            expandText = viewModel::expandText,
            addImage = viewModel::addImage,
            removeImage = viewModel::removeImage,
            voiceText = viewModel::appendVoiceText,
            send = viewModel::send,
            stop = viewModel::abort,
            retryHistory = viewModel::retryHistory,
            loadOlder = viewModel::loadOlder,
            fillGap = viewModel::fillGap,
            loadNewer = viewModel::loadNewer,
            returnToLatest = viewModel::returnToLatest,
            cancelPending = viewModel::cancelPending,
            restorePending = viewModel::restorePending,
            loadUsage = viewModel::loadProviderUsage,
            loadContext = viewModel::loadContextBreakdown,
            loadHostStats = viewModel::loadHostStats,
            sheetCache = viewModel.sheetCache,
            loadModels = viewModel::loadModelCatalog,
            updateSetting = viewModel::updateSessionSetting,
            reconnect = viewModel::reconnect,
            preloadAgents = viewModel::preloadAgentSessions,
            setNewSessionCwd = viewModel::setNewSessionCwd,
            loadFolderCandidates = viewModel::folderCandidates,
            listDir = viewModel::listDir,
            setGrouping = viewModel::setSessionGrouping,
            createWorktree = viewModel::createWorktree,
            setPinned = viewModel::setPinned,
            loadDiff = viewModel::diff,
            loadDiffSummary = viewModel::diffSummary,
            loadBranches = viewModel::branches,
        ),
    )
    }
}

data class ChatActions(
    val selectAgent: (String) -> Unit,
    val selectSession: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> Unit,
    val newChat: () -> Unit,
    val rename: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary, String) -> Unit,
    val archive: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary, Boolean) -> Unit,
    val finishWorktree: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> Unit = {},
    /** 採用: エージェントにマージを頼み、済んだら終える（2 つ目は依頼の文）。 */
    val mergeAndFinishWorktree: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary, String) -> Unit = { _, _ -> },
    val delete: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> Unit,
    val textChange: (String) -> Unit,
    val reuse: (String) -> Unit = {},
    val reply: (messageId: String, text: String) -> Unit = { _, _ -> },
    val cancelReply: () -> Unit = {},
    val addQuote: (String) -> Unit = {},
    val addPastedText: (String) -> Unit = {},
    val removeText: (String) -> Unit = {},
    val expandText: (String) -> Unit = {},
    val addImage: (android.net.Uri) -> Unit,
    val removeImage: (android.net.Uri) -> Unit,
    val voiceText: (String) -> Unit,
    val send: () -> Unit,
    val stop: () -> Unit,
    val retryHistory: () -> Unit,
    /** 古いメッセージを読み足す（true は押しての再試行）。 */
    val loadOlder: (Boolean) -> Unit = {},
    val fillGap: (String) -> Unit = {},
    /** 検索で飛んだ先の窓から、新しい方へ読み進める。 */
    val loadNewer: (Boolean) -> Unit = {},
    /** 検索で飛んだ先の窓を捨てて、最新に戻る。 */
    val returnToLatest: () -> Unit = {},
    val cancelPending: (String) -> Unit,
    val restorePending: (String) -> Unit,
    val loadUsage: suspend () -> List<ProviderUsage>,
    val loadContext: suspend () -> jp.miyavi.android.sumahoclaw.core.data.ContextBreakdown?,
    val loadHostStats: suspend () -> jp.miyavi.android.sumahoclaw.core.data.HostStats?,
    val sheetCache: SheetUsageCache,
    val loadModels: suspend (String, String?) -> ModelCatalog?,
    val updateSetting: (SessionSetting, String?) -> Unit,
    val reconnect: () -> Unit,
    val preloadAgents: () -> Unit = {},
    val setNewSessionCwd: (String?) -> Unit = {},
    val loadFolderCandidates: suspend () -> List<String> = { emptyList() },
    val listDir: suspend (String?) -> jp.miyavi.android.sumahoclaw.core.data.DirListing? = { null },
    val setGrouping: (String, jp.miyavi.android.sumahoclaw.core.settings.SessionGrouping) -> Unit = { _, _ -> },
    val createWorktree: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary, String?, String?, Boolean) -> Unit = { _, _, _, _ -> },
    val setPinned: (jp.miyavi.android.sumahoclaw.core.data.SessionSummary, Boolean) -> Unit = { _, _ -> },
    val loadDiff: suspend (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.SessionDiff? = { null },
    val loadDiffSummary: suspend (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.SessionDiff? = { null },
    val loadBranches: suspend (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.RepoBranches? = { null },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatContent(
    endpoint: String?,
    state: ChatScreenState,
    composer: ComposerState,
    snackbar: SnackbarHostState,
    timeLabel: (Long) -> String,
    navigation: ChatNavigation,
    actions: ChatActions,
    inboundImages: InboundImageLoader? = null,
    slashCommands: List<jp.miyavi.android.sumahoclaw.core.data.SlashCommand> = emptyList(),
    hasQuestion: Boolean = false,
    onOpenQuestion: () -> Unit = {},
    grouping: Map<String, jp.miyavi.android.sumahoclaw.core.settings.SessionGrouping> = emptyMap(),
    /** サイドパネルを初回だけのぞかせるか。 */
    panelHintPending: Boolean = false,
    /** のぞかせた、または自分でパネルを開いた（もう知らせない）。 */
    onPanelHintDone: () -> Unit = {},
    /** セッション内の検索（開いていなければ null）。 */
    search: MessageSearchState? = null,
    searchActions: ChatSearchActions? = null,
    onOpenSearch: () -> Unit = {},
) {
    var pickingFolder by rememberSaveable { mutableStateOf(false) }
    // 検索中は「戻る」で検索を閉じる
    BackHandler(enabled = search != null) { searchActions?.onClose?.invoke() }
    // タイトルバーの ⋮ から開いたもの（名前の変更・変更量・別のフォルダ）
    var sessionAction by rememberSaveable { mutableStateOf<SessionAction?>(null) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val hazeState = rememberHazeState()
    val agents = state.agents.agents
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    // サイドパネルを開けたら、ほかのエージェントの履歴も読んでおく（切り替えた瞬間に中身がそろうように）
    val drawerOpening = drawerState.targetValue == DrawerValue.Open
    LaunchedEffect(drawerOpening) { if (drawerOpening) actions.preloadAgents() }

    val clipboard = LocalClipboard.current
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // サイドパネルを開き始めたら（ボタン・左端からのスワイプとも）、キーボードを閉じる。
    // 閉じた位置はパネルの位置の最小値（開く途中は必ずそれより右）なので、そこからタッチの遊び（touch slop）より動いた時点で閉じる
    val touchSlop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    LaunchedEffect(drawerState, touchSlop) {
        var closedOffset = Float.POSITIVE_INFINITY
        snapshotFlow { drawerState.currentOffset }
            .map { offset ->
                if (offset.isNaN()) return@map false
                closedOffset = minOf(closedOffset, offset)
                drawerState.targetValue == DrawerValue.Open || offset > closedOffset + touchSlop
            }
            .distinctUntilChanged()
            .collect { opening ->
                if (opening) {
                    keyboard?.hide()
                    focusManager.clearFocus()
                }
            }
    }
    val connected = state.connection as? ConnectionState.Connected
    // 新しい会話の画面で、まだ始められない（つながっていない・エージェントを読み込み中）: 真ん中に状態を出し、
    // 入力欄も使えなくする。上のお知らせは重ねない（マスター指定 2026-11-25）
    val offlinePlaceholder = state.currentSessionKey == null && !state.readyForNewChat
    val canReply = connected != null && state.currentSession?.archived != true && !offlinePlaceholder
    // 画像は一度に複数選べる（上限は MAX_ATTACH_IMAGES）
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_ATTACH_IMAGES)) { uris ->
        uris.forEach(actions.addImage)
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.take(MAX_ATTACH_IMAGES).forEach(actions.addImage)
    }
    var openedImage by remember { mutableStateOf<jp.miyavi.android.sumahoclaw.feature.chat.message.ImageGallery?>(null) }
    // プレビュー中の引用・コピーしたテキスト（id。外したり送ったりして無くなったら閉じる）
    var openedText by rememberSaveable { mutableStateOf<String?>(null) }
    var openedVideo by rememberSaveable { mutableStateOf<String?>(null) }
    val voiceDenied = stringResource(R.string.voice_permission_denied)
    val voiceError = stringResource(R.string.voice_error)
    val voice = rememberVoiceInput(
        onResult = actions.voiceText,
        onPermissionDenied = { scope.launch { snackbar.showSnackbar(voiceDenied) } },
        onError = { scope.launch { snackbar.showSnackbar(voiceError) } },
    )
    val copied = stringResource(R.string.copied)
    var showSessionSheet by rememberSaveable { mutableStateOf(false) }
    val agent = state.selectedAgent
    // 保存中は選んだ値を先に見せる（null は既定に戻す。マスター指定 2026-11-26）
    val pendingSetting = composer.pendingSetting
    fun pendingOf(setting: SessionSetting): Pair<SessionSetting, String?>? = pendingSetting?.takeIf { it.first == setting }
    fun savedTick(setting: SessionSetting): Int = composer.settingSaved?.takeIf { it.first == setting }?.second ?: 0
    val model = pendingOf(SessionSetting.MODEL)?.let { it.second ?: agent?.defaultModel }
        ?: composer.sessionOptions[SessionSetting.MODEL] ?: state.currentSession?.model ?: agent?.defaultModel
    val effort = pendingOf(SessionSetting.EFFORT)?.let { it.second ?: agent?.thinkingDefault }
        ?: composer.sessionOptions[SessionSetting.EFFORT] ?: state.currentSession?.thinkingLevel ?: agent?.thinkingDefault
    val permissionPending = pendingOf(SessionSetting.PERMISSIONS)
    val permission = if (permissionPending != null) permissionPending.second
    else composer.sessionOptions[SessionSetting.PERMISSIONS] ?: state.currentSession?.permissionMode
    val canSelectFull = connected?.scopes?.contains("operator.admin") == true
    val writeScope = canSelectFull || connected?.scopes?.contains("operator.write") == true
    val writeMethod = if (state.currentSessionKey == null) "sessions.create" else "sessions.patch"
    val canEdit = canReply && writeScope && agent != null && !composer.sending && !composer.updatingSettings &&
        connected?.methods?.contains(writeMethod) == true
    val canLoadModels = connected?.methods?.contains("models.list") == true
    // ピルのエフォートのゲージ。段階はモデルの一覧から（シートと同じ控え。無ければ会話を開いたときに一度だけ取る）
    val sessionKeyForCatalog = state.currentSessionKey
    val catalog by produceState(actions.sheetCache.catalog(agent?.id, sessionKeyForCatalog), agent?.id, sessionKeyForCatalog, canLoadModels) {
        val agentId = agent?.id ?: return@produceState
        if (value != null || !canLoadModels) return@produceState
        actions.loadModels(agentId, sessionKeyForCatalog)?.let { loaded ->
            actions.sheetCache.putCatalog(agentId, sessionKeyForCatalog, loaded)
            value = loaded
        }
    }
    val effortLevel = remember(agent, model, effort, catalog) {
        val levels = catalog?.find(model)?.thinkingLevels
            ?: agent?.thinkingLevels?.takeIf { model == agent.defaultModel }.orEmpty()
        jp.miyavi.android.sumahoclaw.feature.chat.composer.EffortLevel.of(levels, effort)
    }
    val linkFailed = stringResource(R.string.chat_link_failed)
    val onLinkError: () -> Unit = { scope.launch { snackbar.showSnackbar(linkFailed) } }
    // 会話から開いたページは、閉じたあともバブルで会話の上に残す（セッションごとに最後の 1 つ。マスター指定 2026-12-14）
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val linkBubbles = remember(appContext) { (appContext as? jp.miyavi.android.sumahoclaw.SumahoClawApp)?.container?.linkBubbles }
    val bubbleKey = jp.miyavi.android.sumahoclaw.core.data.LinkBubbleStore.key(endpoint, state.currentSessionKey)
    var bubbleUrl by remember(linkBubbles, bubbleKey) { mutableStateOf(bubbleKey?.let { linkBubbles?.url(it) }) }
    var bubblePlace by remember(linkBubbles) {
        mutableStateOf(linkBubbles?.place() ?: jp.miyavi.android.sumahoclaw.core.data.LinkBubblePlace(end = true, fraction = 1f))
    }
    val keepBubble by rememberUpdatedState { uri: android.net.Uri ->
        if (bubbleKey != null && linkBubbles != null) {
            linkBubbles.put(bubbleKey, uri.toString())
            bubbleUrl = uri.toString()
        }
    }
    val openLink by rememberUpdatedState(rememberChatLinkOpener(onLinkError, onOpened = { keepBubble(it) }))
    val linkError by rememberUpdatedState(onLinkError)
    val uriHandler = remember {
        object : UriHandler {
            override fun openUri(uri: String) {
                val target = webUri(uri)
                val extension = target?.path?.substringAfterLast('.')?.lowercase()
                when {
                    target == null -> linkError()
                    extension in VIDEO_EXTENSIONS -> openedVideo = uri
                    extension in IMAGE_EXTENSIONS -> openedImage = jp.miyavi.android.sumahoclaw.feature.chat.message.ImageGallery(listOf(MessagePart.Image(uri, null, null)))
                    else -> openLink(target)
                }
            }
        }
    }

    // 会話の画像（添付の media://inbound/...、エージェントの MEDIA: のパス）は開いている会話の権限で取る
    val imageSessionKey = state.currentSessionKey
    val imageAgentId = state.currentSession?.agentId ?: state.selectedAgentId
    val imageSource = remember(inboundImages, imageSessionKey, imageAgentId, endpoint) {
        if (inboundImages == null || imageSessionKey == null || endpoint == null) null
        else object : InboundImageSource {
            override suspend fun load(source: String, messageScope: String) = inboundImages.load(source, imageSessionKey, imageAgentId, messageScope)
            override suspend fun bytes(source: String) = inboundImages.loadBytes(source, imageSessionKey, imageAgentId)
            override val progress get() = inboundImages.progress
            override suspend fun text(source: String, messageScope: String, maxBytes: Long) =
                inboundImages.loadText(source, imageSessionKey, imageAgentId, messageScope, maxBytes)
            override suspend fun document(source: String, messageScope: String, maxBytes: Long) =
                inboundImages.loadDocument(source, imageSessionKey, imageAgentId, messageScope, maxBytes, endpoint)
            override suspend fun storageKey(source: String, messageId: String) =
                listOf(endpoint, imageSessionKey, messageId, source).joinToString("|")
            override suspend fun saveFile(resolver: android.content.ContentResolver, file: jp.miyavi.android.sumahoclaw.core.data.MessagePart.File, onProgress: (Long, Long) -> Unit) =
                inboundImages.saveFile(resolver, file, imageSessionKey, imageAgentId, endpoint, onProgress)
        }
    }
    // 添付の PDF・HTML の全画面（マスター指定 2026-12-12）
    var openedDocument by remember(imageSource) { mutableStateOf<jp.miyavi.android.sumahoclaw.feature.chat.message.DocumentRequest?>(null) }
    val openDocument = remember(imageSource) { { request: jp.miyavi.android.sumahoclaw.feature.chat.message.DocumentRequest -> openedDocument = request } }
    // 利用者のメッセージの頭のコマンドを見分ける名前（小文字。別名を含む）
    val commandNames = remember(slashCommands) { slashCommands.flatMap { it.allNames }.mapTo(HashSet()) { it.lowercase() } }
    CompositionLocalProvider(
        LocalInboundImages provides imageSource,
        jp.miyavi.android.sumahoclaw.feature.chat.message.LocalDocumentViewer provides openDocument,
        jp.miyavi.android.sumahoclaw.feature.chat.message.LocalCommandNames provides commandNames,
    ) {
    ProvideScreenHaze(hazeState) {
        // 会話の上に重ねず、会話を右へ押し出して横から出す（Gemini 型。暗くしない）。M3 の標準部品のまま
        // （マスター指定 2026-11-26。以前は ModalNavigationDrawer で上に重ねていた）
        val panelVeil = jp.miyavi.android.sumahoclaw.core.designsystem.chatBackgroundColor()
        // 初回だけ、パネルを 1/3 まで引き出して止め、説明を出す。「了解」を押すまで引き出したまま保ち、押したら閉じる
        // （どこにあるかを伝える動き。一度きり。AGENTS.md 2.8。マスター指定 2026-11-26）。デバッグ版はメニューから何度でも流せる。
        // 本物の引き出しを途中まで動かす。M3 の部品は閉じ切っているあいだパネルを置かない（会話の位置が 0 のときは描かない）ため、
        // 会話だけをずらすとパネルが出なかった
        val closeSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val hintDone by rememberUpdatedState(onPanelHintDone)
        val hintText = stringResource(R.string.panel_hint_message)
        val hintAck = stringResource(R.string.action_got_it)
        // 説明は引き出しの外に重ねる（会話と一緒に動かない）。会話側だけを scrim で沈め、のぞいたパネルを明るく残す
        // （スポットライト型。マスター指定 2026-11-26）。「了解」か戻るで閉じる
        var hintOverlay by remember { mutableStateOf(false) }
        var hintAckSignal by remember { mutableStateOf<kotlinx.coroutines.CompletableDeferred<Unit>?>(null) }
        var hintRunning by remember { mutableStateOf(false) }
        var hintJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        val windowWidthPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toFloat()
        val playPanelHint: () -> Unit = {
            hintJob?.cancel()
            hintJob = scope.launch {
                val closed = -windowWidthPx
                val peek = closed * (1f - PANEL_HINT_FRACTION)
                // 1/3 まで減速しながら出して止める。M3 の引き出しは「開く・閉じる」の 2 か所にしか止まれず、動きは必ず
                // 目標（開き切り）で終わるので、1/3 に着いたところで動きを打ち切る。打ち切った引き出しはその位置に留まり、
                // フレームを要求しない（CJ レビュー 2026-11-26: 終わりの値を 1/3 にしても開き切りに飛んでいた。以前は 1 時間動かしていた）。
                // shortcut: 途中の位置で止める動きはトークンのばねでは作れないため、キーフレームの時間を使う
                val peekSpec = androidx.compose.animation.core.keyframes {
                    durationMillis = PANEL_HINT_OPEN_MS + PANEL_HINT_GUARD_MS
                    closed at 0 using androidx.compose.animation.core.EaseOutCubic
                    peek at PANEL_HINT_OPEN_MS
                    peek at PANEL_HINT_OPEN_MS + PANEL_HINT_GUARD_MS - 1
                }
                hintRunning = true
                try {
                    val ack = kotlinx.coroutines.CompletableDeferred<Unit>()
                    hintAckSignal = ack
                    val opening = launch { drawerState.animateTo(DrawerValue.Open, peekSpec) }
                    val reaching = async { snapshotFlow { kotlin.math.abs(drawerState.currentOffset - peek) < 1f }.first { it } }
                    // 1/3 に着いた（true）・先に動きが終わった（false）・時間切れ（null）を分ける（CJ レビュー 2026-11-26）
                    val outcome = withTimeoutOrNull((PANEL_HINT_OPEN_MS + PANEL_HINT_GUARD_MS / 2).toLong()) {
                        kotlinx.coroutines.selects.select<Boolean> {
                            reaching.onAwait { true }
                            opening.onJoin { false }
                        }
                    }
                    // 先に終わったのが自分の引き出しで打ち切られたからなら、そのまま引き出しに任せる
                    val userTook = outcome == false && opening.isCancelled
                    reaching.cancel()
                    opening.cancel()
                    opening.join()
                    if (outcome != true) {
                        // 1/3 で止められなかった（アニメーションがオフで開き切った・時間切れ）なら、説明は出さずに閉じて終える。
                        // 自分で引き出し始めていたら、閉じずに任せる
                        if (!userTook) drawerState.snapTo(DrawerValue.Closed)
                        return@launch
                    }
                    val stopped = drawerState.currentOffset
                    hintOverlay = true
                    // 自分でパネルを動かしたら（止めた位置から離れたら）、了解とみなして説明を下げ、あとは引き出しに任せる
                    val dragged = launch {
                        snapshotFlow { kotlin.math.abs(drawerState.currentOffset - stopped) > 1f }.first { it }
                        ack.complete(Unit)
                    }
                    // 「了解」を押すまで消えない。押すまでパネルも引き出したまま
                    ack.await()
                    val userMoved = dragged.isCompleted
                    dragged.cancel()
                    hintOverlay = false
                    if (!userMoved) drawerState.animateTo(DrawerValue.Closed, closeSpec)
                } finally {
                    hintOverlay = false
                    hintAckSignal = null
                    hintRunning = false
                }
            }
        }
        // 会話を開いてエージェントがそろい、画面が落ち着いてから（動きと重い処理を重ねない）。自分で開いたら知らせない
        val panelReady = state.sidebarAgents.isNotEmpty() && state.connection is ConnectionState.Connected
        LaunchedEffect(panelHintPending, panelReady) {
            if (!panelHintPending || !panelReady) return@LaunchedEffect
            delay(PANEL_HINT_DELAY_MS)
            if (drawerState.isOpen || drawerState.targetValue == DrawerValue.Open) { hintDone(); return@LaunchedEffect }
            // 見せたことを先に残す（途中で画面を離れても二度は出さない）。動きはこの効果と切り離して最後まで流す
            hintDone()
            playPanelHint()
        }
        LaunchedEffect(drawerState) {
            snapshotFlow { drawerState.targetValue }.collect { target ->
                // 自分で開き始めたら（案内の動きは除く）、もう案内しない
                if (target == DrawerValue.Open && !hintRunning && panelHintPending) hintDone()
            }
        }
        fun revealOffset(): Float = drawerState.currentOffset
        val density = androidx.compose.ui.platform.LocalDensity.current
        val panelFloatPx = with(density) { PANEL_FLOAT.toPx() }
        // パネルの幅（全画面のパネルなので窓の幅）。中身を浮かせる割合に使う
        val drawerWidthPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toFloat()
        // 指が開く・閉じるを決めた瞬間に 1 回鳴らす（AGENTS.md 2.12）。ゆっくり引けば真ん中を越えたとき、素早く払えば離したとき。
        // 指で触れていない動き（ボタン・戻る・会話の側を押して閉じる・初回の案内）では鳴らさない（PanelGestureHaptics）
        val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
        LaunchedEffect(drawerState, drawerWidthPx, haptics) {
            if (drawerWidthPx <= 0f) return@LaunchedEffect
            val gesture = PanelGestureHaptics()
            snapshotFlow { drawerState.currentOffset to drawerState.isAnimationRunning }
                .filter { !it.first.isNaN() }
                .collect { (offset, animating) ->
                    val play = gesture.onFrame(
                        offset = offset,
                        openSide = offset > -drawerWidthPx / 2f,
                        animating = animating,
                        targetOpen = drawerState.targetValue == DrawerValue.Open,
                    )
                    if (play) haptics.threshold()
                }
        }
        // パネルが少しでも見えているか（バーチャルオフィスを、閉じているあいだ止めるため）。値が変わったときだけ再構成する
        val panelVisible by remember(drawerState, drawerWidthPx) {
            androidx.compose.runtime.derivedStateOf {
                val offset = drawerState.currentOffset
                drawerState.targetValue == DrawerValue.Open || (!offset.isNaN() && drawerWidthPx > 0f && offset > -drawerWidthPx + 1f)
            }
        }
        // 送って待っているあいだに応答が終わったら 1 回だけ鳴らす（画面に触れたら取り消す。AGENTS.md 2.12）
        val replyWaiter = rememberReplyWaiter()
        ReplyDoneHaptics(replyWaiter, state.currentSessionKey, state.chat?.running == true, state.chat?.error)
        DismissibleNavigationDrawer(
            drawerState = drawerState,
            modifier = Modifier.replyWaiterTouches(replyWaiter),
            drawerContent = {
                // 全画面のサイドパネル（Gemini 型）。開くと画面いっぱいまで広がる
                SidePanel(
                    connection = state.connection,
                    agents = state.sidebarAgents,
                    selectedAgentId = state.selectedAgentId,
                    onSelectAgent = actions.selectAgent,
                    sessionsByAgent = state.sessionsByAgent,
                    selectedSessionKey = state.currentSessionKey,
                    timeLabel = timeLabel,
                    onClose = { scope.launch { drawerState.close() } },
                    onNewSession = {
                        actions.newChat()
                        scope.launch { drawerState.close() }
                    },
                    onSelectSession = { session ->
                        actions.selectSession(session)
                        scope.launch { drawerState.close() }
                    },
                    // 会話の検索は専用の画面で（サイドパネルの中は狭くて見づらい。マスター指定 2026-12-02）
                    onOpenSearch = navigation.openSearch?.let { open ->
                        { scope.launch { drawerState.close() }; open() }
                    },
                    onRename = actions.rename,
                    onArchive = actions.archive,
                    onDelete = actions.delete,
                    onOpenAutomations = { agent -> scope.launch { drawerState.close() }; navigation.openAutomations(agent) },
                    onOpenSettings = { scope.launch { drawerState.close() }; navigation.openSettings() },
                    onOpenAgentSettings = { agent -> scope.launch { drawerState.close() }; navigation.openAgentSettings(agent.id) },
                    groupingByAgent = grouping,
                    onGroupingChange = actions.setGrouping,
                    onTogglePin = { actions.setPinned(it, !it.pinned) },
                    loadBranches = actions.loadBranches,
                    onCreateWorktree = { session, name, base, fork ->
                        scope.launch { drawerState.close() }
                        actions.createWorktree(session, name, base, fork)
                    },
                    // 看板も中身も、少し下から浮き上がる
                    liftRange = PANEL_FLOAT,
                    panelVisible = panelVisible,
                    contentLift = {
                        val offset = revealOffset()
                        if (offset.isNaN() || drawerWidthPx <= 0f) 0f else (-offset / drawerWidthPx).coerceIn(0f, 1f) * panelFloatPx
                    },
                    // 引き出しの奥行き（Gemini 型。マスター指定 2026-11-26）: パネルは横に動かさず、会話の下に最初から置いてあるように
                    // その場に留める（部品が左へずらす分を打ち消す）。引き出すにつれて少し下から浮き上がり、背景色（surface）のもやが晴れる。
                    // 開き具合は描画の中だけで読む（再構成もレイアウトも起こさない。AGENTS.md 2.8）
                    modifier = Modifier
                        .graphicsLayer {
                            val offset = drawerState.currentOffset
                            if (offset.isNaN() || size.width <= 0f) return@graphicsLayer
                            translationX = -offset.coerceAtMost(0f)
                            // 部品はパネルを会話より上に描くので、その場に留めると会話を覆ってしまう（会話が右へずれる動きが
                            // 見えず、いきなり全面に出ていた）。会話が退いた左側の幅だけを描き、そこだけ押せるようにする。
                            // 閉じているときは幅 0 で、会話への操作を邪魔しない
                            clip = true
                            shape = RevealedWidthShape((size.width + offset).coerceIn(0f, size.width))
                        }
                        .drawWithContent {
                            drawContent()
                            val offset = revealOffset()
                            val shown = if (offset.isNaN() || size.width <= 0f) 0f else (1f + offset / size.width).coerceIn(0f, 1f)
                            val veil = (1f - shown) * PANEL_VEIL_MAX
                            if (veil > 0f) drawRect(panelVeil, alpha = veil)
                        },
                )
            },
        ) {
            val listState = key(state.currentSessionKey) { rememberLazyListState() }
            val titleBarState = key(state.currentSessionKey) { rememberTopAppBarState() }
            val titleBarScroll = TopAppBarDefaults.enterAlwaysScrollBehavior(
                state = titleBarState,
                snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            )
            Scaffold(
                containerColor = jp.miyavi.android.sumahoclaw.core.designsystem.chatBackgroundColor(),
                topBar = {
                    Column {
                        SessionTitleBar(
                            hazeState = hazeState,
                            scrollBehavior = titleBarScroll,
                            state = state,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            navigation = navigation,
                            onSessionAction = { sessionAction = it },
                            onTogglePin = { state.currentSession?.let { actions.setPinned(it, !it.pinned) } },
                            onOpenSearch = onOpenSearch,
                            loadDiffSummary = actions.loadDiffSummary,
                            // デバッグ版だけ: 初回の案内をもう一度流す（リリース版からは外した。マスター指定 2026-11-26）
                            onDebugPanelHint = if (jp.miyavi.android.sumahoclaw.BuildConfig.DEBUG) playPanelHint else null,
                        )
                        ConnectionBanner(
                            if (offlinePlaceholder) connected ?: ConnectionState.NotConfigured else state.connection,
                            actions.reconnect,
                            Modifier.padding(top = Spacing.s).align(Alignment.CenterHorizontally),
                        )
                    }
                },
                bottomBar = {
                    // 入力欄の後ろの帯は透明（会話がそのまま見える）。入力欄は影で少し浮かせる
                    Box(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).imePadding(),
                            contentAlignment = Alignment.Center,
                        ) {
                            // 使えないあいだは入力欄ごと淡くする（押せそうに見せない）
                            val composerAlpha by androidx.compose.animation.core.animateFloatAsState(
                                if (canReply) 1f else jp.miyavi.android.sumahoclaw.core.designsystem.DisabledAlpha,
                                MaterialTheme.motionScheme.defaultEffectsSpec(),
                                label = "composerAlpha",
                            )
                            if (search != null && searchActions != null) {
                                ChatSearchBar(
                                    hazeState = hazeState,
                                    search = search,
                                    actions = searchActions,
                                    modifier = Modifier.widthIn(max = Dimens.composerMaxWidth).padding(horizontal = Spacing.l, vertical = Spacing.s),
                                )
                            } else ComposerPill(
                                hazeState = hazeState,
                                state = composer,
                                slashCommands = slashCommands,
                                hasQuestion = hasQuestion,
                                onOpenQuestion = onOpenQuestion,
                                running = state.chat?.running == true,
                                enabled = canReply,
                                focusRequester = composerFocus,
                                replyAgent = (state.currentSession?.agentId ?: state.selectedAgentId)?.let { id -> state.agents.agents.firstOrNull { it.id == id } },
                                onCancelReply = actions.cancelReply,
                                voice = voice,
                                model = model,
                                contextFraction = state.currentSession?.contextFraction,
                                onOpenSession = { showSessionSheet = true },
                                effort = effortLevel,
                                permission = agent?.let { a ->
                                    jp.miyavi.android.sumahoclaw.feature.chat.composer.PermissionControl(
                                        value = permission,
                                        saving = pendingOf(SessionSetting.PERMISSIONS) != null,
                                        savedTick = savedTick(SessionSetting.PERMISSIONS),
                                        enabled = canEdit && state.currentSession?.permissionModePending != true,
                                        options = jp.miyavi.android.sumahoclaw.feature.chat.composer.settingOptions(
                                            SessionSetting.PERMISSIONS, a, state.currentSession, composer.sessionOptions, canSelectFull, catalog = null,
                                        ).orEmpty(),
                                        onSelect = { value -> actions.updateSetting(SessionSetting.PERMISSIONS, value) },
                                    )
                                },
                                pending = state.chat?.queuedInputs.orEmpty(),
                                onCancelPending = actions.cancelPending,
                                onRestorePending = actions.restorePending,
                                onTextChange = actions.textChange,
                                onPickPhotos = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                // 写真は別の項目なので、ファイルは文書の種類に絞る（*/* だとピッカーの「最近」が写真で埋まる。マスター指定 2026-11-24）
                                onPickFiles = { pickFile.launch(DOCUMENT_MIME_TYPES) },
                                onRemoveImage = actions.removeImage,
                                onOpenText = { openedText = it.id },
                                onRemoveText = actions.removeText,
                                onPasteLongText = actions.addPastedText,
                                onPasteImage = actions.addImage,
                                onOpenImage = { attachments, index ->
                                    // ファイルは並びから外し、押した画像の位置を数え直す
                                    val images = attachments.filter { it.image.isImage }
                                    openedImage = jp.miyavi.android.sumahoclaw.feature.chat.message.ImageGallery(
                                        images.map { MessagePart.Image(url = null, base64 = it.image.base64, mimeType = it.image.mimeType) },
                                        images.indexOf(attachments[index]).coerceAtLeast(0),
                                    )
                                },
                                // 送ったらキーボードを閉じて、応答を読めるようにする（マスター指定 2026-11-26）
                                onSend = {
                                    keyboard?.hide()
                                    focusManager.clearFocus()
                                    replyWaiter.sent(state.currentSessionKey)
                                    actions.send()
                                },
                                onStop = actions.stop,
                                modifier = Modifier.widthIn(max = Dimens.composerMaxWidth).padding(horizontal = Spacing.l, vertical = Spacing.s)
                                    .graphicsLayer { alpha = composerAlpha },
                            )
                        }
                    }
                },
                snackbarHost = { GlassSnackbarHost(snackbar) },
            ) { padding ->
                // 会話は入力欄の裏まで描き、最後の行は入力欄の上に来るよう下の余白で押し上げる
                Box(Modifier.fillMaxSize()) {
                    val linkActions = jp.miyavi.android.sumahoclaw.feature.chat.message.rememberLinkActions(snackbar)
                    CompositionLocalProvider(
                        LocalUriHandler provides uriHandler,
                        jp.miyavi.android.sumahoclaw.feature.chat.message.LocalLinkActions provides linkActions,
                        // コード・文章のブロックのコピーも、応答のコピーと同じく Snackbar で知らせる
                        jp.miyavi.android.sumahoclaw.feature.chat.message.LocalMarkdownCopy provides { text: String ->
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))
                                snackbar.showSnackbar(copied)
                            }
                        },
                    ) {
                        // 文字を選んだときのメニューの「プロンプトに入力」（このアプリの中だけ）
                        jp.miyavi.android.sumahoclaw.feature.chat.message.PromptFromSelection(
                            onInsert = { text ->
                                // 引用のタイルにする（本文には混ぜない。マスター指定 2026-11-26）
                                if (canReply) {
                                    actions.addQuote(text)
                                    if (composerFocus.requestFocus()) keyboard?.show()
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                        MessageList(
                            onLoadOlder = actions.loadOlder,
                            onFillGap = actions.fillGap,
                            onLoadNewer = actions.loadNewer,
                            searchQuery = search?.query?.takeIf { search.target != null },
                            searchTarget = search?.target,
                            searchRevealTick = search?.revealTick ?: 0,
                            newSessionCwd = composer.newSessionCwd,
                            onPickFolder = { pickingFolder = true },
                            onReconnect = actions.reconnect,
                            state = state,
                            listState = listState,
                            contentPadding = PaddingValues(
                                start = Spacing.l,
                                end = Spacing.l,
                                top = padding.calculateTopPadding() + Spacing.s,
                                bottom = padding.calculateBottomPadding() + Spacing.s,
                            ),
                            onCopy = { text ->
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))
                                    snackbar.showSnackbar(copied)
                                }
                            },
                            onReuse = if (canReply) { text ->
                                actions.reuse(text)
                                if (composerFocus.requestFocus()) keyboard?.show()
                            } else null,
                            // 返信（マスター指定 2026-12-11）: 入力欄の上の端に返信先の帯を出し、入力欄へ
                            onReply = if (canReply) { id, text ->
                                actions.reply(id, text)
                                if (composerFocus.requestFocus()) keyboard?.show()
                            } else null,
                            onOpenImage = { openedImage = it },
                            onOpenVideo = { openedVideo = it },
                            onRetry = actions.retryHistory,
                            hazeState = hazeState,
                            // 浮くボタンだけの頭は折りたたまない。TopAppBar の無いスクロールの連携を付けると、
                            // 高さの上限が決まらないままスクロールを全部吸い込んで、一覧が動かなくなるため
                            modifier = Modifier.fillMaxSize(),
                        )
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding())) {
                        ScrollToBottomButton(listState, hazeState, detached = state.chat?.detached == true, onReturnToLatest = actions.returnToLatest)
                    }
                    if (linkBubbles != null) key(bubbleKey) {
                        jp.miyavi.android.sumahoclaw.feature.chat.message.LinkBubbleLayer(
                            url = bubbleUrl,
                            hazeState = hazeState,
                            padding = padding,
                            place = bubblePlace,
                            onPlaceChange = { place ->
                                bubblePlace = place
                                linkBubbles.putPlace(place)
                            },
                            onOpen = { url -> webUri(url)?.let(openLink) ?: linkError() },
                            onCopy = linkActions.copy,
                            onDismiss = {
                                bubbleKey?.let(linkBubbles::remove)
                                bubbleUrl = null
                            },
                        )
                    }
                }
            }
        }
        // 案内の重ね（スポットライト型）。会話側（右の 2/3）だけを沈めて操作を受け止め、のぞいたパネル（左の 1/3）は
        // 明るいまま触れる（引き出せば了解とみなす）。説明はパネルとの境目の近くに浮かせる
        BackHandler(enabled = hintOverlay) { hintAckSignal?.complete(Unit) }
        AnimatedVisibility(
            visible = hintOverlay,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(1f - PANEL_HINT_FRACTION)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = PANEL_HINT_SCRIM))
                        // 下の会話には触れさせない（押しても消さない。読まずに消えるのを防ぐ）
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    jp.miyavi.android.sumahoclaw.core.designsystem.GlassPanel(
                        hazeState = hazeState,
                        fixedOpacity = jp.miyavi.android.sumahoclaw.core.designsystem.MENU_OPACITY,
                        modifier = Modifier.padding(horizontal = Spacing.l),
                    ) {
                        Column(
                            Modifier.padding(start = Spacing.xl, end = Spacing.m, top = Spacing.l, bottom = Spacing.s),
                            verticalArrangement = Arrangement.spacedBy(Spacing.s),
                        ) {
                            Text(
                                hintText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(end = Spacing.s).semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            TextButton(
                                onClick = { hintAckSignal?.complete(Unit) },
                                modifier = Modifier.align(Alignment.End),
                            ) { Text(hintAck) }
                        }
                    }
                }
            }
        }
        ImageOverlay(gallery = openedImage, onDismiss = { openedImage = null })
        key(imageSource) {
            jp.miyavi.android.sumahoclaw.feature.chat.message.DocumentOverlay(openedDocument, onDismiss = { openedDocument = null })
        }
        composer.texts.firstOrNull { it.id == openedText }?.let { item ->
            val editorContext = androidx.compose.ui.platform.LocalContext.current
            TextAttachmentSheet(
                item = item,
                hazeState = hazeState,
                // コピーしたテキストはエディターで直せる（spec 008 US5。保存するとタイルの中身が変わる）
                onEdit = if (item.kind == jp.miyavi.android.sumahoclaw.feature.chat.PendingText.Kind.PASTE) {
                    {
                        openedText = null
                        editorContext.openEditor(
                            EditTarget.PastedText(state.currentSessionKey ?: "new", item.id),
                            HandoffContent.Text(item.text),
                        )
                    }
                } else null,
                onExpand = { openedText = null; actions.expandText(item.id) },
                onRemove = { openedText = null; actions.removeText(item.id) },
                onDismiss = { openedText = null },
            )
        }
        val current = state.currentSession
        when (sessionAction) {
            SessionAction.RENAME -> if (current != null) SessionRenameDialog(current.title.orEmpty(), onDismiss = { sessionAction = null }) {
                sessionAction = null
                actions.rename(current, it)
            }
            SessionAction.DIFF -> if (current != null) SessionDiffSheet(current, hazeState, actions.loadDiff) { sessionAction = null }
            SessionAction.WORKTREE -> if (current != null) {
                WorktreeSheet(current, onDismiss = { sessionAction = null }, loadBranches = actions.loadBranches) { name, base, fork ->
                    sessionAction = null
                    actions.createWorktree(current, name, base, fork)
                }
            }
            SessionAction.FINISH -> if (current != null) {
                FinishWorktreeSheet(
                    session = current,
                    hazeState = hazeState,
                    loadDiffSummary = actions.loadDiffSummary,
                    onDismiss = { sessionAction = null },
                    onMerge = { request -> sessionAction = null; actions.mergeAndFinishWorktree(current, request) },
                    onDiscard = { sessionAction = null; actions.finishWorktree(current) },
                )
            }
            null -> Unit
        }
        if (pickingFolder) {
            FolderPickerSheet(
                hazeState = hazeState,
                current = composer.newSessionCwd,
                load = actions.loadFolderCandidates,
                listDir = actions.listDir,
                onPick = { pickingFolder = false; actions.setNewSessionCwd(it) },
                onDismiss = { pickingFolder = false },
            )
        }
        openedVideo?.let { VideoPreviewSheet(it, hazeState) { openedVideo = null } }
        if (showSessionSheet) {
            ComposerSessionSheet(
                hazeState = hazeState,
                agent = agent,
                session = state.currentSession,
                model = model,
                effort = effort,
                permission = permission,
                draftOptions = composer.sessionOptions,
                availability = SettingAvailability(
                    model = canEdit && canLoadModels,
                    effort = canEdit && (canLoadModels || agent?.thinkingLevels?.isNotEmpty() == true),
                    permissions = canEdit && state.currentSession?.permissionModePending != true,
                ),
                canSelectFull = canSelectFull,
                loadModels = actions.loadModels,
                loadUsage = actions.loadUsage,
                loadContext = actions.loadContext,
                loadHostStats = actions.loadHostStats,
                cache = actions.sheetCache,
                saving = pendingSetting?.first,
                savedTick = ::savedTick,
                onSelect = { setting, value -> actions.updateSetting(setting, value) },
                onDismiss = { showSessionSheet = false },
            )
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionTitleBar(
    hazeState: dev.chrisbanes.haze.HazeState,
    scrollBehavior: TopAppBarScrollBehavior,
    state: ChatScreenState,
    onOpenDrawer: () -> Unit,
    navigation: ChatNavigation,
    onSessionAction: (SessionAction) -> Unit = {},
    onTogglePin: () -> Unit = {},
    loadDiffSummary: suspend (jp.miyavi.android.sumahoclaw.core.data.SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.SessionDiff? = { null },
    onDebugPanelHint: (() -> Unit)? = null,
    onOpenSearch: () -> Unit = {},
) {
    // 試し（マスター指定 2026-11-23）: 帯のガラスをやめ、サイドパネルと同じ「SumahoClaw」のガラスのピルと、
    // ファイル・ターミナル・⋮ の丸いガラスのボタンだけを浮かせる。ピルを押すとサイドパネルが開く
    // 上端のフェード: 会話を背景色へ溶かし、ステータスバーとボタンを読みやすくする
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarFade(jp.miyavi.android.sumahoclaw.core.designsystem.chatBackgroundColor())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = Spacing.m, end = Spacing.m, top = Spacing.s, bottom = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
    ) {
        // 右に「SumahoClaw」のピルだけ（⋮ の代わり。押すとメニュー。右寄せはマスター指定 2026-11-24）。
        // サイドパネルは左端からのスワイプで開く（≡ は置かない。マスター指定 2026-11-23）
        val key = state.currentSessionKey
        val agentId = state.selectedAgentId
        val pillAgent = state.currentSession?.agentId?.let { id -> state.agents.agents.firstOrNull { it.id == id } }
            ?: state.selectedAgent
        val menuLabel = stringResource(R.string.session_more_cd)
        GlassPill(hazeState = hazeState, contentPadding = PaddingValues(0.dp)) {
            SessionMoreMenu(
                session = state.currentSession,
                onAction = onSessionAction,
                onTogglePin = onTogglePin,
                loadDiffSummary = loadDiffSummary,
                onDebugPanelHint = onDebugPanelHint,
                onOpenFiles = if (key != null && agentId != null) ({ navigation.openFiles(key, agentId) }) else null,
                onOpenTerminal = { navigation.openTerminal(key, agentId, state.currentSession?.cwd) },
                onOpenHistory = if (key != null) ({ state.currentSession?.cwd?.let { navigation.openHistory(key, agentId, it) } }) else null,
                historyAvailable = navigation.historyAvailable,
                onOpenSearch = if (key != null) onOpenSearch else null,
                onOpenAgentSettings = pillAgent?.let { agent -> { navigation.openAgentSettings(agent.id) } },
                anchor = { onClick ->
                    Row(
                        Modifier
                            .clickable(onClickLabel = menuLabel, onClick = onClick)
                            .heightIn(min = Dimens.floatingButtonSize)
                            // 2 段の文字の上下にも余白。区切り線のぶん、区切りの無いときより 4dp ずつ削って同じ高さにする（マスター指定 2026-12-01）
                            .padding(start = Spacing.s, end = Spacing.l, top = Spacing.xs, bottom = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 会話の相手のエージェントの顔（マスター指定 2026-12-07。以前はアプリのマスコット）。
                        // 作業中のアメーバは出さない（マスター指定 2026-12-07。作業中は考え中の表示で分かる）
                        AgentAvatar(
                            agent = pillAgent,
                            size = Dimens.sessionPillFace,
                            busy = false,
                        )
                        // 2 段: 上に「SumahoClaw」、下にセッション名（1 段小さい字。マスター指定 2026-12-01）
                        PillTitle(
                            title = pillAgent?.name ?: stringResource(R.string.app_name),
                            sessionName = state.currentSession?.title ?: stringResource(R.string.session_untitled),
                            modifier = Modifier.padding(start = Spacing.xs),
                        )
                    }
                },
            )
        }
    }
}



/**
 * 右上のピルの文字。上にエージェント名（マスター指定 2026-12-07。以前は「SumahoClaw」）、下にセッション名
 * （1 段小さい `titleSmall`・`onSurfaceVariant`）。幅は 2 段の長い方に合わせ、[Dimens.sessionPillTextMaxWidth] まで
 * （エージェント名に合わせる形を試し、短い名前でセッション名が読めなくなったので戻した。マスター指定 2026-12-07）。
 * 入りきらない段は右端を透明へ溶かして切る（省略記号にしない。`docs/design/screens.md` のグラデーション禁止の例外）。
 */
@Composable
internal fun PillTitle(title: String, sessionName: String, modifier: Modifier = Modifier) {
    androidx.compose.ui.layout.Layout(
        modifier = modifier.widthIn(max = Dimens.sessionPillTextMaxWidth),
        content = {
            // 段と段の間を詰める: 上の段は行の下の余白を、下の段は行の上の余白を落とす（マスター指定 2026-12-01）
            FadingLine(
                title,
                MaterialTheme.typography.titleMedium.copy(lineHeightStyle = PillUpperLine, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                MaterialTheme.colorScheme.onSurface,
            )
            // 段の間の区切り（右へ溶ける線。マスター指定 2026-12-01）
            PillDivider()
            FadingLine(sessionName, MaterialTheme.typography.titleSmall.copy(lineHeightStyle = PillLowerLine), MaterialTheme.colorScheme.onSurfaceVariant)
        },
    ) { measurables, constraints ->
        // 幅は 2 段の長い方（上限まで）。区切りはその幅いっぱい
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = maxOf(measurables[0].maxIntrinsicWidth(Int.MAX_VALUE), measurables[2].maxIntrinsicWidth(Int.MAX_VALUE))
            .coerceAtMost(loose.maxWidth)
        val line = androidx.compose.ui.unit.Constraints.fixedWidth(width)
        val top = measurables[0].measure(line)
        val divider = measurables[1].measure(line)
        val name = measurables[2].measure(line)
        // 段の間は PILL_DIVIDER_GAP だけあけ、線はその真ん中に置く（線の太さも間に含める）
        val gap = PILL_DIVIDER_GAP.roundToPx()
        layout(width, top.height + gap + name.height) {
            top.place(0, 0)
            divider.place(0, top.height + (gap - divider.height) / 2)
            name.place(0, top.height + gap)
        }
    }
}

/**
 * 段の間の区切り。左から右へ透明へ溶ける細い線で、両端は丸める（セッション名の右端の溶け方とそろえる。
 * マスター指定 2026-12-01。`docs/design/screens.md` のグラデーション禁止の例外）。
 */
@Composable
private fun PillDivider() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxWidth()
            .height(Dimens.pillDivider)
            .drawBehind {
                drawRoundRect(
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(0f to color, 1f to Color.Transparent),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                )
            },
    )
}

/** 1 行に収め、はみ出すときだけ右端を透明へ溶かす。 */
@Composable
private fun FadingLine(text: String, style: androidx.compose.ui.text.TextStyle, color: Color) {
    var overflow by remember(text) { mutableStateOf(false) }
    Text(
        text,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        onTextLayout = { overflow = it.hasVisualOverflow },
        modifier = Modifier.fadeEndOnOverflow({ overflow }, PILL_TITLE_FADE),
    )
}

/** ピルのセッション名を溶かす幅。 */
private val PILL_TITLE_FADE = Spacing.xl

/** ピルの 2 段の間（区切り線を真ん中に置く）。 */
private val PILL_DIVIDER_GAP = Spacing.s

/** ピルの 2 段の行の高さの余白の落とし方（上の段は下を、下の段は上を落とす）。 */
private val PillUpperLine = androidx.compose.ui.text.style.LineHeightStyle(
    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
    trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.LastLineBottom,
)
private val PillLowerLine = androidx.compose.ui.text.style.LineHeightStyle(
    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
    trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.FirstLineTop,
)

/**
 * Gateway につながっていないときの新しい会話の画面。淡いマスコットと状態の一言。つなぎ直している間は読み込みの表示、
 * 止まっていれば「接続し直す」（マスター指定 2026-11-25）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OfflinePlaceholder(
    connection: ConnectionState,
    agents: jp.miyavi.android.sumahoclaw.core.data.AgentsState,
    onReconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val connected = connection is ConnectionState.Connected
    // つながったがエージェントを読めなかった: つなぎ直して読み直す
    val agentsFailed = connected && !agents.loading && agents.agents.isEmpty()
    val trying = !agentsFailed && (
        connected || connection is ConnectionState.Connecting || connection is ConnectionState.Reconnecting ||
            connection is ConnectionState.Restarting || connection is ConnectionState.AwaitingApproval ||
            // 休んでいた接続は、前に戻るとすぐつなぎ直す
            connection is ConnectionState.Paused
        )
    Column(
        modifier.padding(horizontal = Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Image(
            painter = painterResource(R.drawable.launcher_mascot_foreground),
            contentDescription = null,
            modifier = Modifier.size(Dimens.offlineMascot).graphicsLayer { alpha = jp.miyavi.android.sumahoclaw.core.designsystem.DisabledAlpha },
        )
        Text(
            stringResource(
                when {
                    agentsFailed -> R.string.offline_agents_failed
                    connected -> R.string.panel_loading_agents
                    trying -> R.string.offline_connecting
                    else -> R.string.offline_unreachable
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        // つながっていないときだけ、使えない理由を添える（読み込み中は待てば使える）
        if (!connected) {
            Text(
                stringResource(R.string.offline_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (trying) LoadingIndicator() else TextButton(onClick = onReconnect) { Text(stringResource(R.string.connection_reconnect)) }
    }
}

/** 再接続中などの控えめな表示（Edge Cases）。接続済みのときは出さない。 */
@Composable
private fun ConnectionBanner(connection: ConnectionState, onReconnect: () -> Unit, modifier: Modifier = Modifier) {
    val text = when (connection) {
        is ConnectionState.Reconnecting, ConnectionState.Connecting, ConnectionState.Paused -> stringResource(R.string.connection_reconnecting)
        ConnectionState.Restarting -> stringResource(R.string.connection_restarting)
        ConnectionState.Disconnected -> stringResource(R.string.connection_offline)
        is ConnectionState.Failed -> stringResource(R.string.connection_auth_expired)
        else -> null
    }
    // Snackbar と同じ透過のピル（Gerbil の GlassSnackbarHost の形）。読みやすさのため不透明度 80%（マスター指定 2026-11-24）
    val hazeState = jp.miyavi.android.sumahoclaw.core.designsystem.LocalScreenHazeState.current
    // 消える動きのあいだも文字を残す
    var shownText by remember { mutableStateOf(text.orEmpty()) }
    if (text != null) shownText = text
    AnimatedVisibility(visible = text != null, enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()), exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()), modifier = modifier) {
        jp.miyavi.android.sumahoclaw.core.designsystem.ProvideGlassEnvironment {
            val shape = CircleShape
            Row(
                Modifier
                    .padding(horizontal = Spacing.l)
                    .widthIn(max = Dimens.maxReadingWidth)
                    .then(
                        if (hazeState != null) Modifier.hazeSurface(hazeState, shape, jp.miyavi.android.sumahoclaw.core.designsystem.NOTICE_OPACITY)
                        else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, shape),
                    )
                    .clip(shape)
                    .heightIn(min = Dimens.minTouchTarget)
                    .padding(start = Spacing.xl, end = if (connection is ConnectionState.Connecting) Spacing.xl else Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    shownText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false).padding(vertical = Spacing.m),
                )
                if (connection !is ConnectionState.Connecting) {
                    TextButton(onClick = onReconnect) { Text(stringResource(R.string.connection_reconnect)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MessageList(
    state: ChatScreenState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onCopy: (String) -> Unit,
    onReuse: ((String) -> Unit)? = null,
    /** エージェントの発言に返信する（元の発言の id と、つながった応答なら全文）。返信できなければ null。 */
    onReply: ((String, String) -> Unit)? = null,
    onOpenImage: (jp.miyavi.android.sumahoclaw.feature.chat.message.ImageGallery) -> Unit,
    onOpenVideo: (String) -> Unit,
    onRetry: () -> Unit,
    hazeState: dev.chrisbanes.haze.HazeState,
    newSessionCwd: String? = null,
    onPickFolder: () -> Unit = {},
    onReconnect: () -> Unit = {},
    /** 古いメッセージを読み足す（true は押しての再試行）。 */
    onLoadOlder: (Boolean) -> Unit = {},
    onFillGap: (String) -> Unit = {},
    /** 検索で飛んだ先の窓から、新しい方へ読み進める。 */
    onLoadNewer: (retry: Boolean) -> Unit = {},
    /** 検索の語（当たったメッセージの一致に色を付ける）。 */
    searchQuery: String? = null,
    /** 検索で当たったメッセージ（そこへスクロールする）。 */
    searchTarget: String? = null,
    searchRevealTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    // 透かす元は会話の中身だけ（高速スクロールの吹き出しは透かす側なので、元に含めない）
    val sourceModifier = modifier.hazeSource(hazeState)
    val chat = state.chat
    // 行のまとめは ViewModel でメインスレッドの外で作る（変わっていない行は前と同じインスタンス）
    val rows = state.rows
    // 新しい順に並べる。作り直すと項目の中身の関数が毎回変わり、表示済みの行まで組み直すので覚えておく
    val latestFirst = remember(rows) { rows.asReversed() }
    // 一番古い行だけ上の余白を付けない。位置（index）で比べると、1 件増えるたびに全部の行の index がずれて組み直しになる
    val oldestKey = rows.firstOrNull()?.key
    // ほかの会話から届いた吹き出しの送り元は、エージェントの顔と表示名で出す
    val agentsById = remember(state.agents.agents) { state.agents.agents.associateBy { it.id } }
    // 自動化の結果（announce）の送り元は、ジョブの名前で出す。会話に出ている自動化の名前を、知らなければ読む
    val sessionAgentId = remember(state.currentSessionKey) {
        state.currentSessionKey?.split(':')?.takeIf { it.size >= 2 && it[0] == "agent" }?.get(1)
    }
    val automationLabels = LocalAutomationLabels.current
    val loadAutomationLabels = LocalAutomationLabelLoader.current
    val resultJobs = remember(rows) { rows.flatMap { row -> row.items.mapNotNull { it.message.automationJobId } }.toSet() }
    LaunchedEffect(sessionAgentId, resultJobs) {
        if (sessionAgentId != null && resultJobs.isNotEmpty()) loadAutomationLabels(sessionAgentId, resultJobs)
    }
    val live = chat?.live
    val liveText = live?.text.orEmpty()
    when {
        // 新しい会話で Gateway につながっていない: ローカルで何かできそうに見せない（作業フォルダの選択も出さない）
        state.currentSessionKey == null && !state.readyForNewChat -> Box(sourceModifier, contentAlignment = Alignment.Center) {
            OfflinePlaceholder(state.connection, state.agents, onReconnect, Modifier.padding(contentPadding))
        }
        state.currentSessionKey == null || (chat != null && !chat.loading && !chat.running && rows.isEmpty() && live == null) -> {
            Box(sourceModifier, contentAlignment = Alignment.Center) {
                Column(Modifier.padding(contentPadding), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.chat_empty_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 新しいセッションでは、作業フォルダを選べる（最初の 1 通で作られる）
                    if (state.currentSessionKey == null) {
                        androidx.compose.material3.AssistChip(
                            onClick = onPickFolder,
                            label = {
                                Text(
                                    newSessionCwd?.substringAfterLast('/')?.ifEmpty { newSessionCwd } ?: stringResource(R.string.new_session_folder_default),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_huge_folder), contentDescription = null, modifier = Modifier.size(Dimens.smallIcon)) },
                            modifier = Modifier.padding(top = Spacing.l).widthIn(max = Dimens.settingMenuMaxWidth)

                        )
                    }
                }
            }
        }
        chat == null || (chat.loading && rows.isEmpty()) -> Box(sourceModifier, contentAlignment = Alignment.Center) { LoadingIndicator() }
        chat.error != null && rows.isEmpty() -> Box(sourceModifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.chat_load_failed), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            }
        }
        // 右端の高速スクロールバー。古い方へ一気に戻れる。吹き出しはその位置の日時
        else -> {
        // 上の端に近づいたら古い分を読み足す（Web と同じく遡れる。日次リセットより前も Gateway に残っている）。
        // 読み足した行は一覧の上に足すだけで、キーが変わらないので読んでいる位置は動かない
        val nearOldest by remember(listState) {
            androidx.compose.runtime.derivedStateOf {
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                info.totalItemsCount > 0 && last >= info.totalItemsCount - 1 - OLDER_PREFETCH_ROWS
            }
        }
        val canLoadOlder = chat.hasOlder && !chat.loadingOlder && !chat.olderFailed
        LaunchedEffect(nearOldest, canLoadOlder) { if (nearOldest && canLoadOlder) onLoadOlder(false) }
        // 検索で飛んだ先の窓では、下の端に近づいたら新しい方へ読み進める（末尾に追いついたら最新とつながる）
        val nearNewest by remember(listState) {
            androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex <= NEWER_PREFETCH_ROWS }
        }
        val canLoadNewer = chat.detached && chat.hasNewer && !chat.loadingNewer && !chat.newerFailed
        LaunchedEffect(nearNewest, canLoadNewer) { if (nearNewest && canLoadNewer) onLoadNewer(false) }
        // 検索で当たったメッセージへ送る（押した移動なので動かす。遠ければ LazyColumn が途中を飛ばす）
        // 行は ViewModel が裏で組むので、読み足した直後はまだ無いことがある。行がそろったときに 1 回だけ送る
        var scrolledTick by remember(listState) { mutableIntStateOf(0) }
        LaunchedEffect(searchTarget, searchRevealTick, latestFirst) {
            val target = searchTarget ?: return@LaunchedEffect
            if (scrolledTick == searchRevealTick) return@LaunchedEffect
            val index = latestFirst.indexOfFirst { row -> row.items.any { it.message.id == target } }
            if (index < 0) return@LaunchedEffect
            scrolledTick = searchRevealTick
            listState.animateScrollToItem(index + 1)
        }
        // 返信先の元の発言へ移り、一瞬光らせる（押した移動なので動かす）。読み込んでいない古い発言なら何もしない
        val listScope = rememberCoroutineScope()
        var flash by remember(listState) { mutableStateOf<Pair<String, Int>?>(null) }
        val openReplySource: (String) -> Unit = { id ->
            val index = latestFirst.indexOfFirst { row -> row.items.any { it.message.id == id } }
            if (index >= 0) {
                flash = id to ((flash?.second ?: 0) + 1)
                listScope.launch { listState.animateScrollToItem(index + 1) }
            }
        }
        FastScroller(
            listState = listState,
            itemCount = latestFirst.size + 1 + (if (chat.hasOlder) 1 else 0),
            label = { index -> if (index == 0) null else latestFirst.getOrNull(index - 1)?.last?.timeLabel },
            hazeState = hazeState,
            reverseLayout = true,
            topInset = contentPadding.calculateTopPadding(),
            bottomInset = contentPadding.calculateBottomPadding(),
            modifier = modifier,
        ) {
        // 生成中の末尾のツールの実行は別の行にせず、考え中の表示の頭にアイコンと件数で出す（行を分けると間が空きすぎた。マスター指定 2026-12-07）。
        // 応答が届いて行が応答の行になれば、今までどおり吹き出しの下の 1 行に移る
        val liveShown = !chat.detached && (chat.running || liveText.isNotBlank())
        val liveToolsRow = latestFirst.firstOrNull()?.takeIf { liveShown && it.toolsOnly }
        // 生成中の応答が、いちばん新しい応答と同じ実行の続きか（つないで見せる。マスター指定 2026-12-08）
        val liveRunId = chat.live?.runId ?: chat.activeRunId
        val liveContinues = liveShown && liveText.isNotBlank() && liveRunId != null &&
            latestFirst.firstOrNull { !it.toolsOnly }?.let { it.contentType == ChatRow.CONTENT_REPLY && it.last.message.runId == liveRunId } == true
        val liveContinuedRow = if (liveContinues) latestFirst.firstOrNull { !it.toolsOnly } else null
        // つないだら、前の応答までのツールの実行も生成中の応答の下の 1 行にまとめる
        val liveTools = remember(liveContinuedRow, liveToolsRow) {
            val chained = liveContinuedRow?.let { row -> row.chain.tools.ifEmpty { row.tools + row.last.message.parts.filterIsInstance<MessagePart.ToolCall>() } }.orEmpty()
            chained + liveToolsRow?.tools.orEmpty()
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            contentPadding = contentPadding,
            reverseLayout = true,
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 末尾のキーを固定し、生成中の行が伸びても同じレイアウトで下端に留める。
            // 履歴へスクロールしていれば LazyColumn がその行のキーと位置を維持する。
            item(key = "chat-tail") {
                Column(Modifier.widthIn(max = Dimens.maxReadingWidth).fillMaxWidth()) {
                    // 検索で飛んだ先の窓では、末尾の生成中・未読を出さない（古い会話の続きに見えてしまうため）。下の端では新しい方を読み込み中に
                    if (chat.detached) {
                        if (chat.hasNewer) Box(Modifier.fillMaxWidth().padding(top = Spacing.l), contentAlignment = Alignment.Center) {
                            if (chat.newerFailed) {
                                TextButton(onClick = { onLoadNewer(true) }) { Text(stringResource(R.string.chat_newer_failed)) }
                            } else {
                                LoadingIndicator(Modifier.size(Dimens.minTouchTarget))
                            }
                        }
                    } else if (liveShown) {
                        LiveAssistantMessage(
                            text = liveText,
                            running = chat.running,
                            tools = liveTools,
                            startedAt = chat.runStartedAt,
                            reportedOutputTokens = chat.reportedOutputTokens,
                            compacting = chat.activity == jp.miyavi.android.sumahoclaw.core.data.RunActivity.Compacting,
                            continued = liveContinues,
                            modifier = Modifier.fillMaxWidth().padding(top = if (rows.isEmpty()) 0.dp else if (liveContinues) Spacing.xs else Spacing.l),
                        )
                    }
                    // 送信済みで、まだ読まれていない送信。流れてくる応答より常に下に置き、読まれたらその位置で会話に入る
                    // （送った時点の位置に入れると、読む前の応答がその下に続いて答えたように見えるため）
                    if (!chat.detached) SentInputs(chat.sentInputs, onOpenImage, onOpenVideo, onCopy, top = chat.running || liveText.isNotBlank() || rows.isNotEmpty())
                }
            }
            items(latestFirst, key = { it.key }, contentType = { it.contentType }) { row ->
                // 考え中の表示に移したツールの行は描かない（行は残し、応答が届いたら同じ key のまま応答の行になる）
                if (row === liveToolsRow) return@items
                val highlight = if (searchQuery != null && row.items.any { it.message.id == searchTarget }) searchQuery else null
                CompositionLocalProvider(jp.miyavi.android.sumahoclaw.feature.chat.message.LocalSearchHighlight provides highlight) {
                val item = row.last
                val message = item.message
                // 続いた応答は、前の吹き出しとの間を詰める（マスター指定 2026-12-08）
                val itemModifier = Modifier.widthIn(max = Dimens.maxReadingWidth).fillMaxWidth()
                    .padding(top = if (row.key == oldestKey) 0.dp else if (row.chain.before) Spacing.xs else Spacing.l)
                    .replyFlash(flash?.takeIf { (id, _) -> row.items.any { it.message.id == id } }?.second)
                val modelChange = item.modelChange
                val notice = message.notice
                // ほかの会話から届いたメッセージ（行の先頭）。返事があれば、その吹き出しに重ねて出す
                val forwardedItem = row.items.first()
                val forwarded = forwardedItem.message.notice as? jp.miyavi.android.sumahoclaw.core.data.SystemNotice.Forwarded
                if (forwarded != null) {
                    ForwardedMessage(
                        notice = forwarded,
                        text = forwardedItem.message.text,
                        timeLabel = forwardedItem.timeLabel,
                        messageId = forwardedItem.message.id,
                        agents = agentsById,
                        modifier = itemModifier,
                        reply = if (row.items.size < 2) null else { inset ->
                            AssistantMessage(
                                message = message,
                                markdown = item.markdown,
                                precedingTools = row.tools,
                                timeLabel = item.timeLabel,
                                elapsedMs = item.elapsedMs,
                                onCopy = onCopy,
                                onOpenImage = onOpenImage,
                                onOpenVideo = onOpenVideo,
                                onShowFull = null,
                                chain = if (row === liveContinuedRow) row.chain.copy(after = true, copyText = null) else row.chain,
                                topInset = inset,
                                onReply = onReply?.let { r -> { text -> r(message.id, text) } },
                            )
                        },
                    )
                } else if (notice != null) {
                    // コンテキストの圧縮などのお知らせは、吹き出しではなく区切りで出す
                    SystemNoticeDivider(
                        notice, message.text, item.markdown.singleOrNull(), itemModifier,
                        onClick = if (notice == jp.miyavi.android.sumahoclaw.core.data.SystemNotice.HistoryGap) ({ onFillGap(message.id) }) else null,
                        loading = notice == jp.miyavi.android.sumahoclaw.core.data.SystemNotice.HistoryGap && chat?.loadingGap == message.id,
                    )
                } else if (message.parts.isEmpty()) {
                    // モデルの切り替えの記録だけの行
                    if (modelChange != null) ModelChangeDivider(modelChange, itemModifier)
                } else if (message.parts.all { it is MessagePart.ToolCall }) {
                    ToolGroup(
                        parts = row.tools,
                        modifier = itemModifier,
                    )
                } else when (message.role) {
                    ChatMessage.Role.USER -> Column(itemModifier) {
                        // この送信から別のモデルが答える
                        if (modelChange != null) ModelChangeDivider(modelChange, Modifier.padding(bottom = Spacing.l))
                        val reply = row.reply
                        if (reply != null) {
                            // 返信: 元の発言の小さな吹き出しを上端に重ねる（マスター指定 2026-12-11）
                            ReplyToMessage(reply, sessionAgentId?.let(agentsById::get), onOpenSource = { openReplySource(reply.sourceId) }) { inset ->
                                UserMessage(
                                    message, item.timeLabel, onOpenImage, onOpenVideo, onCopy = onCopy, onReuse = onReuse,
                                    bodyText = reply.body, topInset = inset,
                                )
                            }
                        } else {
                            UserMessage(message, item.timeLabel, onOpenImage, onOpenVideo, onCopy = onCopy, onReuse = onReuse)
                        }
                    }
                    ChatMessage.Role.ASSISTANT, ChatMessage.Role.SYSTEM -> if (message.automationResult) {
                        // 自動化の結果（announce）: 見回りと同じく、ジョブからの連絡と分かる形で出す（マスター指定 2026-12-10）
                        AutomationResultMessage(
                            label = message.automationJobId?.let(automationLabels::get),
                            sessionAgentId = sessionAgentId,
                            timeLabel = item.timeLabel,
                            agents = agentsById,
                            modifier = itemModifier,
                        ) {
                            AssistantMessage(
                                message = message,
                                markdown = item.markdown,
                                precedingTools = row.tools,
                                timeLabel = item.timeLabel,
                                elapsedMs = item.elapsedMs,
                                onCopy = onCopy,
                                onOpenImage = onOpenImage,
                                onOpenVideo = onOpenVideo,
                                onShowFull = null,
                                chain = row.chain,
                                bubbleColor = jp.miyavi.android.sumahoclaw.core.designsystem.forwardedBubbleColor(),
                                onReply = onReply?.let { r -> { text -> r(message.id, text) } },
                            )
                        }
                    } else AssistantMessage(
                        message = message,
                        markdown = item.markdown,
                        precedingTools = row.tools,
                        timeLabel = item.timeLabel,
                        elapsedMs = item.elapsedMs,
                        onCopy = onCopy,
                        onOpenImage = onOpenImage,
                        onOpenVideo = onOpenVideo,
                        onShowFull = null,
                        modifier = itemModifier,
                        // 生成中の応答が続くなら、下の 1 行はその後ろに回す
                        chain = if (row === liveContinuedRow) row.chain.copy(after = true, copyText = null) else row.chain,
                        onReply = onReply?.let { r -> { text -> r(message.id, text) } },
                    )
                    ChatMessage.Role.TOOL_RESULT -> Unit
                }
                }
            }
            // いちばん上: 古い分の読み込み中・読み込めなかったときの再試行
            if (chat.hasOlder) {
                item(key = "chat-older", contentType = "older") {
                    Box(Modifier.widthIn(max = Dimens.maxReadingWidth).fillMaxWidth().padding(bottom = Spacing.l), contentAlignment = Alignment.Center) {
                        if (chat.olderFailed) {
                            TextButton(onClick = { onLoadOlder(true) }) { Text(stringResource(R.string.chat_older_failed)) }
                        } else {
                            LoadingIndicator(Modifier.size(Dimens.minTouchTarget))
                        }
                    }
                }
            }
        }
        }
        }
    }
}

/** 上の端から何行手前で古い分を読み足し始めるか。 */
private const val OLDER_PREFETCH_ROWS = 5
/** 検索で飛んだ先の窓で、下の端から何行手前で新しい方を読み進めるか。 */
private const val NEWER_PREFETCH_ROWS = 3

/** 送信済みで読まれ待ちの送信（未読の吹き出し）。淡く出し、時刻の代わりに「未読」と示す。取り消しの操作は出さない。 */
@Composable
private fun SentInputs(
    inputs: List<jp.miyavi.android.sumahoclaw.core.data.PendingInput>,
    onOpenImage: (jp.miyavi.android.sumahoclaw.feature.chat.message.ImageGallery) -> Unit,
    onOpenVideo: (String) -> Unit,
    onCopy: (String) -> Unit,
    top: Boolean,
) {
    val unread = stringResource(R.string.chat_sent_unread)
    inputs.forEachIndexed { index, input ->
        key(input.runId) {
            val message = remember(input) {
                ChatMessage(
                    id = "sent-${input.runId}",
                    role = ChatMessage.Role.USER,
                    parts = input.parts.ifEmpty { listOf(MessagePart.Text(input.text)) },
                    timestamp = null,
                    runId = input.runId,
                    isError = false,
                    truncated = false,
                )
            }
            UserMessage(
                message, unread, onOpenImage, onOpenVideo,
                onCopy = onCopy,
                modifier = Modifier
                    .padding(top = if (index > 0 || top) Spacing.l else 0.dp)
                    .graphicsLayer { alpha = SENT_UNREAD_ALPHA },
            )
        }
    }
}

/** 未読の吹き出しの不透明度（AGENTS.md 2.2 の無効・折りたたみと同じ 0.6）。 */
private const val SENT_UNREAD_ALPHA = 0.6f

/** 上へスクロールしているときだけ出る「最新へ」のボタン。 */
@Composable
private fun ScrollToBottomButton(
    listState: LazyListState,
    hazeState: dev.chrisbanes.haze.HazeState,
    /** 検索で飛んだ先を見ている（押すと最新の末尾に戻る）。 */
    detached: Boolean = false,
    onReturnToLatest: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    // 会話を切り替えると一覧の状態（listState）も作り直されるので、それを鍵にして見直す。
    // 鍵が無いと最初に渡された状態を見続け、切り替えたあとはスクロールしても出なかった（マスター指摘 2026-11-28）
    val atEnd by remember(listState) { androidx.compose.runtime.derivedStateOf { !listState.canScrollBackward } }
    AnimatedVisibility(
        visible = detached || !atEnd,
        enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) {
        FloatingIconButton(
            hazeState = hazeState,
            icon = painterResource(R.drawable.ic_huge_arrow_down),
            contentDescription = stringResource(R.string.chat_scroll_bottom_cd),
            onClick = {
                if (detached) {
                    // 飛んだ先の窓を捨てて最新に戻す。差し替えなので位置は一瞬で末尾へ（AGENTS.md 2.8: 表示の切り替えは動かさない）
                    onReturnToLatest()
                    scope.launch { listState.scrollToItem(0) }
                } else scope.launch { listState.animateScrollToItem(0) }
            },
            modifier = Modifier.padding(bottom = Spacing.s),
        )
    }
}

/** 一度に添付できる画像の数。 */
private const val MAX_ATTACH_IMAGES = 10
private val DOCUMENT_MIME_TYPES = arrayOf("application/*", "text/*")

private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp")
private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "avif")

/** サイドパネルを閉じかけのときに重ねるもやの、いちばん濃い不透明度（開き切ると 0）。 */
private const val PANEL_VEIL_MAX = 0.9f

/** 左から [width] だけを残す形（サイドパネルのうち、会話が退いて見えている所）。描画と押せる範囲の両方を切る。 */
private data class RevealedWidthShape(val width: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ) = androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, width, size.height))
}

/** 初回の案内で会話を右へずらす割合（画面の幅に対して。パネルの 1/3 が見える。マスター指定 2026-11-26）。 */
private const val PANEL_HINT_FRACTION = 1f / 3f

/** 1/3 に着いてから打ち切るまでの保険の時間（この間はキーフレームが 1/3 に留まる）。 */
private const val PANEL_HINT_GUARD_MS = 2_000

/** 初回の案内で、パネルを 1/3 まで出すのにかける時間（shortcut: 途中で止めるためキーフレームの時間で動かす）。 */
private const val PANEL_HINT_OPEN_MS = 450

/** 案内で会話側に重ねる scrim の不透明度（M3 のモーダルの後ろと同じくらい）。 */
private const val PANEL_HINT_SCRIM = 0.32f


/** 会話を開いてから案内を始めるまでの間（画面が落ち着くのを待つ。shortcut: トークンに無い待ち時間）。 */
private const val PANEL_HINT_DELAY_MS = 800L

private const val HINT_PREFS = "hints"
private const val KEY_PANEL_HINT_SHOWN = "panel_hint_shown"

/** サイドパネルが閉じた位置で沈んでいる深さ（引き出すにつれて浮き上がる）。 */
private val PANEL_FLOAT = Spacing.xl

/**
 * 引用・コピーしたテキストの全文（共通のボトムシート。AGENTS.md 2.5）。長ければ中の面だけをスクロールする。
 * 引用は本文と同じ文字、コピーしたテキストはログやコードが多いので等幅（マスター指定 2026-11-26）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextAttachmentSheet(
    item: jp.miyavi.android.sumahoclaw.feature.chat.PendingText,
    hazeState: dev.chrisbanes.haze.HazeState,
    onEdit: (() -> Unit)?,
    onExpand: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val quote = item.kind == jp.miyavi.android.sumahoclaw.feature.chat.PendingText.Kind.QUOTE
    jp.miyavi.android.sumahoclaw.core.designsystem.AppBottomSheet(onDismissRequest = onDismiss, hazeState = hazeState) {
        Text(
            stringResource(if (quote) R.string.chat_text_quote else R.string.chat_text_paste) + "・" + stringResource(R.string.chat_text_chars, item.text.length),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs),
        )
        androidx.compose.material3.Surface(
            color = jp.miyavi.android.sumahoclaw.core.designsystem.sheetFieldColor(),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = Spacing.l, vertical = Spacing.s),
        ) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    item.text,
                    style = if (quote) jp.miyavi.android.sumahoclaw.core.designsystem.bodyTextStyle()
                    else MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(horizontal = Spacing.m, vertical = Spacing.s),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.l, vertical = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
        ) {
            TextButton(onClick = onRemove) { Text(stringResource(R.string.chat_text_remove)) }
            onEdit?.let { edit -> TextButton(onClick = edit) { Text(stringResource(R.string.files_paste_edit)) } }
            androidx.compose.material3.FilledTonalButton(onClick = onExpand) { Text(stringResource(R.string.chat_text_expand)) }
        }
    }
}

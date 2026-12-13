package jp.miyavi.android.sumahoclaw.feature.chat.sidebar

import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import jp.miyavi.android.sumahoclaw.feature.chat.heroBottomFade
import jp.miyavi.android.sumahoclaw.core.designsystem.fadeEndOnOverflow
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassTint
import jp.miyavi.android.sumahoclaw.core.designsystem.TITLE_BAR_OPACITY
import jp.miyavi.android.sumahoclaw.core.designsystem.hazeSurface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import jp.miyavi.android.sumahoclaw.core.designsystem.FloatingIconButton
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.layout.onSizeChanged
import jp.miyavi.android.sumahoclaw.core.designsystem.expandEnter
import jp.miyavi.android.sumahoclaw.core.designsystem.shrinkExit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.State
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.selected
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import jp.miyavi.android.sumahoclaw.core.designsystem.DisabledAlpha
import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.Agent
import jp.miyavi.android.sumahoclaw.core.data.SessionListState
import jp.miyavi.android.sumahoclaw.core.settings.SessionGrouping
import jp.miyavi.android.sumahoclaw.core.data.SessionSummary
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassDropdownMenu
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPill
import jp.miyavi.android.sumahoclaw.core.designsystem.PillTabs
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.motionItem
import jp.miyavi.android.sumahoclaw.feature.chat.AgentAvatar

// The adaptive icon foreground includes a bleed area outside its visible viewport.
internal const val LauncherForegroundViewportScale = 1.5f
/** サイドパネルのフェード（エージェントの切り替え・選んだ行の色）の速さ。slowEffects に対する倍率で、約 0.5 秒になる（マスター指定 2026-11-23）。 */
private const val PanelFadeSpeed = 0.5f
/** タブをなぞっているあいだ、切り替わったエージェントの中身を出し始める不透明度（0 から出すと、なぞるたびに点滅して見える）。 */
private const val SCRUB_FADE_FROM = 0.4f

/** 行の面（ピル）を画面の端からあける幅。M3 のナビゲーションドロワーの項目と同じ 12dp。 */
private val PanelItemInset = Spacing.m
/** 文字・アイコンの始まり。ピルの内側の 16dp（ListItem の既定）を足した 28dp に、見出しもそろえる。 */
private val PanelTextInset = Spacing.m + Spacing.l

/** slowEffects のばねを、速さだけ PanelFadeSpeed 倍に落としたもの（ばねの時間は硬さの平方根に反比例するので、硬さを速さの 2 乗倍にする）。 */
@Composable
private fun <T> panelFadeSpec(): FiniteAnimationSpec<T> {
    val slowEffects = MaterialTheme.motionScheme.slowEffectsSpec<T>()
    return remember(slowEffects) {
        (slowEffects as? SpringSpec<T>)?.let {
            spring(it.dampingRatio, it.stiffness * PanelFadeSpeed * PanelFadeSpeed, it.visibilityThreshold)
        } ?: slowEffects
    }
}

/**
 * 全画面のサイドパネル（Gemini 型）。上から 新しいセッション・自動化・セッション履歴。
 * 下部にエージェントの数だけピル型のタブが浮き、切り替えるとセッション履歴が切り替わる（FR-010・011）。
 * 選択を切り替えたら、新しいエージェントの内容だけをフェードインする。
 * パネルの表示は押した瞬間に切り替え、選択の確定（裏の会話を開く重い処理）はフェードが終わってから行う（AGENTS.md 2.8）。
 */
@Composable
fun SidePanel(
    agents: List<Agent>,
    /** Gateway につながっていなければ、新しいセッションを押せなくし、エージェントの代わりにマスコットと状態を出す。 */
    connection: ConnectionState = ConnectionState.Connecting,
    selectedAgentId: String?,
    onSelectAgent: (String) -> Unit,
    sessionsByAgent: Map<String, SessionListState>,
    selectedSessionKey: String?,
    timeLabel: (Long) -> String,
    onClose: () -> Unit,
    onNewSession: () -> Unit,
    onSelectSession: (SessionSummary) -> Unit,
    onRename: (SessionSummary, String) -> Unit,
    onArchive: (SessionSummary, Boolean) -> Unit,
    onDelete: (SessionSummary) -> Unit,
    onOpenAutomations: (Agent) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAgentSettings: (Agent) -> Unit = {},
    modifier: Modifier = Modifier,
    /** エージェントごとの並べ方（無ければ更新順）。 */
    groupingByAgent: Map<String, SessionGrouping> = emptyMap(),
    onGroupingChange: (String, SessionGrouping) -> Unit = { _, _ -> },
    onCreateWorktree: (SessionSummary, String?, String?, Boolean) -> Unit = { _, _, _, _ -> },
    /** 並行開発のシートで、元にするブランチの候補を取る。 */
    loadBranches: suspend (SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.RepoBranches? = { null },
    /** 長押しのメニューの「ピン留め」「ピン留めを外す」（今と逆にする。マスター指定 2026-12-05）。 */
    onTogglePin: (SessionSummary) -> Unit = {},
    /**
     * パネルの中身を下へずらす量（px。引き出すにつれて 0 へ）。看板も一緒に浮き上がる（マスター指定 2026-11-26）。
     * 描画の中だけで読む。ずらしても上端に隙間が出ないよう、看板の画像は [liftRange] だけ上にはみ出して描く。
     */
    contentLift: () -> Float = { 0f },
    /** [contentLift] のいちばん大きい値（看板の画像を上にはみ出させる長さ）。 */
    liftRange: androidx.compose.ui.unit.Dp = Spacing.xl,
    /** パネルが少しでも見えているか。バーチャルオフィス（spec 009）は、見えていないあいだ描かない。 */
    panelVisible: Boolean = true,
    /** 会話の検索の画面を開く。null なら検索のボタンを出さない。 */
    onOpenSearch: (() -> Unit)? = null,
) {
    val hazeState = rememberHazeState()
    val agentsById = remember(agents) { agents.associateBy(Agent::id) }
    // タブで選んだが、まだ確定していないエージェント（フェードのあいだだけ持つ）
    var requestedAgentId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedAgentId) { if (selectedAgentId == requestedAgentId) requestedAgentId = null }
    val currentAgent = agentsById[requestedAgentId ?: selectedAgentId] ?: agents.firstOrNull()
    val onSelectAgentLatest by rememberUpdatedState(onSelectAgent)
    val commitAgent = remember { { requestedAgentId?.let { onSelectAgentLatest(it) } } }
    // フェードの途中でパネルが消えても、選んだエージェントを確定する
    DisposableEffect(Unit) { onDispose { commitAgent() } }
    val historyState = rememberSaveableStateHolder()
    val agentOpacity = remember { Animatable(1f) }
    var revealedAgentId by remember { mutableStateOf(currentAgent?.id) }
    val fadeSpec = panelFadeSpec<Float>()
    val scrubFadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    // タブを指でなぞっているあいだ（指の下のエージェントを仮に見せ、離したら確定する。マスター指定 2026-12-13）
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(currentAgent?.id) {
        val id = currentAgent?.id
        if (revealedAgentId == id) return@LaunchedEffect
        val switchingAgents = revealedAgentId != null && id != null
        // なぞっているあいだは、切り替わるたびに長いフェードをやり直さない（薄い所から短く出す）
        agentOpacity.snapTo(if (!switchingAgents) 1f else if (scrubbing) SCRUB_FADE_FROM else 0f)
        revealedAgentId = id
        if (switchingAgents) agentOpacity.animateTo(1f, if (scrubbing) scrubFadeSpec else fadeSpec)
        // 動きが終わってから選択を確定する（裏で会話を開く重い処理をフェードと重ねない）。なぞっているあいだは指を離すまで待つ
        if (id != null && id == requestedAgentId && !scrubbing) onSelectAgentLatest(id)
    }
    val onTabScrub: (Boolean) -> Unit = { active ->
        scrubbing = active
        // 指を離したとき、最後のフェードが終わっていればここで確定する（まだならフェードの終わりで確定する）
        if (!active && revealedAgentId == currentAgent?.id && !agentOpacity.isRunning) commitAgent()
    }
    val selectAgent: (String) -> Unit = { id ->
        if (id != currentAgent?.id) requestedAgentId = id.takeUnless { it == selectedAgentId }
    }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val grouping = currentAgent?.id?.let { groupingByAgent[it] } ?: SessionGrouping.UPDATED
    // 下端の使用枠（マスター指定 2026-12-11）。パネルが見えたら、古くなっていれば読み直す
    val usage = LocalPanelUsage.current?.filter { stripWindows(it.windows).isNotEmpty() }.orEmpty()
    val refreshUsage = LocalPanelUsageRefresh.current
    val panelConnected = connection is ConnectionState.Connected
    LaunchedEffect(panelVisible, panelConnected) { if (panelVisible && panelConnected) refreshUsage() }
    val showUsage = panelConnected && usage.isNotEmpty()
    // 使用枠の帯の高さ（ナビゲーションバーの分を含む）。タブをその上に浮かせ、一覧の末尾をタブの分だけ空ける
    val density = androidx.compose.ui.platform.LocalDensity.current
    var usageHeight by remember { mutableStateOf(0.dp) }
    val listBottom = if (showUsage) 0.dp else bottomInset
    ProvideScreenHaze(hazeState) {
        // 会話（surface）より一段沈んだ面にして、会話の下にある引き出しに見せる（Gemini 型。マスター指定 2026-11-26）
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.fillMaxSize().widthIn(max = Dimens.maxReadingWidth)) {
                    // 頭の看板（マスター指定 2026-11-23）: 選んでいるエージェントの顔を、ステータスバーの裏まで横いっぱいに敷き、
                    // 下へいくほど背景に溶かす。右上に閉じる（ガラスの面で、どの画像の上でも読める）
                    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                    // バーチャルオフィス（spec 009）は、閉じるボタンの行の下に顔の看板と同じ高さの部屋を取る（ボタンを部屋に重ねない。
                    // マスター指定 2026-11-28）。ボタンの行の裏も、奥の壁と床で埋まる
                    val showOffice = currentAgent != null && LocalOfficeSettings.current.enabled
                    val closeRow = Spacing.s + Dimens.floatingButtonSize
                    val heroHeight = statusTop + Dimens.agentHeroHeight + if (showOffice) closeRow else 0.dp
                    Box(Modifier.fillMaxWidth().height(heroHeight).graphicsLayer { translationY = contentLift() }) {
                        if (currentAgent == null) {
                            // エージェントがまだ無い（つながっていない）: 淡いマスコットを看板の代わりに置く（マスター指定 2026-11-25）
                            Image(
                                painter = painterResource(R.drawable.launcher_mascot_foreground),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.matchParentSize().windowInsetsPadding(WindowInsets.statusBars)
                                    .graphicsLayer { alpha = DisabledAlpha },
                            )
                        }
                        if (showOffice) {
                            // バーチャルオフィス（実験機能。spec 009）: 顔の代わりに、タブと同じ 4 体が働く・寝るオフィスを枠いっぱいに描く。
                            // タブを切り替えても同じ部屋なので、エージェントの切り替えのフェードはかけない
                            val automationBusy = LocalAutomationBusy.current
                            val office = remember(agents, sessionsByAgent, automationBusy) { officeAgents(agents, sessionsByAgent, automationBusy) }
                            AgentOffice(
                                office,
                                active = panelVisible,
                                // 下端は顔の看板と同じく背景へ溶かす（部屋を残すため下の帯だけ。マスター指定 2026-12-05。以前は溶かさない）
                                modifier = Modifier.overhangTop(liftRange).hazeSource(hazeState, zIndex = HERO_HAZE_Z)
                                    .heroBottomFade(Dimens.officeFadeHeight),
                                // デスクと寝室は、見えている枠（上にはみ出した分を除く）の真ん中に置く（マスター指定 2026-11-28）
                                topInset = liftRange,
                                // タブで選び直したら、その人へ寄る（押したときの半分の時間で全体へ戻る。マスター指定 2026-12-13）
                                focusAgentId = currentAgent?.id,
                            )
                        } else currentAgent?.let { agent ->
                            jp.miyavi.android.sumahoclaw.feature.chat.AgentHero(
                                agent,
                                // 浮き上がる分だけ上にはみ出させて、下へずれても上端に隙間を作らない（はみ出した所は画面の外）
                                Modifier.overhangTop(liftRange).hazeSource(hazeState, zIndex = HERO_HAZE_Z).graphicsLayer {
                                    alpha = if (revealedAgentId == currentAgent.id) agentOpacity.value else 0f
                                },
                            )
                        }
                        // 右上に設定のボタンだけ（マスター指定 2026-12-05。以前は閉じるボタンで、設定は操作の行の右端にあった。
                        // パネルは横のスワイプ・戻る・会話の側を押して閉じる）
                        Row(
                            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                                .padding(start = Spacing.m, end = Spacing.m, top = Spacing.s),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            FloatingIconButton(hazeState, painterResource(R.drawable.ic_huge_settings), stringResource(R.string.sidebar_settings), onClick = { commitAgent(); onOpenSettings() })
                        }
                    }
                    Column(
                        // 名前の行から下を、看板の溶けている下端へ重ねる（マスター指定 2026-12-05）
                        modifier = Modifier.weight(1f).fillMaxWidth().overlapTop(HeroOverlap).graphicsLayer {
                            alpha = if (revealedAgentId == currentAgent?.id) agentOpacity.value else 0f
                            translationY = contentLift()
                        },
                    ) {
                        // エージェントの名前（画像の下、ホームの上。titleLarge（22sp。マスター指定 2026-12-05。以前は titleMedium の 1.5 倍 = headlineSmall の 24sp）。
                        // ガラスは付けない。マスター指定 2026-11-23）
                        if (currentAgent == null) {
                            val trying = connection is ConnectionState.Connecting || connection is ConnectionState.Reconnecting ||
                                connection is ConnectionState.Restarting || connection is ConnectionState.AwaitingApproval ||
                                connection is ConnectionState.Paused
                            Text(
                                stringResource(
                                    when {
                                        connection is ConnectionState.Connected -> R.string.panel_loading_agents
                                        trying -> R.string.offline_connecting
                                        else -> R.string.offline_unreachable
                                    },
                                ),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(start = PanelTextInset, end = Spacing.s, top = Spacing.s),
                            )
                        }
                        currentAgent?.let { agent ->
                            // 名前の横に編集のアイコン（エージェントの設定を開く。マスター指定 2026-11-24、spec 004 FR-001）
                            Row(
                                Modifier.fillMaxWidth().padding(start = PanelTextInset, end = Spacing.s, top = Spacing.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 名前と切り替えは、文字のベースラインでそろえる（箱の真ん中でそろえると、大きい名前に対して切り替えが上に寄って見えた。
                                // マスター指摘 2026-12-05）
                                Row(Modifier.weight(1f).alignByBaseline(), verticalAlignment = Alignment.CenterVertically) {
                                    // 名前は 1 行に固定し、入りきらなければ右端を溶かして切る（マスター指定 2026-12-05。以前は 2 行まで）
                                    var nameOverflow by remember(agent.name) { mutableStateOf(false) }
                                    Text(
                                        agent.name,
                                        // 強調スタイルで一段大きく（Expressive。行の高さは編集ボタンの 48dp で決まり、一覧は下がらない。マスター指定 2026-12-13）
                                        style = MaterialTheme.typography.headlineSmallEmphasized,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        onTextLayout = { nameOverflow = it.hasVisualOverflow },
                                        modifier = Modifier.weight(1f, fill = false).semantics { heading() }
                                            .fadeEndOnOverflow({ nameOverflow }),
                                    )
                                    IconButton(onClick = { commitAgent(); onOpenAgentSettings(agent) }) {
                                        Icon(painterResource(R.drawable.ic_huge_edit), contentDescription = stringResource(R.string.agent_settings_open_cd), modifier = Modifier.size(Dimens.inlineActionIcon))
                                    }
                                }
                                // チャット・開発の切り替えは、名前の行の右端（マスター指定 2026-12-05）
                                GroupingToggle(grouping, Modifier.alignByBaseline()) { onGroupingChange(agent.id, it) }
                            }
                        }
                        // 操作の行: 左半分にホーム（時刻・未読・実行中）、右半分に自動化（件数）。どちらも一覧の行と同じ形
                        // （マスター指定 2026-12-05）
                        val connected = connection is ConnectionState.Connected
                        val home = currentAgent?.id?.let { sessionsByAgent[it]?.home }
                        val loadAutomationCount = LocalAutomationCountLoader.current
                        // 件数はパネルを開いたとき・エージェントを替えたときに数え直す
                        LaunchedEffect(currentAgent?.id, panelVisible, connected) {
                            val id = currentAgent?.id
                            if (panelVisible && connected && id != null) loadAutomationCount(id)
                        }
                        val automationCount = currentAgent?.id?.let { LocalAutomationCounts.current[it] }
                        // つながったボタンの組（Expressive の connected ButtonGroup の形。マスター指定 2026-12-13。以前は 1dp の枠の 2 つの行）。
                        // 押した側が広がり、隣が縮む（周りの配置も動かすので、幅は組み直して動かす）
                        val homeInteractions = remember { MutableInteractionSource() }
                        val automationInteractions = remember { MutableInteractionSource() }
                        val homePressed by homeInteractions.collectIsPressedAsState()
                        val automationPressed by automationInteractions.collectIsPressedAsState()
                        val groupSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                        val homeWeight by animateFloatAsState(if (homePressed) SHORTCUT_PRESSED_WEIGHT else 1f, groupSpec, label = "homeWeight")
                        val automationWeight by animateFloatAsState(if (automationPressed) SHORTCUT_PRESSED_WEIGHT else 1f, groupSpec, label = "automationWeight")
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = PanelItemInset),
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        ) {
                            if (home != null) {
                                PanelShortcutItem(
                                    icon = R.drawable.ic_huge_home,
                                    label = stringResource(R.string.panel_home),
                                    // 開いていても選択の面で塗らない（マスター指定 2026-12-05）
                                    leading = true,
                                    interactions = homeInteractions,
                                    onClick = { commitAgent(); onSelectSession(home) },
                                    modifier = Modifier.weight(homeWeight),
                                    menu = { dismiss -> CopySessionInfoItem(home, dismiss) },
                                ) {
                                    TrailingTime(home.updatedAt?.let(timeLabel), MaterialTheme.colorScheme.onSurfaceVariant)
                                    SessionMarks(home)
                                }
                            } else Spacer(Modifier.weight(1f))
                            if (currentAgent != null) {
                                PanelShortcutItem(
                                    icon = R.drawable.ic_huge_automation,
                                    label = stringResource(R.string.sidebar_automations),
                                    leading = false,
                                    interactions = automationInteractions,
                                    onClick = { commitAgent(); onOpenAutomations(currentAgent) },
                                    modifier = Modifier.weight(automationWeight),
                                ) {
                                    // 有効な自動化の件数（「有効 9 件」。数と単位のあいだは時刻の表記と同じく空ける。マスター指定 2026-12-05）
                                    automationCount?.let {
                                        Text(
                                            androidx.compose.ui.res.pluralStringResource(R.plurals.panel_automations_enabled, it, it),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            } else Spacer(Modifier.weight(1f))
                        }
                        // 操作の行のすぐ下に「+ 新規セッション」の行（アイコンのボタンではなく行で。マスター指定 2026-11-24）。
                        // 「セッション」の見出しは置かない（マスター指定 2026-12-05）
                        // 一覧の外に置き、空・読み込み中でも出す
                        NewSessionItem(
                            enabled = connected && currentAgent != null,
                            onClick = { commitAgent(); onNewSession() },
                            // 右端に会話の検索（アイコンだけ。マスター指定 2026-12-05）
                            trailing = onOpenSearch?.takeIf { connected }?.let { open ->
                                {
                                    IconButton(onClick = { commitAgent(); open() }) {
                                        // 補助の操作なので一段薄い色（マスター承認 2026-12-05）
                                        Icon(painterResource(R.drawable.ic_huge_search), contentDescription = stringResource(R.string.panel_search), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                        )
                        if (currentAgent != null) {
                            // 下端は硬く切らず、透かして消す（最後の行が途中で切れて、下の使用枠と重なって見えたため。マスター指定 2026-12-13）
                            Box(Modifier.weight(1f).fillMaxWidth().heroBottomFade(Spacing.xl).hazeSource(hazeState)) {
                                historyState.SaveableStateProvider(currentAgent.id) {
                                    SessionList(
                                        state = sessionsByAgent[currentAgent.id] ?: SessionListState(),
                                        selectedSessionKey = selectedSessionKey,
                                        timeLabel = timeLabel,
                                        contentPadding = PaddingValues(bottom = listBottom + Dimens.minTouchTarget + Spacing.xxl),
                                        onSelect = { commitAgent(); onSelectSession(it) },
                                        onRename = onRename,
                                        onArchive = onArchive,
                                        onDelete = onDelete,
                                        onTogglePin = onTogglePin,
                                        grouping = grouping,
                                        onCreateWorktree = onCreateWorktree,
                                        loadBranches = loadBranches,
                                    )
                                }
                            }
                        }
                        // 一覧の下に、プロバイダの使用枠を細い線で（マスター指定 2026-12-11）。タブはこの上に浮かせる
                        AnimatedVisibility(visible = showUsage, enter = expandEnter(), exit = shrinkExit()) {
                            PanelUsageStrip(
                                usage,
                                Modifier
                                    .onSizeChanged { usageHeight = with(density) { it.height.toDp() } }
                                    .padding(horizontal = Spacing.xl)
                                    .padding(top = Spacing.s, bottom = Spacing.m)
                                    .navigationBarsPadding(),
                            )
                        }
                    }
                }
                // 下部に浮くエージェントのピル型タブ（AGENTS.md 2.7: 画面下部に浮くガラス風のピル型タブ）
                if (agents.size > 1) {
                    // 稼働中（ホームかどれかのセッション、または自動化が実行中）のエージェントは、タブの顔をアメーバで囲む
                    // （マスター指定 2026-11-26。自動化は 2026-12-06）
                    val automationBusy = LocalAutomationBusy.current
                    val busyAgents = remember(sessionsByAgent, automationBusy) {
                        sessionsByAgent.filterValues { list -> list.home?.running == true || list.sessions.any { it.running } }.keys + automationBusy
                    }
                    // 未読のある会話の数（ホームを含む）。選んでいるかに関係なく、どのタブにもバッジで出し続ける
                    // （マスター指定 2026-12-06。Gateway は会話ごとの未読の有無だけを持つので、数えるのは会話の数）
                    val unreadCounts = remember(sessionsByAgent) {
                        sessionsByAgent.mapValues { (_, list) -> listOfNotNull(list.home).count { it.unread } + list.sessions.count { it.unread } }
                            .filterValues { it > 0 }
                    }
                    GlassPill(
                        hazeState = hazeState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            // 使用枠を出しているときはその上に浮かせる（重ならないように。マスター指定 2026-12-11）
                            .then(if (showUsage) Modifier.padding(bottom = usageHeight) else Modifier.windowInsetsPadding(WindowInsets.navigationBars))
                            .padding(horizontal = Spacing.l, vertical = if (showUsage) Spacing.s else Spacing.l),
                    ) {
                        val tabScroll = rememberScrollState()
                        Row(Modifier.horizontalScroll(tabScroll)) {
                            PillTabs(
                                tabs = agentsById.keys.toList(),
                                selected = currentAgent?.id ?: agents.first().id,
                                onSelect = selectAgent,
                                label = { id -> agentsById.getValue(id).name },
                                tabHorizontalPadding = Spacing.m,
                                // 選択はガラスの面ではなく顔の形で見せる（面の縁の線がアメーバと重なって見えるため。マスター指定 2026-11-26・12-13）
                                showIndicator = false,
                                // 指を置いたまま横になぞると、指の下のエージェントを次々に見せ、離して確定（マスター指定 2026-12-13）
                                onScrub = onTabScrub,
                                scrollState = tabScroll,
                            ) { id ->
                                // サイドパネルのタブのアイコンは大きめ（ふつうのアイコンの 2 倍）
                                val selectedTab = id == (currentAgent?.id ?: agents.first().id)
                                // 未読のバッジは顔の右上の角に重ねる（顔の外へ出すと、ガラスのピルの丸い端で欠ける。2026-12-06）
                                Box {
                                    AgentAvatar(
                                        agentsById.getValue(id),
                                        size = Dimens.avatarLarge,
                                        busy = id in busyAgents,
                                        ringOutside = true,
                                        // 選んだ顔はクッキー形に変わる（Expressive。選んでいない顔は薄くしない。マスター指定 2026-12-13）
                                        chosen = selectedTab,
                                    )
                                    unreadCounts[id]?.let { count ->
                                            val cd = androidx.compose.ui.res.pluralStringResource(R.plurals.agent_unread_cd, count, count)
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                                // M3 の標準より一回り大きく（顔が大きいタブなので。マスター指定 2026-12-06）。
                                                // 描くときだけ拡大し、配置は組み直さない
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .graphicsLayer { scaleX = UNREAD_BADGE_SCALE; scaleY = UNREAD_BADGE_SCALE }
                                                    .clearAndSetSemantics { contentDescription = cd },
                                            ) {
                                                Text(if (count > UNREAD_BADGE_MAX) stringResource(R.string.agent_unread_overflow, UNREAD_BADGE_MAX) else count.toString())
                                            }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


/** ホーム・自動化・並べ方の切り替えの文字の大きさ: labelLarge より 1sp 大きくする（マスター指定 2026-11-23）。 */
private const val PART_LABEL_EXTRA_SP = 1f

/**
 * ホーム・自動化・新規セッションの文字。セッションの行と同じ 16sp の強調スタイル（Expressive の titleMediumEmphasized。
 * 太字を直書きしない。マスター指定 2026-12-13。以前は bodyLarge の太字）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun panelEntryLabelStyle(): TextStyle = MaterialTheme.typography.titleMediumEmphasized

/** 並べ方の切り替えの文字。labelLarge を 1sp 大きく、太字に（マスター指定 2026-11-23）。 */
@Composable
private fun panelPartLabelStyle(): TextStyle {
    val base = MaterialTheme.typography.labelLarge
    return remember(base) {
        base.copy(fontSize = TextUnit(base.fontSize.value + PART_LABEL_EXTRA_SP, TextUnitType.Sp), fontWeight = FontWeight.Bold)
    }
}

/**
 * 「+ 新規セッション」の行。セッションの行（CompactSessionRow）と同じ高さ・余白・文字（マスター指定 2026-11-24）。
 * 右端に [trailing]（チャット・開発の切り替え）。
 */
@Composable
private fun NewSessionItem(enabled: Boolean, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val highlight = selectionHighlight(false)
    Row(Modifier.padding(start = PanelItemInset, end = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
    // 押せないあいだは淡くして、押しても何も起きない（つながっていない・エージェントが無い）
    Box(Modifier.weight(1f).graphicsLayer { alpha = if (enabled) 1f else DisabledAlpha }) {
        SelectionPill(highlight)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.minTouchTarget)
                .clickable(enabled = enabled, interactionSource = highlight.interactions, indication = null, onClick = onClick)
                .padding(horizontal = Spacing.m, vertical = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            // 文字とアイコンは、チャット・開発の切り替えと同じテーマカラー（マスター指定 2026-12-05）
            Icon(painterResource(R.drawable.ic_huge_plus), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(Dimens.smallIcon))
            Text(
                stringResource(R.string.panel_new_session),
                style = panelEntryLabelStyle(),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    trailing?.invoke()
    }
}

/**
 * 選んでいる行の色と形。背景の面と文字色を、出すときは約 0.5 秒（panelFadeSpec）、消すときは fast でフェードさせる。
 * 背景は行の幅いっぱいではなく、左右を 12dp あけた面（M3 のナビゲーションドロワーの項目と同じ寸法。マスター指定 2026-11-23）。
 * 面は secondaryContainer（Expressive。以前は利用者のメッセージと同じ強い色）。選ぶと角がばねで丸くなってピル型に、
 * 押しているあいだは角が締まる（[roundness] は短い辺に対する角の丸みの割合。マスター指定 2026-12-13）。
 */
private class SelectionHighlight(
    val container: State<Color>,
    val headline: Color,
    val interactions: MutableInteractionSource,
    val roundness: State<Float>,
)

/** 選んだ行の角の丸み（短い辺に対する割合）。50% でピル型。 */
private const val ROW_ROUND_SELECTED = 50f
/** 押しているあいだ・選んでいない行の角の丸み（押した反応の形）。48dp の行で 12dp。 */
private const val ROW_ROUND_PRESSED = 25f

/** 行の後ろに敷く面。押した反応（ripple）も同じ形に収める。文字は切り取らない。形と色は描くときに読み、行を組み直さない。 */
@Composable
private fun BoxScope.SelectionPill(highlight: SelectionHighlight) {
    Box(
        Modifier.matchParentSize()
            .graphicsLayer {
                shape = RoundedCornerShape(CornerSize(highlight.roundness.value.coerceIn(0f, ROW_ROUND_SELECTED)))
                clip = true
            }
            .drawBehind { drawRect(highlight.container.value) }
            .indication(highlight.interactions, ripple()),
    )
}

@Composable
private fun selectionHighlight(selected: Boolean): SelectionHighlight {
    val colors = MaterialTheme.colorScheme
    val appear = panelFadeSpec<Color>()
    val spec = if (selected) appear else MaterialTheme.motionScheme.fastEffectsSpec()
    // 透明は同じ色の不透明度 0 にする（黒の透明を経由すると、途中で暗くなる）
    val container = animateColorAsState(
        if (selected) colors.secondaryContainer else colors.secondaryContainer.copy(alpha = 0f),
        spec,
        label = "selectionContainer",
    )
    val headline by animateColorAsState(
        if (selected) colors.onSecondaryContainer else colors.onSurface,
        spec,
        label = "selectionHeadline",
    )
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val roundness = animateFloatAsState(
        if (selected && !pressed) ROW_ROUND_SELECTED else ROW_ROUND_PRESSED,
        if (pressed) MaterialTheme.motionScheme.fastSpatialSpec() else MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "selectionRoundness",
    )
    return SelectionHighlight(container, headline, interactions, roundness)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SessionList(
    state: SessionListState,
    selectedSessionKey: String?,
    timeLabel: (Long) -> String,
    contentPadding: PaddingValues,
    onSelect: (SessionSummary) -> Unit,
    onRename: (SessionSummary, String) -> Unit,
    onArchive: (SessionSummary, Boolean) -> Unit,
    onDelete: (SessionSummary) -> Unit,
    onTogglePin: (SessionSummary) -> Unit = {},
    grouping: SessionGrouping = SessionGrouping.UPDATED,
    onCreateWorktree: (SessionSummary, String?, String?, Boolean) -> Unit = { _, _, _, _ -> },
    loadBranches: suspend (SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.RepoBranches? = { null },
) {
    // 作業フォルダ別で、閉じているフォルダ（回転・言語の切り替えを越えて残す）
    var collapsed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // アーカイブ済みは、ふだん閉じておく（マスター指定 2026-11-24）
    var archivedOpen by rememberSaveable { mutableStateOf(false) }
    val (pinned, active, archived) = remember(state.sessions, state.archived) {
        // 更新日時の新しい順。ピン留めしたものは一覧の先頭に固定する（チャット・開発のどちらでも。マスター指定 2026-12-05。
        // 以前はホームの下に別の行で出していた）。
        // チャット ⇔ 開発 は同じ全件の見え方の切り替え（作業フォルダの有無で絞らない。マスター指定 2026-11-24）
        val unique = state.sessions.distinctBy { it.key }.sortedByDescending { it.updatedAt ?: 0 }
        val activeKeys = unique.mapTo(mutableSetOf()) { it.key }
        Triple(
            unique.filter { it.pinned },
            unique.filterNot { it.pinned },
            state.archived.distinctBy { it.key }.filterNot { it.key in activeKeys },
        )
    }
    when {
        state.loading && state.sessions.isEmpty() && state.archived.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator()
        }
        state.sessions.isEmpty() && state.archived.isEmpty() -> Column(
            Modifier.fillMaxSize().padding(Spacing.l),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.sidebar_empty_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.sidebar_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
            // ふだんはアクティブなセッションだけを並べ、見出しは付けない。アーカイブ済みは末尾の閉じた見出しの中（マスター指定 2026-11-24）
            // ピン留めは先頭に固定し、今の見え方（チャット・開発）の行で出す（マスター指定 2026-12-05）
            // 開発では、ピン留めした元のセッションの下に、同じプロジェクトのワークツリーを枝で付ける（マスター指定 2026-12-07。
            // 以前はピン留めの段とフォルダのまとまりが別で、親がいないワークツリーはフォルダの見出しの下に出ていた）
            val (pinnedRows, unpinned) = if (grouping == SessionGrouping.FOLDER) {
                pinnedDevelopmentRows(pinned, active)
            } else {
                pinned.map { DevRow.Session(it) } to active
            }
            items(pinnedRows, key = { "session:${it.session.key}" }, contentType = { if (it.tree != null) "branch" else "session" }) { row ->
                val session = row.session
                SessionItem(
                    session = session,
                    selected = session.key == selectedSessionKey,
                    timeLabel = session.updatedAt?.let(timeLabel),
                    onClick = { onSelect(session) },
                    onRename = { onRename(session, it) },
                    onArchive = { onArchive(session, !session.archived) },
                    onDelete = { onDelete(session) },
                    onPin = { onTogglePin(session) },
                    onCreateWorktree = { name, base, fork -> onCreateWorktree(session, name, base, fork) },
                    loadBranches = loadBranches,
                    tree = row.tree,
                    development = grouping == SessionGrouping.FOLDER,
                    modifier = motionItem(),
                )
            }
            if (grouping == SessionGrouping.FOLDER) {
                // 開発: ワークツリーの無いプロジェクトは 1 行、ワークツリーがあれば元のセッションの下に枝でぶら下げる
                // （親子関係を見せる。マスター指定 2026-11-24）。元のセッションが無ければプロジェクトの見出しを親にする
                developmentRows(groupByFolder(unpinned)).forEach { row ->
                    when (row) {
                        is DevRow.Header -> {
                            val id = row.folder ?: ""
                            val open = id !in collapsed
                            item(key = "folder:$id", contentType = "folder") {
                                FolderHeader(row.folder, row.count, open, motionItem()) {
                                    collapsed = if (open) collapsed + id else collapsed - id
                                }
                            }
                        }
                        is DevRow.Session -> {
                            val session = row.session
                            // 見出しを閉じているあいだは、その下の枝を出さない
                            if (row.underHeader != null && row.underHeader in collapsed) return@forEach
                            item(key = "session:${session.key}", contentType = if (row.tree != null) "branch" else "session") {
                                SessionItem(
                                    session = session,
                                    selected = session.key == selectedSessionKey,
                                    timeLabel = session.updatedAt?.let(timeLabel),
                                    onClick = { onSelect(session) },
                                    onRename = { onRename(session, it) },
                                    onArchive = { onArchive(session, !session.archived) },
                                    onDelete = { onDelete(session) },
                                    onPin = { onTogglePin(session) },
                                    onCreateWorktree = { name, base, fork -> onCreateWorktree(session, name, base, fork) },
                                    loadBranches = loadBranches,
                                    tree = row.tree,
                                    development = true,
                                    modifier = motionItem(),
                                )
                            }
                        }
                    }
                }
            } else {
                items(active, key = { "session:${it.key}" }) { session ->
                    SessionItem(
                        session = session,
                        selected = session.key == selectedSessionKey,
                        timeLabel = session.updatedAt?.let(timeLabel),
                        onClick = { onSelect(session) },
                        onRename = { onRename(session, it) },
                        onArchive = { onArchive(session, !session.archived) },
                        onDelete = { onDelete(session) },
                        onPin = { onTogglePin(session) },
                        onCreateWorktree = { name, base, fork -> onCreateWorktree(session, name, base, fork) },
                            loadBranches = loadBranches,
                        modifier = motionItem(),
                    )
                }
            }
            if (archived.isNotEmpty()) {
                item(key = "header-archived", contentType = "folder") {
                    CollapsibleHeader(
                        icon = R.drawable.ic_huge_archive,
                        name = stringResource(R.string.panel_archived),
                        count = archived.size,
                        open = archivedOpen,
                        modifier = motionItem(),
                    ) { archivedOpen = !archivedOpen }
                }
                // 区切りをまたいでも同じ key にして、行が消えて現れるのではなく「移動」として動くようにする
                if (archivedOpen) items(archived, key = { "session:${it.key}" }) { session ->
                    SessionItem(
                        session = session,
                        selected = session.key == selectedSessionKey,
                        timeLabel = session.updatedAt?.let(timeLabel),
                        onClick = { onSelect(session) },
                        onRename = { onRename(session, it) },
                        onArchive = { onArchive(session, !session.archived) },
                        onDelete = { onDelete(session) },
                        onPin = { onTogglePin(session) },
                        modifier = motionItem(),
                    )
                }
            }
        }
    }
}

/** つながったボタンの組で、押した側の幅の倍率（M3 Expressive の ButtonGroup と同じく、押すと 15% 広がる）。 */
private const val SHORTCUT_PRESSED_WEIGHT = 1.15f
/** つながったボタンの組の内側の角（connected ButtonGroup の既定）。押すと [ShortcutInnerCornerPressed] へ締まる。 */
private val ShortcutInnerCorner = Spacing.s
private val ShortcutInnerCornerPressed = Spacing.xs
/** つながったボタンの組の外側の角（短い辺に対する割合。50% で丸い端）。 */
private const val SHORTCUT_OUTER_ROUND = 50f

/**
 * 操作の行の半分の幅のボタン（ホーム・自動化）。アイコン・名前・右に [trailing]（ホームは時刻と印、自動化は件数）を 1 行で。
 * 2 つでつながったボタンの組の形（[leading] は左＝外側の角が左。Expressive の connected ButtonGroup。マスター指定 2026-12-13）。
 * 面は surfaceContainerHigh、押すと一段濃く、内側の角が締まる。高さ・余白・文字はセッションの 1 行の行と同じ。
 * [menu] があれば長押しで出す（ホームは「セッション情報をコピー」だけ。マスター指定 2026-12-05）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelShortcutItem(
    icon: Int,
    label: String,
    leading: Boolean,
    interactions: MutableInteractionSource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menu: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val pressed by interactions.collectIsPressedAsState()
    val inner = animateDpAsState(
        if (pressed) ShortcutInnerCornerPressed else ShortcutInnerCorner,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shortcutInnerCorner",
    )
    val container = animateColorAsState(
        if (pressed) colors.surfaceContainerHighest else colors.surfaceContainerHigh,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "shortcutContainer",
    )
    val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
    Box(
        modifier
            // 形と色は描くときに読み、押しているあいだ行を組み直さない
            .graphicsLayer {
                val outer = CornerSize(SHORTCUT_OUTER_ROUND)
                val innerCorner = CornerSize(inner.value)
                shape = if (leading) RoundedCornerShape(outer, innerCorner, innerCorner, outer)
                else RoundedCornerShape(innerCorner, outer, outer, innerCorner)
                clip = true
            }
            .drawBehind { drawRect(container.value) }
            .indication(interactions, ripple()),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.minTouchTarget)
                .combinedClickable(
                    interactionSource = interactions,
                    indication = null,
                    onClick = onClick,
                    onLongClick = menu?.let { { haptics.longPress(); menuOpen = true } },
                    onLongClickLabel = menu?.let { stringResource(R.string.session_menu_open_label) },
                    // 長押しの触覚は設定に従わせる（AGENTS.md 2.12）
                    hapticFeedbackEnabled = false,
                )
                .padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(Dimens.smallIcon))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(
                    label,
                    // ホーム・自動化・新規セッションは行き先と操作の見出しなので強調（セッションの名前は強調しない。マスター指定 2026-12-05）
                    style = panelEntryLabelStyle(),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            trailing()
        }
        if (menu != null) {
            GlassDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) { menu { menuOpen = false } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionItem(
    session: SessionSummary,
    selected: Boolean,
    timeLabel: String?,
    onClick: () -> Unit,
    onRename: (String) -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onPin: (() -> Unit)? = null,
    onCreateWorktree: ((String?, String?, Boolean) -> Unit)? = null,
    loadBranches: suspend (SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.RepoBranches? = { null },
    /** 開発のときの枝の形（null なら通常の行）。 */
    tree: TreeBranch? = null,
    /** 開発の並びの行（2 行目にブランチと変更量を出す）。更新順ではタイトルと時刻だけ。 */
    development: Boolean = false,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var worktree by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // 名前の無いワークツリーのセッションは、ブランチ名を名前にする（マスター指定 2026-11-24）
    val branchTitle = session.worktreeBranch?.let { it.removePrefix(stringResource(R.string.worktree_name_prefix)).ifEmpty { it } }
    val title = session.title ?: branchTitle ?: stringResource(R.string.session_untitled)
    val menuLabel = stringResource(R.string.session_menu_open_label)
    val highlight = selectionHighlight(selected)
    if (tree != null) {
        // 枝（親のフォルダから縦の線、自分の所で角を丸めて横に折れる）。最後の行は自分の所で縦の線を止める。
        // 線は太めで端も丸く（M3 の丸みに合わせる。マスター指定 2026-11-23）
        val guide = MaterialTheme.colorScheme.outlineVariant
        val density = LocalDensity.current
        val guideX = with(density) { TreeGuideX.toPx() }
        val tick = with(density) { TreeTick.toPx() }
        val radius = with(density) { TreeCornerRadius.toPx() }
        val stroke = remember(density) { Stroke(width = with(density) { TreeStroke.toPx() }, cap = StrokeCap.Round) }
        Box(
            modifier.fillMaxWidth().drawWithCache {
                val mid = size.height / 2
                val branch = Path().apply {
                    moveTo(guideX, 0f)
                    lineTo(guideX, mid - radius)
                    quadraticTo(guideX, mid, guideX + radius, mid)
                    lineTo(guideX + tick, mid)
                    if (tree != TreeBranch.LAST) {
                        moveTo(guideX, mid - radius)
                        lineTo(guideX, size.height)
                    }
                }
                onDrawBehind { drawPath(branch, guide, style = stroke) }
            },
        ) {
            Box(Modifier.padding(start = TreeChildStart, end = PanelItemInset)) {
                CompactSessionRow(session, development, title, timeLabel, highlight, menuLabel, onClick, child = true) { menuOpen = true }
                SessionMenu(session, menuOpen, onDismiss = { menuOpen = false }, onRename = { renaming = true },
                    onWorktree = if (onCreateWorktree != null) ({ worktree = true }) else null,
                    onArchive = onArchive, onDelete = { confirmDelete = true }, onPin = onPin)
            }
        }
    } else Box(modifier.padding(horizontal = PanelItemInset)) {
        // 更新順もフォルダ別と同じ1行の行（選んだ面がフォルダ別と同じ大きさになる。マスター指定 2026-11-23）
        CompactSessionRow(session, development, title, timeLabel, highlight, menuLabel, onClick) { menuOpen = true }
        SessionMenu(session, menuOpen, onDismiss = { menuOpen = false }, onRename = { renaming = true },
            onWorktree = if (onCreateWorktree != null) ({ worktree = true }) else null,
            onArchive = onArchive, onDelete = { confirmDelete = true }, onPin = onPin)
    }
    // ワークツリーのセッションは、何が起きるかを説明してから選んでもらう（マスター指定 2026-11-24）
    if (confirmDelete && session.worktreeBranch != null) {
        WorktreeDeleteDialog(
            session = session,
            title = title,
            onDismiss = { confirmDelete = false },
            onArchive = { confirmDelete = false; onArchive() },
            onDelete = { confirmDelete = false; onDelete() },
        )
    }
    // 削除は元に戻せないので確認する（AGENTS.md 2.7: 確認は AlertDialog）
    if (confirmDelete && session.worktreeBranch == null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.session_delete_title)) },
            text = { Text(stringResource(R.string.session_delete_body, title)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (renaming) {
        RenameDialog(initial = session.title.orEmpty(), onDismiss = { renaming = false }, onConfirm = { renaming = false; onRename(it) })
    }
    if (worktree && onCreateWorktree != null) {
        jp.miyavi.android.sumahoclaw.feature.chat.WorktreeSheet(session, onDismiss = { worktree = false }, loadBranches = loadBranches) { name, base, fork ->
            worktree = false
            onCreateWorktree(name, base, fork)
        }
    }
}

/** セッションの1行（タイトル・時刻・目印）。後ろに選んだ面を敷く。更新順・フォルダ別で共通。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactSessionRow(
    session: SessionSummary,
    /** 開発の並びの行か。開発では 2 行目にブランチ（ワークツリー）と変更量、更新順ではタイトルと時刻だけ（マスター指定 2026-11-24）。 */
    development: Boolean,
    title: String,
    timeLabel: String?,
    highlight: SelectionHighlight,
    menuLabel: String,
    onClick: () -> Unit,
    /** 親（元のセッション）の下にぶら下がる行か。リポジトリは親で分かるので、名前の下に出さない。 */
    child: Boolean = false,
    /** 時刻の左の印（無ければ、ピン留めならピン）。 */
    marker: SessionMarker? = if (session.pinned) SessionMarker.PINNED else null,
    onLongClick: () -> Unit,
) {
    // 2 行目: ワークツリーはそのブランチ、ほかは作業フォルダの今のブランチ（Git でなければ出さない）。変更量は作業フォルダの未コミットの分
    val folder = session.cwd?.trimEnd('/')
    val prefix = stringResource(R.string.worktree_name_prefix)
    val branch = if (!development) null
    else session.worktreeBranch?.let { it.removePrefix(prefix).ifEmpty { it } } ?: folder?.let { LocalHeadBranches.current[it] }
    val diff = if (!development) null else folder?.let { LocalFolderDiffs.current[it] }
    val twoLines = branch != null || diff != null
    // 名前の大きさ: チャットは 16sp（bodyLarge）、開発は 2 行目があるので 14sp（bodyMedium）（マスター指定 2026-12-06）
    val titleStyle = if (development) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
    Box {
        SelectionPill(highlight)
        Row(
            Modifier
                .fillMaxWidth()
                // 2 行の行は M3 の 2 行の一覧と同じ高さ（64dp）と上下 12dp（マスター指定 2026-11-24）
                .heightIn(min = if (twoLines) Dimens.listItemTwoLine else Dimens.minTouchTarget)
                .combinedClickable(
                    interactionSource = highlight.interactions,
                    indication = null,
                    onClick = onClick,
                    onLongClick = { haptics.longPress(); onLongClick() },
                    onLongClickLabel = menuLabel,
                    // 長押しの触覚は設定に従わせる（AGENTS.md 2.12）
                    hapticFeedbackEnabled = false,
                )
                .padding(horizontal = Spacing.m, vertical = if (twoLines) Spacing.m else Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (twoLines) {
                // 開発の 2 行。左に 名前／リポジトリ · ⑂ ブランチ +変更量（量はブランチのすぐ横）、
                // 右に時刻を 2 行の真ん中に一回り大きく（マスター指定 2026-11-24）
                val repo = session.projectFolder?.substringAfterLast('/')?.takeIf { !child && it.isNotBlank() }
                val selectedColor = highlight.headline.takeIf { it != MaterialTheme.colorScheme.onSurface }
                val metaColor = selectedColor ?: MaterialTheme.colorScheme.onSurfaceVariant
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    // ピン留めの印は名前の前（マスター指定 2026-12-06）
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        marker?.let { Icon(painterResource(it.icon), contentDescription = stringResource(it.description), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(Dimens.smallIcon)) }
                        Text(
                            title,
                            style = titleStyle,
                            color = highlight.headline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        repo?.let {
                            Text(
                                if (branch != null || diff != null) "$it ·" else it,
                                style = MaterialTheme.typography.labelSmall,
                                color = metaColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        branch?.let { WorktreeBranchLabel(it, highlight.headline, worktree = session.worktreeBranch != null) }
                        diff?.let { DiffTotalsText(it, selectedColor) }
                    }
                }
                TrailingTime(timeLabel, metaColor)
                SessionMarks(session)
            } else {
                // 1 行: 左にセッション名（前にピン留めの印）、右に時刻と実行中・未読の印（マスター指定 2026-12-06）
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    marker?.let { Icon(painterResource(it.icon), contentDescription = stringResource(it.description), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(Dimens.smallIcon)) }
                    Text(
                        title,
                        style = titleStyle,
                        color = highlight.headline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                TrailingTime(timeLabel, MaterialTheme.colorScheme.onSurfaceVariant)
                SessionMarks(session)
            }
        }
    }
}

/** 行の右の時刻（その右に実行中・未読の印を置く。ピン留めの印は名前の前。マスター指定 2026-12-06）。 */
@Composable
private fun TrailingTime(timeLabel: String?, color: Color) {
    timeLabel?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1) }
}

/** 行の時刻の左に添える印（ピン留め）。 */
private enum class SessionMarker(val icon: Int, val description: Int) {
    PINNED(R.drawable.ic_huge_pin, R.string.session_pinned_cd),
}

/** セッションの変更量を読む（会話の画面が渡す。ワークツリーの削除の確認で使う）。 */
val LocalDiffLoader = androidx.compose.runtime.staticCompositionLocalOf<suspend (SessionSummary) -> jp.miyavi.android.sumahoclaw.core.data.SessionDiff?> { { null } }

/** 作業フォルダごとの未コミットの変更量（会話の画面が渡す）。 */
val LocalFolderDiffs = androidx.compose.runtime.compositionLocalOf<Map<String, jp.miyavi.android.sumahoclaw.core.data.DiffTotals>> { emptyMap() }

/** タブの未読のバッジに出す最大の数（超えたら「99+」）。 */
private const val UNREAD_BADGE_MAX = 99

/** タブの未読のバッジの拡大率（M3 の標準の大きさに対して。マスター指定 2026-12-06）。 */
private const val UNREAD_BADGE_SCALE = 1.2f

/** 自動化を実行中のエージェント（会話の画面が渡す。一覧には出さず、作業中の印にだけ使う）。 */
val LocalAutomationBusy = androidx.compose.runtime.compositionLocalOf<Set<String>> { emptySet() }

/** エージェントごとの自動化の件数（会話の画面が渡す）。 */
val LocalAutomationCounts = androidx.compose.runtime.compositionLocalOf<Map<String, Int>> { emptyMap() }

/** 自動化の件数を数え直す（会話の画面が渡す。パネルを開いたとき・エージェントを替えたときに呼ぶ）。 */
val LocalAutomationCountLoader = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }

/** 作業フォルダごとの今のブランチ（会話の画面が渡す）。 */
val LocalHeadBranches = androidx.compose.runtime.compositionLocalOf<Map<String, String>> { emptyMap() }

/** 行のブランチ（アイコンと名前。長い名前は省略記号）。 */
@Composable
private fun WorktreeBranchLabel(branch: String, rowColor: Color, worktree: Boolean = false) {
    val shown = branch
    val cd = stringResource(if (worktree) R.string.session_worktree_label_cd else R.string.session_worktree_cd, branch)
    // 選んだ行（色の付いた面）の上では行の文字色に合わせ、ふだんは補足の色
    val color = if (rowColor == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else rowColor
    Row(
        Modifier.widthIn(max = Dimens.branchLabelMaxWidth).semantics(mergeDescendants = true) { contentDescription = cd },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(painterResource(R.drawable.ic_huge_branch), contentDescription = null, tint = color, modifier = Modifier.size(Dimens.smallIcon))
        Text(shown, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 実行中・未読の目印（実行中 = tertiary、未読 = primary。AGENTS.md 2.2）。
 * 実行中は形を変えながら回る LoadingIndicator（Expressive。マスター指定 2026-12-13。以前は小さな CircularProgressIndicator）、
 * 終わったら未読の点。両方は同時に出さない（実行中を優先。マスター指定 2026-11-24）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SessionMarks(session: SessionSummary) {
    when {
        session.running -> {
            val cd = stringResource(R.string.session_running_cd)
            LoadingIndicator(
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(Dimens.runningLoadingIndicator).semantics { contentDescription = cd },
            )
        }
        session.unread -> {
            val cd = stringResource(R.string.session_unread_cd)
            Box(Modifier.size(Dimens.unreadDot).background(MaterialTheme.colorScheme.primary, CircleShape).semantics { contentDescription = cd })
        }
        // 印が無いときは場所を取らず、時刻を右端にそろえる（マスター指定 2026-12-05。以前は点の分を空けていた）
        else -> Unit
    }
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.session_rename_title)) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** 開発の並びの 1 行。 */
internal sealed interface DevRow {
    /** プロジェクトの見出し（ワークツリーはあるが、元のセッションが無いときだけ）。 */
    data class Header(val folder: String?, val count: Int) : DevRow
    /** セッションの行。[tree] があれば親の下の枝。[underHeader] は見出しの下の枝のときの見出しの id（閉じる用）。 */
    data class Session(val session: SessionSummary, val tree: TreeBranch? = null, val underHeader: String? = null) : DevRow
}

/**
 * 開発の並び（マスター指定 2026-11-24）。プロジェクトごとに:
 * - ワークツリーが無い: セッションをそのまま 1 行ずつ
 * - ワークツリーがある: いちばん新しい元のセッションを親にし、その下にワークツリーを枝で。ほかの元のセッションは続けて 1 行ずつ
 * - ワークツリーだけ（元のセッションが無い）: プロジェクトの見出しを親にする
 */
internal fun developmentRows(groups: List<Pair<String?, List<SessionSummary>>>): List<DevRow> = buildList {
    groups.forEach { (folder, rows) ->
        val worktrees = rows.filter { it.worktreeBranch != null }
        val mains = rows.filter { it.worktreeBranch == null }
        if (worktrees.isEmpty()) {
            mains.forEach { add(DevRow.Session(it)) }
            return@forEach
        }
        val parent = mains.firstOrNull()
        val headerId = if (parent == null) folder ?: "" else null
        if (parent != null) add(DevRow.Session(parent)) else add(DevRow.Header(folder, worktrees.size))
        worktrees.forEachIndexed { index, wt ->
            add(DevRow.Session(wt, if (index == worktrees.lastIndex) TreeBranch.LAST else TreeBranch.MIDDLE, headerId))
        }
        mains.drop(1).forEach { add(DevRow.Session(it)) }
    }
}

/**
 * 開発のピン留めの段（マスター指定 2026-12-07）。ピン留めしたワークツリーでないセッションの下に、同じプロジェクトの
 * ピン留めしていないワークツリーを枝で付ける。同じプロジェクトにピン留めが 2 つ以上あれば、更新のいちばん新しい方を親にする
 * （[pinned] は新しい順）。返すのは ピン留めの段の行 と、枝に付けなかった残りのセッション。
 */
internal fun pinnedDevelopmentRows(pinned: List<SessionSummary>, active: List<SessionSummary>): Pair<List<DevRow.Session>, List<SessionSummary>> {
    val parents = pinned.filter { it.worktreeBranch == null && it.projectFolder != null }
        .groupBy { it.projectFolder }
        .mapValues { (_, rows) -> rows.first().key }
    val children = active.filter { it.worktreeBranch != null && it.projectFolder in parents }
        .groupBy { parents.getValue(it.projectFolder) }
    val rows = buildList {
        pinned.forEach { session ->
            add(DevRow.Session(session))
            val branches = children[session.key].orEmpty()
            branches.forEachIndexed { index, wt ->
                add(DevRow.Session(wt, if (index == branches.lastIndex) TreeBranch.LAST else TreeBranch.MIDDLE))
            }
        }
    }
    val adopted = children.values.flatten().mapTo(mutableSetOf()) { it.key }
    return rows to active.filterNot { it.key in adopted }
}

/** 作業フォルダごとのまとまり（まとまりは中のいちばん新しい更新日時の順。作業フォルダの無いものは最後）。 */
internal fun groupByFolder(sessions: List<SessionSummary>): List<Pair<String?, List<SessionSummary>>> =
    sessions.groupBy { it.projectFolder }
        .map { (folder, rows) -> folder to rows.sortedByDescending { it.updatedAt ?: 0 } }
        .sortedWith(compareBy<Pair<String?, List<SessionSummary>>> { it.first == null }.thenByDescending { it.second.first().updatedAt ?: 0 })

/**
 * 履歴の見え方の切り替え（チャット = 更新日時の順の一覧、開発 = プロジェクトごと）。誤って変えないよう、[HOLD_TO_SWITCH_MS] 長押しで入れ替える
 * （マスター指定 2026-12-07。以前は押すたびに入れ替わった）。押しているあいだボタンが横に回り、半分を過ぎると次の見え方の面が見え、
 * 回りきった所で切り替わる。押しているあいだは刻みの触感が [HOLD_TICKS] 回鳴り、切り替わった瞬間に強い 1 回を鳴らす（マスター指定 2026-12-07）。
 * 途中で離すとばねで元の向きに戻る。TalkBack ではダブルタップで切り替わる。
 */
@Composable
private fun GroupingToggle(grouping: SessionGrouping, modifier: Modifier = Modifier, onChange: (SessionGrouping) -> Unit) {
    val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
    val next = if (grouping == SessionGrouping.UPDATED) SessionGrouping.FOLDER else SessionGrouping.UPDATED
    // 回り具合（0 = 今の見え方、1 = 回りきって切り替わる）。描くときだけ読み、押しているあいだ組み立て直さない
    val flip = remember { Animatable(0f) }
    val backFace by remember { androidx.compose.runtime.derivedStateOf { flip.value > FLIP_HALF } }
    val shown = if (backFace) next else grouping
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val springBack = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val currentNext by androidx.compose.runtime.rememberUpdatedState(next)
    val currentOnChange by androidx.compose.runtime.rememberUpdatedState(onChange)
    val currentSpring by androidx.compose.runtime.rememberUpdatedState(springBack)
    // チャット ⇔ 開発 は 2 つを選ぶ切り替え（AGENTS.md 2.12）。長押しで回りきったときは holdDone、TalkBack のダブルタップは select
    fun switchNow(byHold: Boolean) {
        if (byHold) haptics.holdDone() else haptics.select()
        currentOnChange(currentNext)
    }
    val holdLabel = stringResource(R.string.panel_group_hold_label)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.primary) {
        Row(
            modifier
                .heightIn(min = Dimens.compactTouchTarget)
                .clip(ButtonDefaults.textShape)
                .indication(interaction, ripple())
                .semantics(mergeDescendants = true) {
                    role = androidx.compose.ui.semantics.Role.Button
                    onClick(label = holdLabel) { switchNow(byHold = false); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val press = androidx.compose.foundation.interaction.PressInteraction.Press(down.position)
                        interaction.tryEmit(press)
                        // 回り具合は経過時間で決める（指を離すまで一定の速さで回り、[HOLD_TO_SWITCH_MS] で回りきる）。戻っている途中でも、そこから回し直す
                        val hold = scope.launch {
                            val from = flip.value.coerceAtLeast(0f)
                            val start = androidx.compose.runtime.withFrameNanos { it }
                            // 刻みは回り具合を [HOLD_TICKS] + 1 等分した境を越えたときに鳴らす（最後の境 = 切り替わりは holdDone）。回し直しは今の角度の段から
                            var tick = (from * (HOLD_TICKS + 1)).toInt()
                            while (true) {
                                val progress = from + (androidx.compose.runtime.withFrameNanos { it } - start) / NANOS_PER_MS / HOLD_TO_SWITCH_MS
                                if (progress >= 1f) break
                                val step = (progress * (HOLD_TICKS + 1)).toInt()
                                if (step > tick) {
                                    tick = step
                                    haptics.holdTick()
                                }
                                flip.snapTo(progress)
                            }
                            switchNow(byHold = true)
                            // 切り替えたので、次の見え方が正面（0）になる
                            flip.snapTo(0f)
                        }
                        val up = waitForUpOrCancellation()
                        interaction.tryEmit(
                            if (up != null) androidx.compose.foundation.interaction.PressInteraction.Release(press)
                            else androidx.compose.foundation.interaction.PressInteraction.Cancel(press),
                        )
                        if (hold.isActive) {
                            hold.cancel()
                            scope.launch { flip.animateTo(0f, currentSpring) }
                        }
                    }
                }
                .padding(ButtonDefaults.TextButtonContentPadding)
                .graphicsLayer {
                    // 0 → 90° で横向きになり、そこから次の面を -90° → 0° で見せる（裏返った文字を見せない）
                    val angle = flip.value * FLIP_DEGREES
                    rotationY = if (angle > FLIP_DEGREES / 2) angle - FLIP_DEGREES else angle
                    cameraDistance = FLIP_CAMERA_DISTANCE * density
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(if (shown == SessionGrouping.FOLDER) R.drawable.ic_huge_source_code else R.drawable.ic_huge_ai_chat),
                contentDescription = null,
                modifier = Modifier.size(Dimens.smallIcon),
            )
            Text(
                stringResource(if (shown == SessionGrouping.FOLDER) R.string.panel_group_folder else R.string.panel_group_updated),
                style = panelPartLabelStyle(),
                modifier = Modifier.padding(start = Spacing.xs),
            )
        }
    }
}

/** チャット ⇔ 開発 を切り替えるまでの長押しの長さ（マスター指定 2026-12-07）。 */
private const val HOLD_TO_SWITCH_MS = 600f
/** 切り替わるまでに鳴らす刻みの数（0.6 秒を 6 等分して 100ms おき。切り替わりの 1 回は別）。 */
private const val HOLD_TICKS = 5
private const val NANOS_PER_MS = 1_000_000f
/** 回りきるまでの角度（半回転で次の面）。 */
private const val FLIP_DEGREES = 180f
private const val FLIP_HALF = 0.5f
/** 横に回すときのカメラの遠さ（近いと端が大きくゆがむ）。 */
private const val FLIP_CAMERA_DISTANCE = 12f

/** 作業フォルダの見出し（親の行。フォルダ名と件数）。押すと開閉。フルパスは読み上げと長押しのラベルで分かる。 */
@Composable
private fun FolderHeader(folder: String?, count: Int, open: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val name = folder?.substringAfterLast('/')?.ifEmpty { folder } ?: stringResource(R.string.panel_folder_none)
    // 見出しはプロジェクトの名前と件数だけ。ブランチと変更量は各行に出す（マスター指摘 2026-11-24）
    CollapsibleHeader(
        R.drawable.ic_huge_folder, name, count, open, modifier,
        description = folder?.let { "$name, $it" },
        onToggle = onToggle,
    )
}

/**
 * 未コミットの変更の「+12 −3」（追加は tertiary、削除は error。変更量のシートと同じ色）。
 * 選んだ行（色の付いた面）の上では、色分けをやめて行の文字色 [selectedColor] にする（tertiary・error は塗った面で読みにくい）。
 */
@Composable
private fun DiffTotalsText(diff: jp.miyavi.android.sumahoclaw.core.data.DiffTotals, selectedColor: Color? = null) {
    val colors = MaterialTheme.colorScheme
    val cd = stringResource(R.string.session_diff_cd, diff.additions, diff.deletions)
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            withStyle(androidx.compose.ui.text.SpanStyle(color = selectedColor ?: colors.tertiary)) { append("+${diff.additions}") }
            append(" ")
            withStyle(androidx.compose.ui.text.SpanStyle(color = selectedColor ?: colors.error)) { append("−${diff.deletions}") }
        },
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier = Modifier.semantics { contentDescription = cd },
    )
}

/** 開閉できる見出しの行（作業フォルダ・アーカイブ済み）。アイコン・名前・件数・開閉の矢印。 */
@Composable
private fun CollapsibleHeader(
    icon: Int,
    name: String,
    count: Int,
    open: Boolean,
    modifier: Modifier = Modifier,
    description: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val toggleLabel = stringResource(if (open) R.string.panel_folder_collapse else R.string.panel_folder_expand)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = PanelItemInset)
            .clip(CircleShape)
            .clickable(onClickLabel = toggleLabel, onClick = onToggle)
            .heightIn(min = Dimens.minTouchTarget)
            .padding(start = PanelTextInset - PanelItemInset, end = Spacing.m, top = Spacing.s, bottom = Spacing.s)
            .semantics { description?.let { contentDescription = it } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(Dimens.smallIcon))
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing?.invoke()
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Icon(
            painterResource(if (open) R.drawable.ic_huge_arrow_up else R.drawable.ic_huge_arrow_down),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(Dimens.smallIcon),
        )
    }
}

/**
 * ワークツリーで分ける（セッションの長押しメニュー）。ブランチ名（空なら Gateway が会話のタイトルから付ける）、
 * 元にするブランチ（空なら今のブランチ）、会話を引き継ぐか。
 */
/** フォルダの下の行の、枝の形。 */
internal enum class TreeBranch { MIDDLE, LAST }

/** 枝の縦の線の位置（フォルダのアイコンの中ほど）、横の線の長さ、線の太さ、子の行の始まり。 */
private val TreeGuideX = PanelTextInset + Dimens.smallIcon / 2
private val TreeTick = Spacing.m
private val TreeStroke = 2.dp
private val TreeCornerRadius = Spacing.s
private val TreeChildStart = PanelTextInset + Dimens.smallIcon / 2 + Spacing.m

/**
 * クリップボードに写すセッションの情報（マスター指定 2026-11-28）。`sessions_history` などで会話を指すときに使う。
 * ID は Gateway のセッション ID（無ければ空）、Key は会話の鍵、Name は表示名（無ければ [untitled]）。
 */
internal fun sessionInfoText(session: SessionSummary, untitled: String): String = listOf(
    "SessionID: ${session.sessionId.orEmpty()}",
    "SessionKey: ${session.key}",
    "SessionName: ${session.title ?: untitled}",
).joinToString("\n")

/** 「セッション情報をコピー」の項目（長押しメニューの先頭）。 */
@Composable
private fun CopySessionInfoItem(session: SessionSummary, onDismiss: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val untitled = stringResource(R.string.session_untitled)
    DropdownMenuItem(
        text = { Text(stringResource(R.string.session_menu_copy_info)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_huge_copy), contentDescription = null) },
        onClick = {
            val text = sessionInfoText(session, untitled)
            onDismiss()
            // 端末が「コピーしました」を出すので、アプリからは知らせない（Android 13 以上）
            scope.launch {
                clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText(session.title ?: untitled, text)))
            }
        },
    )
}

/** セッションの長押しメニュー（ピン留め・情報をコピー・名前を変更・ワークツリーで分岐・アーカイブ・削除）。 */
@Composable
private fun SessionMenu(
    session: SessionSummary,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onWorktree: (() -> Unit)?,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onPin: (() -> Unit)? = null,
) {
    GlassDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        // 先頭にピン留め・ピン留めを外す（アーカイブ済みには出さない。マスター指定 2026-12-05）
        if (onPin != null && !session.archived) {
            DropdownMenuItem(
                text = { Text(stringResource(if (session.pinned) R.string.session_menu_unpin else R.string.session_menu_pin)) },
                leadingIcon = { Icon(painterResource(if (session.pinned) R.drawable.ic_huge_pin_off else R.drawable.ic_huge_pin), contentDescription = null) },
                onClick = { onDismiss(); onPin() },
            )
        }
        CopySessionInfoItem(session, onDismiss)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.session_menu_rename)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_huge_edit), contentDescription = null) },
            onClick = { onDismiss(); onRename() },
        )
        // 作業フォルダのある会話から、ワークツリーのセッションを分ける
        if (onWorktree != null && session.cwd != null && !session.archived) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.session_menu_worktree)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_huge_branch), contentDescription = null) },
                onClick = { onDismiss(); onWorktree() },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(if (session.archived) R.string.session_menu_unarchive else R.string.session_menu_archive)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_huge_archive), contentDescription = null) },
            onClick = { onDismiss(); onArchive() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.session_menu_delete), color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_huge_delete), contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

/** 看板の画像を、画面の透かす元に重ねる順（ガラスのボタンが画像を透かすように）。 */
private const val HERO_HAZE_Z = 1f

/**
 * 名前の行から下を、看板の下端へ向けて上にずらす量（看板の溶けている所に名前を載せる。ずらした分だけ看板に重なる）。
 * マスター指定（2026-12-05。32dp・26dp・12dp では上がりすぎた）。
 */
private val HeroOverlap = Spacing.s

/** 上へ [overlap] だけずらして置き、その分だけ高く測る（下の端は親のまま。前の部品の下端に重ねる）。 */
private fun Modifier.overlapTop(overlap: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = overlap.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minHeight = (constraints.minHeight + extra).coerceAtMost(androidx.compose.ui.unit.Constraints.Infinity),
            maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + extra else constraints.maxHeight,
        ),
    )
    layout(placeable.width, (placeable.height - extra).coerceAtLeast(0)) { placeable.place(0, -extra) }
}

/** 親の大きさに合わせたうえで、上へ [overhang] だけはみ出して描く（大きさは親のまま）。 */
private fun Modifier.overhangTop(overhang: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = overhang.roundToPx()
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(width, height + extra))
    layout(width, height) { placeable.place(0, -extra) }
}

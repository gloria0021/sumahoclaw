package jp.miyavi.android.sumahoclaw.feature.automation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeState
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassDropdownMenu
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassMenuDivider
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassMenuGroupLabel
import jp.miyavi.android.sumahoclaw.core.settings.AutomationGrouping
import jp.miyavi.android.sumahoclaw.core.settings.AutomationOrder
import jp.miyavi.android.sumahoclaw.core.settings.AutomationSort
import jp.miyavi.android.sumahoclaw.feature.settings.ReorderDragState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import jp.miyavi.android.sumahoclaw.core.designsystem.motionItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.Automation
import jp.miyavi.android.sumahoclaw.core.data.CronRunStatus
import jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.FloatingIconButton
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassSnackbarHost
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.feature.files.LoadingOrFailed

/** 自動化の一覧の ViewModel をつなぐ部分。 */
@Composable
internal fun AutomationsScreen(viewModel: AutomationsViewModel, agentName: String, onOpen: (Automation) -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val messages = automationMessages()
    // 画面に出るたびに読み直す（詳細で変えた内容・実行の結果を映す）
    LaunchedEffect(viewModel) { viewModel.refresh() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event -> messages(event)?.let { snackbar.showSnackbar(it) } }
    }
    AutomationsContent(
        agentName, state, snackbar, onBack, viewModel::refresh, onOpen, viewModel::setEnabled,
        sortActions = AutomationSortActions(viewModel::setGrouping, viewModel::setOrder, viewModel::reorder),
    )
}

@Composable
internal fun AutomationsContent(
    agentName: String,
    state: AutomationListUi,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (Automation) -> Unit,
    onToggle: (Automation, Boolean) -> Unit,
    sortActions: AutomationSortActions = AutomationSortActions(),
) {
    val hazeState = rememberHazeState()
    val custom = state.sort.order == AutomationOrder.CUSTOM
    // 並べ替えのあいだだけ持ち手を出す（普段はカスタム順でも隠す。マスター指定 2026-12-08）。行の長押しか、並び順で「カスタム」を選ぶと入る
    var reordering by rememberSaveable { mutableStateOf(false) }
    val startReorder = {
        if (!custom) sortActions.setOrder(AutomationOrder.CUSTOM)
        reordering = true
    }
    BackHandler(enabled = reordering) { reordering = false }
    ProvideScreenHaze(hazeState) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                AppTitleBar(
                    hazeState = hazeState,
                    title = {
                        Column {
                            Text(stringResource(if (reordering) R.string.automation_reorder_title else R.string.automations_title), style = MaterialTheme.typography.titleMedium)
                            Text(agentName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        FloatingIconButton(hazeState, painterResource(R.drawable.ic_huge_chevron_left), stringResource(R.string.back_cd), onBack,
                            modifier = Modifier.padding(start = Spacing.s))
                    },
                    // 並び替えは右上（サピエンスのタスクの並び替えと同じアイコンとメニュー。マスター指定 2026-12-08）
                    // 並べ替えているあいだは、並び替えの代わりに完了
                    actions = {
                        if (reordering) {
                            FloatingIconButton(hazeState, painterResource(R.drawable.ic_huge_check), stringResource(R.string.automation_reorder_done_cd), { reordering = false },
                                modifier = Modifier.padding(end = Spacing.s))
                        } else {
                            AutomationSortMenu(hazeState, state.sort, sortActions, onCustom = startReorder)
                        }
                    },
                )
            },
            snackbarHost = { GlassSnackbarHost(snackbar, Modifier.navigationBarsPadding()) },
        ) { padding ->
            Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
                when {
                    state.jobs.isEmpty() && (state.loading || state.failed) ->
                        LoadingOrFailed(failed = state.failed, message = R.string.automations_load_failed, onRetry = onRetry, modifier = Modifier.padding(padding))
                    state.jobs.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.automations_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.l),
                        )
                    }
                    else -> AutomationList(
                        state, padding, onOpen, onToggle,
                        custom = custom,
                        reordering = reordering,
                        onStartReorder = startReorder,
                        onReorder = sortActions.reorder,
                    )
                }
            }
        }
    }
}

/** 並び替えの操作（画面からはこれだけを呼ぶ）。 */
internal class AutomationSortActions(
    val setGrouping: (AutomationGrouping) -> Unit = {},
    val setOrder: (AutomationOrder) -> Unit = {},
    val reorder: (List<String>) -> Unit = {},
)

/** 右上の並び替えのボタンとメニュー（カテゴリ → 区切り → 並び順。選んでいるものにチェック）。 */
@Composable
private fun AutomationSortMenu(hazeState: HazeState, sort: AutomationSort, actions: AutomationSortActions, onCustom: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(end = Spacing.s)) {
        FloatingIconButton(hazeState, painterResource(R.drawable.ic_huge_arrow_up_down), stringResource(R.string.automation_sort_cd), { open = true })
        GlassDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val check: @Composable () -> Unit = { Icon(painterResource(R.drawable.ic_huge_check), contentDescription = null) }
            GlassMenuGroupLabel(stringResource(R.string.automation_sort_grouping))
            listOf(AutomationGrouping.NONE to R.string.automation_sort_grouping_none, AutomationGrouping.ENABLED to R.string.automation_sort_grouping_enabled)
                .forEach { (grouping, label) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        trailingIcon = if (sort.grouping == grouping) check else null,
                        onClick = { actions.setGrouping(grouping) },
                    )
                }
            GlassMenuDivider()
            GlassMenuGroupLabel(stringResource(R.string.automation_sort_order))
            listOf(AutomationOrder.RUN to R.string.automation_sort_order_run, AutomationOrder.CUSTOM to R.string.automation_sort_order_custom)
                .forEach { (order, label) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        trailingIcon = if (sort.order == order) check else null,
                        onClick = {
                            // カスタムを選んだら、そのまま並べ替えに入る
                            if (order == AutomationOrder.CUSTOM) {
                                open = false
                                onCustom()
                            } else {
                                actions.setOrder(order)
                            }
                        },
                    )
                }
        }
    }
}

/**
 * 一覧。カテゴリが有効・無効なら見出しの下に分ける。並べ替えているあいだは、スイッチの代わりに出る持ち手を上下に動かすと並べ替わり、
 * 離したときに覚える（見出しをまたいでは動かさない。設定のエージェントの並べ替えと同じ作り）。
 */
@Composable
private fun AutomationList(
    state: AutomationListUi,
    padding: PaddingValues,
    onOpen: (Automation) -> Unit,
    onToggle: (Automation, Boolean) -> Unit,
    custom: Boolean,
    reordering: Boolean,
    onStartReorder: () -> Unit,
    onReorder: (List<String>) -> Unit,
) {
    // ドラッグのあいだは手元の並びで動かし、離したときに覚える
    var sections by remember(state.sections) { mutableStateOf(state.sections) }
    val latestSections by rememberUpdatedState(sections)
    val listState = rememberLazyListState()
    val drag = remember { ReorderDragState() }
    fun move(section: Int, from: Int, to: Int) {
        val jobs = sections[section].jobs
        if (from == to || to !in jobs.indices) return
        sections = sections.toMutableList().also { all ->
            all[section] = all[section].copy(jobs = jobs.toMutableList().apply { add(to, removeAt(from)) })
        }
    }
    fun commit() = onReorder(latestSections.flatMap { s -> s.jobs.map(Automation::id) })
    val moveUp = stringResource(R.string.settings_agents_move_up)
    val moveDown = stringResource(R.string.settings_agents_move_down)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            section.enabled?.let { enabled ->
                item(key = "header-$enabled", contentType = "header") {
                    Text(
                        stringResource(if (enabled) R.string.automation_enabled else R.string.automation_disabled),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = motionItem().widthIn(max = Dimens.maxReadingWidth).fillMaxWidth()
                            .padding(start = Spacing.l + Spacing.l, end = Spacing.l, top = Spacing.l, bottom = Spacing.s)
                            .semantics { heading() },
                    )
                }
            }
            itemsIndexed(section.jobs, key = { _, job -> job.id }, contentType = { _, _ -> "job" }) { index, job ->
                val dragging = drag.id == job.id
                val ids = section.jobs.map(Automation::id)
                // 有効・無効を切り替えると並びが変わるので、行は今の位置から新しい位置へ動かす（ドラッグ中の行は指に付いていく）
                AutomationRow(
                    job, onOpen = { onOpen(job) }, onToggle = { onToggle(job, it) },
                    reordering = reordering,
                    onStartReorder = onStartReorder,
                    first = index == 0,
                    last = index == section.jobs.lastIndex,
                    dragging = dragging,
                    // 並べ替えているあいだは、持ち手を触ってすぐに動かせる
                    dragHandle = Modifier.pointerInput(job.id, sectionIndex) {
                        detectDragGestures(
                            onDragStart = { drag.start(job.id) },
                            onDragEnd = { drag.stop(); commit() },
                            onDragCancel = { drag.stop(); commit() },
                            onDrag = { change, amount ->
                                change.consume()
                                drag.offset += amount.y
                                drag.swapIfCrossed(listState, latestSections[sectionIndex].jobs.map(Automation::id)) { from, to -> move(sectionIndex, from, to) }
                            },
                        )
                    },
                    modifier = (if (dragging) Modifier.zIndex(1f) else motionItem())
                        .graphicsLayer { if (dragging) translationY = drag.offset }
                        .widthIn(max = Dimens.maxReadingWidth).fillMaxWidth()
                        // TalkBack からも並べ替えられるように（AGENTS.md 2.11）
                        .then(
                            if (!custom) Modifier else Modifier.semantics {
                                customActions = listOfNotNull(
                                    CustomAccessibilityAction(moveUp) { move(sectionIndex, index, index - 1); commit(); true }.takeIf { index > 0 },
                                    CustomAccessibilityAction(moveDown) { move(sectionIndex, index, index + 1); commit(); true }.takeIf { index < ids.lastIndex },
                                )
                            },
                        ),
                )
            }
        }
    }
}

/**
 * 一覧の 1 件（マスター指定 2026-12-08）。縦に積む: 1 段目にいつ動くか（時刻か間隔を大きく、右に繰り返し方を小さく）、
 * 2 段目に名前、3 段目に次回・前回。右にスイッチ。押すと詳細、長押しで並べ替え。並べ替えているあいだはスイッチが持ち手に入れ替わる。
 * 1 件ずつ角丸の面に載せ、固まり（有効・無効）の外側の角を大きく、項目どうしが接する角を小さくする
 * （Expressive の項目のまとめ方。リストの項目を角丸にしない決まりの、この画面だけの例外。`docs/design/screens.md`）
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AutomationRow(
    job: Automation,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    reordering: Boolean,
    onStartReorder: () -> Unit,
    dragHandle: Modifier,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    dragging: Boolean = false,
) {
    val openLabel = stringResource(R.string.automation_open_cd, job.name)
    val reorderLabel = stringResource(R.string.automation_reorder_start_label)
    val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val shape = remember(shapes, first, last) {
        val outer = shapes.extraLarge.topStart
        val joint = shapes.small.topStart
        shapes.extraLarge.copy(
            topStart = if (first) outer else joint,
            topEnd = if (first) outer else joint,
            bottomStart = if (last) outer else joint,
            bottomEnd = if (last) outer else joint,
        )
    }
    Row(
        modifier
            .padding(horizontal = Spacing.l)
            .padding(top = if (first) 0.dp else Dimens.segmentedItemGap)
            .clip(shape)
            .background(if (dragging) colors.surfaceContainerHighest else colors.surfaceContainer)
            .combinedClickable(
                enabled = !reordering,
                onClickLabel = openLabel,
                onClick = onOpen,
                onLongClickLabel = reorderLabel,
                onLongClick = { haptics.longPress(); onStartReorder() },
                // 長押しの触覚は設定に従わせる（AGENTS.md 2.12）
                hapticFeedbackEnabled = false,
            )
            .padding(start = Spacing.l, end = Spacing.m, top = Spacing.m, bottom = Spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        // 1 段目に名前（名前の 1.125 倍 = 既定で 18sp）、2 段目にいつ動くかのピルと次回・前回（マスター指定 2026-12-08）。
        // 名前は行の高さの上下に余白を持つので、上の余白を 12dp・段のあいだを 12dp・下の余白を 16dp にして見た目の間をそろえる
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            val titleBase = MaterialTheme.typography.titleMedium
            val titleStyle = remember(titleBase) {
                titleBase.copy(fontSize = titleBase.fontSize * AUTOMATION_NAME_SCALE, lineHeight = titleBase.lineHeight * AUTOMATION_NAME_SCALE)
            }
            Text(job.name, style = titleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // いつ動くかは、繰り返し方を先に（毎日 8:00・毎時 0分・1時間ごと）1 つのピルで囲んで目立たせる。
            // 色は自分の吹き出しと同じ（マスター指定 2026-12-08）。無効のものは面も文字も引いた色にする
            val accent = jp.miyavi.android.sumahoclaw.core.designsystem.accentContainer()
            // 次回・前回はピルの右に（マスター指定 2026-12-08）。ピルは長い式でも幅を取りすぎないよう上限を付ける
            // ピルは右の次回・前回（2 行）と同じ高さまで伸ばす（マスター指定 2026-12-08）
            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                // 数字（時刻・間隔）だけを大きく（titleMedium の 1.25 倍 = 既定で 20sp）、「毎時」「毎日」などの言葉は titleMedium（マスター指定 2026-12-08）。
                // 式のまま出す Cron は数字を大きくしない
                val text = scheduleText(job.schedule)
                val plain = remember(job.schedule) { summarizeSchedule(job.schedule) is ScheduleSummary.Raw }
                val base = MaterialTheme.typography.titleMedium
                val styled = remember(text, plain, base) {
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(text)
                        if (!plain) SCHEDULE_NUMBER.findAll(text).forEach { match ->
                            addStyle(androidx.compose.ui.text.SpanStyle(fontSize = base.fontSize * SCHEDULE_NUMBER_SCALE), match.range.first, match.range.last + 1)
                        }
                    }
                }
                Box(
                    Modifier
                        .widthIn(max = Dimens.automationSchedulePillMaxWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(if (job.enabled) accent.container else colors.surfaceContainerHighest)
                        .padding(horizontal = Spacing.m, vertical = Spacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        styled,
                        style = base,
                        color = if (job.enabled) accent.content else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                RunLine(job, Modifier.weight(1f), stacked = true)
            }
        }
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = reordering,
            transitionSpec = {
                (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = TRAILING_SWAP_SCALE)) togetherWith
                    (fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastSpatialSpec(), targetScale = TRAILING_SWAP_SCALE))
            },
            contentAlignment = Alignment.CenterEnd,
            label = "automationTrailing",
        ) { moving ->
            if (moving) {
                Box(Modifier.size(Dimens.minTouchTarget).then(dragHandle), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_huge_drag), contentDescription = null, tint = colors.onSurfaceVariant)
                }
            } else {
                val toggleLabel = stringResource(R.string.automation_toggle_cd, job.name)
                Switch(
                    checked = job.enabled,
                    onCheckedChange = jp.miyavi.android.sumahoclaw.core.designsystem.withToggleHaptics(onToggle),
                    // オンのときは丸の中にチェック（Expressive の標準の見せ方）
                    thumbContent = if (job.enabled) {
                        { Icon(painterResource(R.drawable.ic_huge_check), contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else null,
                    modifier = Modifier.semantics { contentDescription = toggleLabel },
                )
            }
        }
    }
}

/** いつ動くかのピルの中で大きくする数字（時刻・間隔・日）。 */
private val SCHEDULE_NUMBER = Regex("\\d+(:\\d+)?")

/** 自動化の名前の大きさ（`titleMedium` に対する割合。既定の 16sp で 18sp。マスター指定 2026-12-08）。 */
private const val AUTOMATION_NAME_SCALE = 1.125f

/** いつ動くかの数字の大きさ（`titleMedium` に対する割合。既定の 16sp で 20sp）。 */
private const val SCHEDULE_NUMBER_SCALE = 1.25f

/** スイッチと持ち手が入れ替わるときの大きさの割合。 */
private const val TRAILING_SWAP_SCALE = 0.6f

/**
 * 「次回 11 時間後 · 前回 13 時間前 ✓」。成功は文字ではなく小さなチェック（マスター指定 2026-12-08）、失敗は error の色で文字も残す。
 * 実行中は頭に「実行中」。読み上げは「成功」を文字で読む
 */
@Composable
internal fun RunLine(job: Automation, modifier: Modifier = Modifier, stacked: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val ok = job.lastRunAtMs != null && job.lastRunStatus == CronRunStatus.OK
    val okLabel = stringResource(R.string.automation_status_ok)
    val parts = buildList {
        if (job.runningAtMs != null) add(stringResource(R.string.automation_running) to colors.primary)
        if (job.enabled) job.nextRunAtMs?.let { add(stringResource(R.string.automation_next_run, relativeTime(it)) to colors.onSurfaceVariant) }
        job.lastRunAtMs?.let { last ->
            val status = if (ok) "" else job.lastRunStatus?.let { statusLabel(it) }.orEmpty()
            val color = if (job.lastRunStatus == CronRunStatus.ERROR) colors.error else colors.onSurfaceVariant
            add("${stringResource(R.string.automation_last_run, relativeTime(last))} $status".trim() to color)
        }
    }
    if (parts.isEmpty()) return
    val spoken = parts.joinToString(" · ") { it.first } + if (ok) " $okLabel" else ""
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            parts.forEachIndexed { index, (text, color) ->
                // stacked では 1 つずつ行を分ける（次回・前回を 2 行に）
                if (index > 0) append(if (stacked) "\n" else " · ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = color))
                append(text)
                pop()
            }
            if (ok) {
                append(" ")
                appendInlineContent(OK_ICON, okLabel)
            }
        },
        style = MaterialTheme.typography.labelMedium,
        color = colors.onSurfaceVariant,
        maxLines = if (stacked) parts.size else 2,
        overflow = TextOverflow.Ellipsis,
        inlineContent = if (!ok) emptyMap() else mapOf(
            OK_ICON to androidx.compose.foundation.text.InlineTextContent(
                androidx.compose.ui.text.Placeholder(1.em, 1.em, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter),
            ) {
                Icon(painterResource(R.drawable.ic_huge_check), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.fillMaxSize())
            },
        ),
        modifier = modifier.semantics { contentDescription = spoken },
    )
}

private const val OK_ICON = "ok"

@Composable
internal fun statusLabel(status: CronRunStatus): String = stringResource(
    when (status) {
        CronRunStatus.OK -> R.string.automation_status_ok
        CronRunStatus.ERROR -> R.string.automation_status_error
        CronRunStatus.SKIPPED -> R.string.automation_status_skipped
    },
)

/** 知らせの文言（無いものは null）。 */
@Composable
internal fun automationMessages(): (AutomationEvent) -> String? {
    val saved = stringResource(R.string.automation_saved)
    val started = stringResource(R.string.automation_run_started)
    val deleted = stringResource(R.string.automation_deleted)
    val problems = mapOf(
        AutomationProblem.LOAD to stringResource(R.string.automation_failed_load),
        AutomationProblem.TOGGLE to stringResource(R.string.automation_failed_toggle),
        AutomationProblem.SAVE to stringResource(R.string.automation_failed_save),
        AutomationProblem.CONFLICT to stringResource(R.string.automation_failed_conflict),
        AutomationProblem.RUN to stringResource(R.string.automation_failed_run),
        AutomationProblem.DELETE to stringResource(R.string.automation_failed_delete),
        AutomationProblem.NO_PERMISSION to stringResource(R.string.automation_failed_permission),
        AutomationProblem.INVALID_SCHEDULE to stringResource(R.string.automation_failed_schedule),
    )
    return remember(saved, started, deleted, problems) {
        { event ->
            when (event) {
                AutomationEvent.Saved -> saved
                AutomationEvent.RunStarted -> started
                AutomationEvent.Deleted -> deleted
                is AutomationEvent.Failed -> problems[event.problem]
            }
        }
    }
}

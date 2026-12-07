package jp.miyavi.android.sumahoclaw.feature.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.graphics.Color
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
    ProvideScreenHaze(hazeState) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                AppTitleBar(
                    hazeState = hazeState,
                    title = {
                        Column {
                            Text(stringResource(R.string.automations_title), style = MaterialTheme.typography.titleMedium)
                            Text(agentName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        FloatingIconButton(hazeState, painterResource(R.drawable.ic_huge_chevron_left), stringResource(R.string.back_cd), onBack,
                            modifier = Modifier.padding(start = Spacing.s))
                    },
                    // 並び替えは右上（サピエンスのタスクの並び替えと同じアイコンとメニュー。マスター指定 2026-12-08）
                    actions = { AutomationSortMenu(hazeState, state.sort, sortActions) },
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
                        custom = state.sort.order == AutomationOrder.CUSTOM,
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
private fun AutomationSortMenu(hazeState: HazeState, sort: AutomationSort, actions: AutomationSortActions) {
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
                        onClick = { actions.setOrder(order) },
                    )
                }
        }
    }
}

/**
 * 一覧。カテゴリが有効・無効なら見出しの下に分ける。カスタムの並びでは、右の持ち手を長押しして上下に動かすと並べ替わり、
 * 離したときに覚える（見出しをまたいでは動かさない。設定のエージェントの並べ替えと同じ作り）。
 */
@Composable
private fun AutomationList(
    state: AutomationListUi,
    padding: PaddingValues,
    onOpen: (Automation) -> Unit,
    onToggle: (Automation, Boolean) -> Unit,
    custom: Boolean,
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
                            .padding(start = Spacing.l, end = Spacing.l, top = Spacing.l, bottom = Spacing.xs)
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
                    dragging = dragging,
                    dragHandle = if (!custom) null else Modifier.pointerInput(job.id, sectionIndex) {
                        detectDragGesturesAfterLongPress(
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

/** 一覧の 1 行。名前・スケジュール・次回と前回、右に有効・無効のスイッチ。押すと詳細。 */
@Composable
private fun AutomationRow(
    job: Automation,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    dragging: Boolean = false,
    /** カスタムの並びのときだけ、右に持ち手を出す（長押しして動かす）。 */
    dragHandle: Modifier? = null,
) {
    val openLabel = stringResource(R.string.automation_open_cd, job.name)
    ListItem(
        modifier = modifier.clickable(onClickLabel = openLabel, onClick = onOpen),
        colors = ListItemDefaults.colors(containerColor = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
        headlineContent = { Text(job.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(scheduleText(job.schedule), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                RunLine(job)
            }
        },
        trailingContent = {
            val toggleLabel = stringResource(R.string.automation_toggle_cd, job.name)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = job.enabled, onCheckedChange = jp.miyavi.android.sumahoclaw.core.designsystem.withToggleHaptics(onToggle), modifier = Modifier.semantics { contentDescription = toggleLabel })
                if (dragHandle != null) {
                    Box(Modifier.size(Dimens.minTouchTarget).then(dragHandle), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_huge_drag), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
    )
}

/** 「次回 11 時間後 · 前回 13 時間前 成功」。失敗は error の色、実行中はそれだけを出す。 */
@Composable
internal fun RunLine(job: Automation) {
    val colors = MaterialTheme.colorScheme
    val parts = buildList {
        if (job.runningAtMs != null) add(stringResource(R.string.automation_running) to colors.primary)
        if (job.enabled) job.nextRunAtMs?.let { add(stringResource(R.string.automation_next_run, relativeTime(it)) to colors.onSurfaceVariant) }
        job.lastRunAtMs?.let { last ->
            val status = job.lastRunStatus?.let { statusLabel(it) }.orEmpty()
            val color = if (job.lastRunStatus == CronRunStatus.ERROR) colors.error else colors.onSurfaceVariant
            add("${stringResource(R.string.automation_last_run, relativeTime(last))} $status".trim() to color)
        }
    }
    if (parts.isEmpty()) return
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            parts.forEachIndexed { index, (text, color) ->
                if (index > 0) append(" · ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = color))
                append(text)
                pop()
            }
        },
        style = MaterialTheme.typography.labelMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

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

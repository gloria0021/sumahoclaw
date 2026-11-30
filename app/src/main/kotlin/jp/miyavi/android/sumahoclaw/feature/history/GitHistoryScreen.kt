package jp.miyavi.android.sumahoclaw.feature.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.GitCommitDetail
import jp.miyavi.android.sumahoclaw.core.data.GitRef
import jp.miyavi.android.sumahoclaw.core.data.GitRefKind
import jp.miyavi.android.sumahoclaw.core.data.GitResult
import jp.miyavi.android.sumahoclaw.core.data.GraphEdge
import jp.miyavi.android.sumahoclaw.core.data.GraphRow
import jp.miyavi.android.sumahoclaw.core.designsystem.AppBottomSheet
import jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.codeTextStyle
import jp.miyavi.android.sumahoclaw.core.designsystem.sheetFieldColor
import jp.miyavi.android.sumahoclaw.feature.chat.DiffCounts
import jp.miyavi.android.sumahoclaw.feature.chat.DiffFileRow

/** 画面の外への操作。 */
data class GitHistoryActions(
    val onBack: () -> Unit,
    val retry: () -> Unit,
    val loadMore: () -> Unit,
    val loadDetail: suspend (hash: String) -> GitResult<GitCommitDetail>,
)

/** ViewModel をつなぐ部分。 */
@Composable
fun GitHistoryScreen(viewModel: GitHistoryViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onBack) {
        GitHistoryActions(onBack = onBack, retry = viewModel::reload, loadMore = viewModel::loadMore, loadDetail = viewModel::detail)
    }
    GitHistoryContent(state, actions)
}

/**
 * Git の履歴（会話のメニューの「履歴」）。左にグラフ、右に ブランチ・タグのチップ／件名／作者・日時・短いハッシュ。
 * 行を押すと、そのコミットの中身（メッセージとファイルごとの差分）を共通のボトムシートで見る。
 * グラフの色は本流（HEAD の一番目の親をたどる列）だけ primary、ほかは onSurfaceVariant（意味のない色分けはしない。AGENTS.md 2.2）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GitHistoryContent(state: GitHistoryUiState, actions: GitHistoryActions) {
    val hazeState = rememberHazeState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    var openedHash by rememberSaveable { mutableStateOf<String?>(null) }
    // 末尾の近くまで来たら続きを読む
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            last >= info.totalItemsCount - LOAD_MORE_AHEAD
        }
    }
    LaunchedEffect(nearEnd, state.hasMore, state.rows.size) {
        if (nearEnd && state.hasMore) actions.loadMore()
    }
    ProvideScreenHaze(hazeState) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                AppTitleBar(
                    hazeState = hazeState,
                    title = { Text(stringResource(R.string.git_history_title), style = MaterialTheme.typography.titleMedium, maxLines = 2) },
                    navigationIcon = {
                        IconButton(onClick = actions.onBack) {
                            Icon(painterResource(R.drawable.ic_huge_arrow_left), contentDescription = stringResource(R.string.back_cd))
                        }
                    },
                    actions = {
                        IconButton(onClick = actions.retry, enabled = !state.loading) {
                            Icon(painterResource(R.drawable.ic_huge_refresh), contentDescription = stringResource(R.string.git_history_reload_cd))
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { padding ->
            when {
                state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
                state.problem != null -> ProblemNotice(state.problem, actions.retry, Modifier.fillMaxSize().padding(padding))
                else -> LazyColumn(
                    Modifier.fillMaxSize().hazeSource(hazeState),
                    state = listState,
                    contentPadding = padding,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    items(state.rows, key = { it.commit.hash }) { row ->
                        CommitRow(row, state.lanes) { openedHash = row.commit.hash }
                    }
                    if (state.loadingMore || state.moreFailed) {
                        item(key = FOOTER_KEY) {
                            Box(Modifier.fillMaxWidth().padding(Spacing.l), contentAlignment = Alignment.Center) {
                                if (state.moreFailed) {
                                    TextButton(onClick = actions.loadMore) { Text(stringResource(R.string.git_history_more_failed)) }
                                } else {
                                    LinearProgressIndicator(Modifier.widthIn(max = Dimens.maxReadingWidth).fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
            state.rows.firstOrNull { it.commit.hash == openedHash }?.let { row ->
                CommitSheet(row, hazeState, actions.loadDetail) { openedHash = null }
            }
        }
    }
}

@Composable
private fun ProblemNotice(problem: HistoryProblem, onRetry: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(Spacing.l), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(
                when (problem) {
                    HistoryProblem.NOT_GIT -> R.string.git_history_not_git
                    HistoryProblem.EMPTY -> R.string.git_history_empty
                    HistoryProblem.NO_FOLDER -> R.string.git_history_no_folder
                    HistoryProblem.UNAVAILABLE -> R.string.git_history_unavailable
                    HistoryProblem.FAILED -> R.string.git_history_failed
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (problem == HistoryProblem.FAILED) TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

/** 1 つのコミットの行。グラフは行の高さいっぱいに描き、上下の行と線をつなげる。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommitRow(row: HistoryRow, lanes: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.git_history_open_cd)
    Row(
        Modifier
            .widthIn(max = Dimens.maxReadingWidth)
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(end = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        CommitGraph(row.graph, colors.primary, colors.onSurfaceVariant, colors.surface, Modifier.fillMaxHeight().width(Spacing.s + Dimens.gitGraphLane * lanes))
        Column(Modifier.weight(1f).padding(vertical = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (row.commit.refs.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    row.commit.refs.forEach { RefChip(it) }
                }
            }
            Text(row.commit.subject, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(row.commit.author, row.date, row.commit.shortHash).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** ブランチ・タグのチップ（件数バッジ・チップの色。AGENTS.md 2.2）。いまのブランチは HEAD の印を添える。 */
@Composable
private fun RefChip(ref: GitRef) {
    val text = when (ref.kind) {
        GitRefKind.CURRENT -> stringResource(R.string.git_ref_current, ref.name)
        GitRefKind.TAG -> stringResource(R.string.git_ref_tag, ref.name)
        else -> ref.name
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shape = CircleShape) {
        Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = Spacing.s))
    }
}

/** グラフの 1 行。上半分は上の行から点まで、下半分は点から下の行まで。点は行の高さの真ん中。 */
@Composable
private fun CommitGraph(graph: GraphRow, main: Color, side: Color, background: Color, modifier: Modifier) {
    Box(modifier.drawBehind { drawGraph(graph, main, side, background) })
}

private fun DrawScope.drawGraph(graph: GraphRow, main: Color, side: Color, background: Color) {
    val lane = Dimens.gitGraphLane.toPx()
    val start = Spacing.s.toPx()
    val stroke = Dimens.gitGraphStroke.toPx()
    val radius = Dimens.gitGraphNode.toPx()
    val mid = size.height / 2
    fun x(column: Int) = start + lane * (column + 0.5f)
    fun edge(e: GraphEdge, y0: Float, y1: Float) {
        val color = if (e.main) main else side
        if (e.from == e.to) {
            drawLine(color, Offset(x(e.from), y0), Offset(x(e.to), y1), stroke)
        } else {
            val bend = (y0 + y1) / 2
            val path = Path().apply {
                moveTo(x(e.from), y0)
                cubicTo(x(e.from), bend, x(e.to), bend, x(e.to), y1)
            }
            drawPath(path, color, style = Stroke(stroke))
        }
    }
    graph.top.forEach { edge(it, 0f, mid) }
    graph.bottom.forEach { edge(it, mid, size.height) }
    val center = Offset(x(graph.column), mid)
    val color = if (graph.main) main else side
    if (graph.merge) {
        // マージは中を抜いた輪
        drawCircle(background, radius, center)
        drawCircle(color, radius, center, style = Stroke(stroke))
    } else {
        drawCircle(color, radius, center)
    }
}

/** 1 つのコミットの中身。上に件名と作者・日時・ハッシュ、明るい面の中にメッセージの本文とファイルごとの差分。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommitSheet(row: HistoryRow, hazeState: HazeState, load: suspend (String) -> GitResult<GitCommitDetail>, onDismiss: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val detail by produceState<GitResult<GitCommitDetail>?>(null, row.commit.hash, retry) {
        value = null
        value = load(row.commit.hash)
    }
    val colors = MaterialTheme.colorScheme
    AppBottomSheet(onDismissRequest = onDismiss, hazeState = hazeState, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val loaded = (detail as? GitResult.Ok)?.value
        Column(Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(row.commit.subject, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOf(row.commit.author, row.date).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (loaded != null) DiffCounts(loaded.additions, loaded.deletions, MaterialTheme.typography.labelLarge)
            }
            Text(row.commit.hash, style = codeTextStyle(), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Surface(
            color = sheetFieldColor(),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.l, vertical = Spacing.s),
        ) {
            when (val current = detail) {
                null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(Spacing.l))
                is GitResult.Ok -> LazyColumn(Modifier.heightIn(max = Dimens.folderBrowserMaxHeight * 2).padding(vertical = Spacing.xs)) {
                    val body = current.value.message.substringAfter('\n', "").trim()
                    if (body.isNotEmpty()) {
                        item(key = BODY_KEY) {
                            Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s))
                        }
                    }
                    if (current.value.files.isEmpty()) {
                        item(key = EMPTY_KEY) {
                            Text(
                                stringResource(R.string.git_commit_no_changes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(Spacing.l),
                            )
                        }
                    }
                    items(current.value.files, key = { "file:" + it.path }) { DiffFileRow(it) }
                    if (current.value.truncated) {
                        item(key = TRUNCATED_KEY) {
                            Text(
                                stringResource(R.string.git_commit_truncated),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
                            )
                        }
                    }
                }
                else -> Column(Modifier.padding(Spacing.l)) {
                    Text(
                        stringResource(if (current == GitResult.Empty) R.string.git_commit_missing else R.string.git_commit_failed),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (current != GitResult.Empty) TextButton(onClick = { retry++ }) { Text(stringResource(R.string.action_retry)) }
                }
            }
        }
    }
}

/** 末尾から何行手前で続きを読み始めるか。 */
private const val LOAD_MORE_AHEAD = 20
private const val FOOTER_KEY = "footer"
private const val BODY_KEY = "body"
private const val EMPTY_KEY = "empty"
private const val TRUNCATED_KEY = "truncated"

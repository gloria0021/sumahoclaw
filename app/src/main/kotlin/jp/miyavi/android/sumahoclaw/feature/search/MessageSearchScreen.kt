package jp.miyavi.android.sumahoclaw.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.SearchHit
import jp.miyavi.android.sumahoclaw.core.data.SessionSummary
import jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.FIELD_OPACITY
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPill
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.feature.chat.AgentAvatar
import jp.miyavi.android.sumahoclaw.feature.chat.message.searchHighlightRanges

class MessageSearchActions(
    val onBack: () -> Unit,
    val onQuery: (String) -> Unit,
    val onSubmit: () -> Unit,
    /** エージェントの絞り込みのチップを押した。 */
    val onAgent: (String) -> Unit,
    val onRetry: () -> Unit,
    /** 結果を押した（その会話を開いて、そのメッセージへ送る）。 */
    val onOpen: (SearchHit, SessionSummary?) -> Unit,
)

@Composable
fun MessageSearchScreen(
    viewModel: MessageSearchViewModel,
    timeLabel: (Long) -> String,
    onBack: () -> Unit,
    onOpen: (SearchHit, String, SessionSummary?) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onBack, onOpen) {
        MessageSearchActions(
            onBack = onBack,
            onQuery = viewModel::setQuery,
            onSubmit = viewModel::submit,
            onAgent = viewModel::toggleAgent,
            onRetry = viewModel::retry,
            onOpen = { hit, session -> onOpen(hit, viewModel.state.value.query.trim(), session) },
        )
    }
    MessageSearchContent(state, timeLabel, actions)
}

/**
 * 会話の検索（専用の画面。マスター指定 2026-12-02: サイドパネルの中では見づらい）。
 * 結果は会話ごとにまとめ、見出しに「どの会話か」（エージェントの顔・会話の名前・作業フォルダ・件数）、
 * その下に当たったメッセージを「誰が・いつ」と一致の前後の抜粋（一致に色）で並べる。カードにせず素のリスト。
 * 検索欄は画面下部に浮くガラスのピル（AGENTS.md 2.7）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MessageSearchContent(state: MessageSearchUiState, timeLabel: (Long) -> String, actions: MessageSearchActions) {
    val hazeState = rememberHazeState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val keyboard = LocalSoftwareKeyboardController.current
    ProvideScreenHaze(hazeState) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                AppTitleBar(
                    hazeState = hazeState,
                    title = { Text(stringResource(R.string.search_title), style = MaterialTheme.typography.titleMedium, maxLines = 2) },
                    navigationIcon = {
                        IconButton(onClick = actions.onBack) {
                            Icon(painterResource(R.drawable.ic_huge_arrow_left), contentDescription = stringResource(R.string.back_cd))
                        }
                    },
                    actions = {},
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                Box(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).imePadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    SearchField(
                        state = state,
                        actions = actions,
                        hazeState = hazeState,
                        onSubmit = { keyboard?.hide(); actions.onSubmit() },
                        modifier = Modifier.widthIn(max = Dimens.composerMaxWidth).padding(horizontal = Spacing.l, vertical = Spacing.s),
                    )
                }
            },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().hazeSource(hazeState),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.l),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // エージェントの絞り込み（既定は全員。押すとそのエージェントだけ、もう一度押すと全員に戻る）
                if (state.agents.size > 1) {
                    item(key = "agents") { AgentFilter(state, actions.onAgent) }
                }
                when {
                    state.query.isBlank() -> item(key = "prompt") { Notice(stringResource(R.string.search_prompt)) }
                    state.failed -> item(key = "failed") {
                        Column(Modifier.readingWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.chat_search_failed), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = actions.onRetry) { Text(stringResource(R.string.action_retry)) }
                        }
                    }
                    state.searching && state.groups.isEmpty() -> item(key = "searching") {
                        Box(Modifier.readingWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                    state.searched && state.groups.isEmpty() -> item(key = "none") { Notice(stringResource(R.string.chat_search_none)) }
                    else -> {
                        if (state.groups.isNotEmpty()) item(key = "summary") {
                            Text(
                                stringResource(
                                    if (state.truncated) R.string.search_summary_more else R.string.search_summary,
                                    state.hitCount, state.groups.size,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.readingWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
                            )
                        }
                        state.groups.forEach { group ->
                            item(key = "session:${group.sessionKey}", contentType = "session") {
                                SessionHeader(group, onClick = { actions.onOpen(group.hits.first(), group.session) })
                            }
                            items(group.hits, key = { "hit:${it.sessionKey}:${it.messageId}" }, contentType = { "hit" }) { hit ->
                                HitRow(hit, group, state.query, timeLabel, onClick = { actions.onOpen(hit, group.session) })
                            }
                        }
                        if (state.indexing) item(key = "indexing") { Notice(stringResource(R.string.search_indexing)) }
                    }
                }
            }
        }
    }
}

/**
 * エージェントの絞り込みの列（M3 の FilterChip。顔と名前）。横にスクロール。選んだエージェントだけ選択の色。
 */
@Composable
private fun AgentFilter(state: MessageSearchUiState, onAgent: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.readingWidth(),
        contentPadding = PaddingValues(horizontal = Spacing.l, vertical = Spacing.s),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        items(state.agents, key = { it.id }) { agent ->
            val selected = state.agentId == agent.id
            androidx.compose.material3.FilterChip(
                selected = selected,
                onClick = { onAgent(agent.id) },
                label = { Text(agent.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { AgentAvatar(agent, size = Dimens.smallIcon) },
            )
        }
    }
}

/** 本文の幅（大画面では 720dp まで、中央に寄せる。AGENTS.md 2.4）。 */
private fun Modifier.readingWidth(): Modifier = widthIn(max = Dimens.maxReadingWidth).fillMaxWidth()

@Composable
private fun Notice(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.readingWidth().padding(horizontal = Spacing.xl, vertical = Spacing.xl),
    )
}

/** 会話の見出し: エージェントの顔・会話の名前（2 行まで）・作業フォルダと件数。押すといちばん新しい一致へ。 */
@Composable
private fun SessionHeader(group: SessionHits, onClick: () -> Unit) {
    val session = group.session
    val title = session?.title ?: stringResource(R.string.session_untitled)
    val folder = session?.cwd?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    val meta = listOfNotNull(
        group.agent?.name,
        folder,
        stringResource(R.string.search_session_hits, group.hits.size),
    ).joinToString(" · ")
    Row(
        Modifier
            .readingWidth()
            .padding(top = Spacing.l)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        AgentAvatar(group.agent, size = Dimens.avatar)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 当たったメッセージ: 誰が・いつ（labelMedium）と、一致の前後の抜粋（3 行まで、一致に色）。見出しの顔の幅だけ字下げする。 */
@Composable
private fun HitRow(hit: SearchHit, group: SessionHits, query: String, timeLabel: (Long) -> String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val highlight = remember(colors) { SpanStyle(background = colors.tertiaryContainer, color = colors.onTertiaryContainer) }
    val snippet = remember(hit.snippet, query, highlight) {
        val text = hit.snippet.replace(Regex("\\s+"), " ").trim()
        AnnotatedString.Builder(text).apply {
            searchHighlightRanges(text, query).forEach { addStyle(highlight, it.first, it.last + 1) }
        }.toAnnotatedString()
    }
    val speaker = if (hit.fromUser) stringResource(R.string.search_speaker_you) else group.agent?.name ?: stringResource(R.string.search_speaker_agent)
    val time = hit.timestamp?.let(timeLabel)
    Column(
        Modifier
            .readingWidth()
            .heightIn(min = Dimens.minTouchTarget)
            .clickable(onClick = onClick)
            .padding(start = Spacing.l + Dimens.avatar + Spacing.m, end = Spacing.l, top = Spacing.s, bottom = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(
            listOfNotNull(speaker, time).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = if (hit.fromUser) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** 画面下部に浮く検索欄（ガラスのピル。入力欄と同じ不透明度）。探しているあいだは右端に読み込み表示、入力があれば消すボタン。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchField(
    state: MessageSearchUiState,
    actions: MessageSearchActions,
    hazeState: dev.chrisbanes.haze.HazeState,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (state.query.isEmpty()) focus.requestFocus() }
    val colors = MaterialTheme.colorScheme
    GlassPill(hazeState = hazeState, modifier = modifier.fillMaxWidth(), fixedOpacity = FIELD_OPACITY) {
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTouchTarget), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_huge_search),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = Spacing.m).size(Dimens.smallIcon),
            )
            BasicTextField(
                value = state.query,
                onValueChange = actions.onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.s).focusRequester(focus),
                decorationBox = { field ->
                    Box {
                        if (state.query.isEmpty()) {
                            Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                        }
                        field()
                    }
                },
            )
            if (state.searching) LoadingIndicator(Modifier.padding(horizontal = Spacing.xs).size(Spacing.xl))
            if (state.query.isNotEmpty()) {
                IconButton(onClick = { actions.onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_huge_close), contentDescription = stringResource(R.string.search_clear_cd))
                }
            }
        }
    }
}

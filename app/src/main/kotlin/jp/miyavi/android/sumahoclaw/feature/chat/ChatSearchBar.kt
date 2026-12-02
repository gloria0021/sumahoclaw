package jp.miyavi.android.sumahoclaw.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import dev.chrisbanes.haze.HazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.designsystem.FIELD_OPACITY
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPill
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing

/** セッション内の検索の操作。 */
class ChatSearchActions(
    val onQuery: (String) -> Unit,
    val onSubmit: () -> Unit,
    /** 前後の一致へ（true なら古い方）。 */
    val onStep: (older: Boolean) -> Unit,
    val onClose: () -> Unit,
)

/**
 * セッション内の検索中に、入力欄のピルの代わりに出す検索欄（AGENTS.md 2.7: 検索中はピルが検索欄と前後の送りに形を変える）。
 * 件数・前後の送り・閉じる。会話は下が最新なので、上の矢印で古い一致、下の矢印で新しい一致へ。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ChatSearchBar(hazeState: HazeState, search: MessageSearchState, actions: ChatSearchActions, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val colors = MaterialTheme.colorScheme
    val count = search.hits.size
    GlassPill(hazeState = hazeState, modifier = modifier.fillMaxWidth(), fixedOpacity = FIELD_OPACITY) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = search.query,
                onValueChange = actions.onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { actions.onSubmit() }),
                modifier = Modifier.weight(1f).padding(start = Spacing.m).focusRequester(focus),
                decorationBox = { field ->
                    Box {
                        if (search.query.isEmpty()) {
                            Text(stringResource(R.string.chat_search_hint), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                        }
                        field()
                    }
                },
            )
            // 探している・当たったメッセージを読み込んでいるあいだは件数の場所で読み込み表示
            when {
                search.searching || search.revealing -> LoadingIndicator(Modifier.padding(horizontal = Spacing.xs).size(Spacing.xl))
                search.query.isNotBlank() -> Text(
                    when {
                        search.failed -> stringResource(R.string.chat_search_failed)
                        count == 0 -> stringResource(R.string.chat_search_none)
                        else -> stringResource(
                            if (search.truncated) R.string.chat_search_count_more else R.string.files_search_count,
                            search.current + 1, count,
                        )
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (search.failed) colors.error else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Spacing.s),
                )
            }
            IconButton(onClick = { actions.onStep(true) }, enabled = count > 0) {
                Icon(painterResource(R.drawable.ic_huge_arrow_up), stringResource(R.string.chat_search_older_cd))
            }
            IconButton(onClick = { actions.onStep(false) }, enabled = count > 0) {
                Icon(painterResource(R.drawable.ic_huge_arrow_down), stringResource(R.string.chat_search_newer_cd))
            }
            IconButton(onClick = actions.onClose) {
                Icon(painterResource(R.drawable.ic_huge_close), stringResource(R.string.files_search_close_cd))
            }
        }
    }
}

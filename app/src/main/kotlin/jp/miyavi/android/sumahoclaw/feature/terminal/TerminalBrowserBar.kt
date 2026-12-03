package jp.miyavi.android.sumahoclaw.feature.terminal

import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.termux.view.TerminalView
import dev.chrisbanes.haze.HazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPanel
import jp.miyavi.android.sumahoclaw.core.designsystem.NOTICE_OPACITY
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.codeTextStyle

/**
 * ブラウザの帯（spec 010、contracts/terminal-browser-ui.md）。本文の上に浮くガラスの面で、自分で閉じるか、
 * コマンドが終わるまで残る。状態とコールバックだけを受ける。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TerminalBrowserBar(
    hazeState: HazeState,
    request: BrowserRequest,
    onOpen: (String) -> Unit,
    onCopyCode: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var codeCopied by remember(request.code) { mutableStateOf(false) }
    var urlCopied by remember(request.url) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    GlassPanel(
        hazeState = hazeState,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        fixedOpacity = NOTICE_OPACITY,
    ) {
        Column(
            Modifier.padding(start = Spacing.l, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val title = if (request.code != null) R.string.terminal_browser_code_title else R.string.terminal_browser_open_title
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_huge_close), stringResource(R.string.terminal_browser_close_cd))
                }
            }
            Column(Modifier.padding(end = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                request.code?.let { code ->
                    val size = MaterialTheme.typography.titleMedium
                    Text(code, style = codeTextStyle().copy(fontSize = size.fontSize, lineHeight = size.lineHeight))
                }
                request.url?.let { url ->
                    Text(url, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (request.openFailed) {
                    Text(stringResource(R.string.terminal_browser_open_failed), style = MaterialTheme.typography.bodyMedium, color = colors.error)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                val url = request.url
                if (url != null && !request.openFailed) {
                    TextButton(onClick = { onOpen(url) }) { Text(stringResource(R.string.terminal_browser_open)) }
                }
                request.code?.let { code ->
                    TextButton(onClick = { onCopyCode(code); codeCopied = true }) {
                        Text(stringResource(if (codeCopied) R.string.terminal_browser_copied else R.string.terminal_browser_copy_code))
                    }
                }
                if (url != null) {
                    TextButton(onClick = { onCopyUrl(url); urlCopied = true }) {
                        Text(stringResource(if (urlCopied) R.string.terminal_browser_copied else R.string.terminal_browser_copy_url))
                    }
                }
            }
        }
    }
}

/**
 * 押した位置の URL（spec 010 FR-001・002、research R3）。押した行を、前後の折り返し（最大 [MAX_WRAPPED_ROWS] 行）と
 * つないだ 1 本の行にして [terminalUrlAt] で探す。押した所が空白・文字の無い所なら null。
 */
internal fun terminalUrlAtTap(view: TerminalView, event: MotionEvent, links: List<TerminalLink>): String? {
    val emulator = view.mEmulator ?: return null
    val screen = emulator.screen
    val columns = emulator.mColumns
    val (column, row) = view.getColumnAndRow(event, false).let { it[0] to it[1] }
    if (column !in 0 until columns || row !in -screen.activeTranscriptRows until emulator.mRows) return null
    if (screen.getSelectedText(column, row, column, row).isNullOrBlank()) return null
    var first = row
    while (row - first < MAX_WRAPPED_ROWS && first - 1 >= -screen.activeTranscriptRows && screen.getLineWrap(first - 1)) first--
    var last = row
    while (last - row < MAX_WRAPPED_ROWS && last + 1 < emulator.mRows && screen.getLineWrap(last)) last++
    val text = screen.getSelectedText(0, first, columns - 1, last, true, false) ?: return null
    // 押した文字までを同じ読み方で取り、その長さで位置を決める（全角・行末の空白の扱いをそろえる）
    val prefix = screen.getSelectedText(0, first, column, row, true, false) ?: return null
    if (prefix.isEmpty() || !text.startsWith(prefix)) return null
    return terminalUrlAt(text, prefix.length - 1, links)
}

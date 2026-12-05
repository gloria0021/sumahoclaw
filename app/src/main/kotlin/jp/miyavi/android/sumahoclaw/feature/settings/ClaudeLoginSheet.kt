package jp.miyavi.android.sumahoclaw.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.chrisbanes.haze.HazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.AgentsState
import jp.miyavi.android.sumahoclaw.core.data.ClaudeLoginFailure
import jp.miyavi.android.sumahoclaw.core.data.ClaudeLoginSession
import jp.miyavi.android.sumahoclaw.core.data.ClaudeLoginState
import jp.miyavi.android.sumahoclaw.core.data.TerminalRepository
import jp.miyavi.android.sumahoclaw.core.designsystem.AppBottomSheet
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.sheetFieldColor
import jp.miyavi.android.sumahoclaw.feature.terminal.copySensitive
import jp.miyavi.android.sumahoclaw.feature.terminal.openInBrowser
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 設定 →「プロバイダ」→「Claude にログイン」。設定の画面を離れると PTY を閉じる（ViewModel は画面ごと）。 */
class ClaudeLoginViewModel(terminals: TerminalRepository, agents: StateFlow<AgentsState>) : ViewModel() {
    private val session = ClaudeLoginSession(terminals, viewModelScope, agentId = { loginAgentId(agents) })
    val state: StateFlow<ClaudeLoginState> = session.state
    fun start() = session.start()
    fun submit(code: String): Boolean = session.submit(code)
    fun cancel() = session.cancel()
}

/** PTY を開くエージェント: Gateway の既定のエージェント、無ければ一覧の先頭。一覧を読み込み中なら少し待つ。 */
internal suspend fun loginAgentId(agents: StateFlow<AgentsState>): String? {
    val state = withTimeoutOrNull(AGENTS_WAIT_MS) { agents.first { !it.loading } } ?: agents.value
    return state.defaultId?.takeIf { id -> state.agents.any { it.id == id } } ?: state.agents.firstOrNull()?.id ?: state.defaultId
}

private const val AGENTS_WAIT_MS = 5_000L

/**
 * Claude にログインするシート。ログインのページ（コードを出す URL）を開き、出たコードを貼って「認証」。
 * コードは画面の状態にだけ持ち、保存しない（`rememberSaveable` にしない）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ClaudeLoginSheet(
    hazeState: HazeState,
    state: ClaudeLoginState,
    onSubmit: (String) -> Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var urlCopied by remember { mutableStateOf(false) }
    var openFailed by remember { mutableStateOf(false) }
    // コードを待っていないあいだは、入力欄を空にする（送ったコードを残さない）
    LaunchedEffect(state is ClaudeLoginState.Ready) {
        if (state !is ClaudeLoginState.Ready) {
            code = ""
            invalid = false
        }
    }
    val submit = {
        if (state is ClaudeLoginState.Ready && code.isNotBlank()) {
            if (onSubmit(code)) code = "" else invalid = true
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        hazeState = hazeState,
        // コードを打つシートは、途中で引き下ろして閉じないように開き切る
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.weight(1f, fill = false).imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.claude_login_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val finished = state is ClaudeLoginState.Succeeded || state is ClaudeLoginState.Failed
                TextButton(onClick = onDismiss) { Text(stringResource(if (finished) R.string.action_close else R.string.claude_login_cancel)) }
            }
            Text(
                statusText(state),
                style = MaterialTheme.typography.bodyLarge,
                color = if (state is ClaudeLoginState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(start = Spacing.xl, end = Spacing.l, top = Spacing.s, bottom = Spacing.s)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            when (state) {
                ClaudeLoginState.Idle, ClaudeLoginState.Starting, is ClaudeLoginState.Verifying -> Field {
                    Box(Modifier.fillMaxWidth().padding(Spacing.l), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
                is ClaudeLoginState.Ready -> {
                    FieldLabel(R.string.claude_login_url_label)
                    Field {
                        Column(Modifier.padding(start = Spacing.m, end = Spacing.xs, top = Spacing.s, bottom = Spacing.xs)) {
                            Text(
                                state.url,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = Spacing.s),
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                TextButton(onClick = { openFailed = !openInBrowser(context, state.url) }) {
                                    Text(stringResource(R.string.claude_login_open_page))
                                }
                                val urlLabel = stringResource(R.string.claude_login_url_label)
                                TextButton(onClick = {
                                    copySensitive(context, urlLabel, state.url)
                                    urlCopied = true
                                }) {
                                    Text(stringResource(if (urlCopied) R.string.terminal_browser_copied else R.string.terminal_browser_copy_url))
                                }
                            }
                            if (openFailed) {
                                Text(
                                    stringResource(R.string.terminal_browser_open_failed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(end = Spacing.s, bottom = Spacing.s),
                                )
                            }
                        }
                    }
                    FieldLabel(R.string.claude_login_code_label)
                    CodeField(
                        value = code,
                        invalid = invalid,
                        onValueChange = { code = it; invalid = false },
                        onDone = submit,
                    )
                    Button(
                        onClick = submit,
                        enabled = code.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m),
                    ) { Text(stringResource(R.string.claude_login_submit)) }
                }
                ClaudeLoginState.Succeeded -> Unit
                is ClaudeLoginState.Failed -> if (state.reason.retryable()) {
                    FilledTonalButton(
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
                    ) { Text(stringResource(R.string.claude_login_retry)) }
                }
            }
            Spacer(Modifier.size(Spacing.l))
        }
    }
}

/** 認証コードの入力欄。伏せ字にし、自動入力・予測変換をしない。右に貼り付け。 */
@Composable
private fun CodeField(value: String, invalid: Boolean, onValueChange: (String) -> Unit, onDone: () -> Unit) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) ({ Text(stringResource(R.string.claude_login_code_invalid)) }) else null,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            IconButton(onClick = {
                scope.launch {
                    val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (!text.isNullOrBlank()) onValueChange(text.trim())
                }
            }) {
                Icon(painterResource(R.drawable.ic_huge_paste), contentDescription = stringResource(R.string.claude_login_paste_cd))
            }
        },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
    )
}

@Composable
private fun statusText(state: ClaudeLoginState): String = when (state) {
    ClaudeLoginState.Idle, ClaudeLoginState.Starting -> stringResource(R.string.claude_login_starting)
    is ClaudeLoginState.Ready -> stringResource(R.string.claude_login_ready, remaining(state.expiresAtMs))
    is ClaudeLoginState.Verifying -> stringResource(R.string.claude_login_verifying)
    ClaudeLoginState.Succeeded -> stringResource(R.string.claude_login_succeeded)
    is ClaudeLoginState.Failed -> stringResource(
        when (state.reason) {
            ClaudeLoginFailure.NOT_CONNECTED -> R.string.claude_login_failed_offline
            ClaudeLoginFailure.NO_PERMISSION -> R.string.claude_login_failed_permission
            ClaudeLoginFailure.TERMINAL_DISABLED -> R.string.claude_login_failed_terminal
            ClaudeLoginFailure.NO_CLAUDE -> R.string.claude_login_failed_no_claude
            ClaudeLoginFailure.UNREADABLE -> R.string.claude_login_failed_unreadable
            ClaudeLoginFailure.REJECTED -> R.string.claude_login_failed_rejected
            ClaudeLoginFailure.EXPIRED -> R.string.claude_login_failed_expired
            ClaudeLoginFailure.DISCONNECTED -> R.string.claude_login_failed_disconnected
            ClaudeLoginFailure.FAILED -> R.string.claude_login_failed
        },
    )
}

/** 残り時間（m:ss）。1 秒ごとに書き換える。 */
@Composable
private fun remaining(expiresAtMs: Long): String {
    val seconds by produceState(secondsLeft(expiresAtMs), expiresAtMs) {
        while (true) {
            value = secondsLeft(expiresAtMs)
            if (value == 0L) break
            delay(1_000L - System.currentTimeMillis() % 1_000L)
        }
    }
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun secondsLeft(expiresAtMs: Long): Long = ((expiresAtMs - System.currentTimeMillis() + 999) / 1_000).coerceAtLeast(0)

/** やり直して意味のある失敗か（権限・設定・CLI が無いときは、やり直しても同じ）。 */
private fun ClaudeLoginFailure.retryable() = when (this) {
    ClaudeLoginFailure.NO_PERMISSION, ClaudeLoginFailure.TERMINAL_DISABLED, ClaudeLoginFailure.NO_CLAUDE -> false
    else -> true
}

@Composable
private fun FieldLabel(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = Spacing.xl, end = Spacing.l, top = Spacing.m, bottom = Spacing.s),
    )
}

/** シートの中の不透明な面（AGENTS.md 2.5）。 */
@Composable
private fun Field(content: @Composable () -> Unit) {
    Surface(
        color = sheetFieldColor(),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs),
    ) { content() }
}

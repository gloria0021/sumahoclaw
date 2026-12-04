package jp.miyavi.android.sumahoclaw.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 「Claude にログイン」の段階。 */
sealed interface ClaudeLoginState {
    /** 何もしていない（シートを閉じている）。 */
    data object Idle : ClaudeLoginState
    /** `claude auth login` を起動し、URL を待っている。 */
    data object Starting : ClaudeLoginState
    /** コードを待っている。[url] はコードを出す URL。 */
    data class Ready(val url: String, val expiresAtMs: Long) : ClaudeLoginState
    /** コードを送り、`claude` の結果を待っている。 */
    data class Verifying(val expiresAtMs: Long) : ClaudeLoginState
    data object Succeeded : ClaudeLoginState
    data class Failed(val reason: ClaudeLoginFailure) : ClaudeLoginState
}

enum class ClaudeLoginFailure {
    NOT_CONNECTED,
    /** `operator.admin` が無い。 */
    NO_PERMISSION,
    /** Gateway のターミナルが無効。 */
    TERMINAL_DISABLED,
    /** Gateway のマシンに `claude` が無い（終了コード 127・126）。 */
    NO_CLAUDE,
    /** コードを出す URL を読み取れなかった（`claude` の出力が変わった）。 */
    UNREADABLE,
    /** コードを送ったが、ログインできなかった。 */
    REJECTED,
    /** 10 分を過ぎた。 */
    EXPIRED,
    /** 途中で Gateway との接続が切れ、続きに戻れなかった。 */
    DISCONNECTED,
    FAILED,
}

/**
 * Gateway のマシンの Claude Code に、持ち主本人が自分のサブスクリプションで入り直す（設定 →「プロバイダ」）。
 *
 * Gateway のターミナル（`terminal.*`。`operator.admin`）で決まったコマンド `claude auth login` だけを動かし、
 * 出力からコードを出す URL を読み、画面で受け取ったコードをそのプロセスにキー入力として渡す。
 * トークンや `~/.claude` は読まない・保存しない・送らない（OpenClawTweak の `oct.claude.login` と同じ線引き）。
 * コードと URL はメモリにだけ置き、ログに書かない。時間切れ・取り消し・失敗・成功のどれでも PTY を閉じる。
 *
 * [scope] の中で 1 度に 1 つだけ動かす。メインスレッドから呼ぶ。
 */
class ClaudeLoginSession(
    private val terminals: TerminalRepository,
    private val scope: CoroutineScope,
    /** PTY を開くエージェント。エージェントが複数ある Gateway は指定の無い `terminal.open` を断る。`~/.claude` はマシンで 1 つなので、どのエージェントでもよい。 */
    private val agentId: suspend () -> String? = { null },
    private val now: () -> Long = System::currentTimeMillis,
    private val limitMs: Long = LIMIT_MS,
) {
    private val _state = MutableStateFlow<ClaudeLoginState>(ClaudeLoginState.Idle)
    val state: StateFlow<ClaudeLoginState> = _state.asStateFlow()

    private var job: Job? = null
    private var sessionId: String? = null
    /** コードを送ったあとの出力（成功の文言を探す）。それより前の出力は URL を読んだら捨てる。 */
    private val output = StringBuilder()

    /** 始める（動いていれば止めてからやり直す）。 */
    fun start() {
        job?.cancel()
        output.setLength(0)
        _state.value = ClaudeLoginState.Starting
        job = scope.launch { _state.value = run() }
    }

    /** コードを送る。形が違えば false（送らない）。 */
    fun submit(input: String): Boolean {
        val ready = _state.value as? ClaudeLoginState.Ready ?: return false
        val id = sessionId ?: return false
        val code = ClaudeLoginOutput.normalizeCode(input) ?: return false
        output.setLength(0)
        _state.value = ClaudeLoginState.Verifying(ready.expiresAtMs)
        scope.launch {
            val sent = runCatching { terminals.input(id, code + "\r") }.isSuccess
            if (!sent && _state.value is ClaudeLoginState.Verifying) finish(ClaudeLoginState.Failed(ClaudeLoginFailure.DISCONNECTED))
        }
        return true
    }

    /** やめる・シートを閉じる。PTY を閉じ、何もしていない状態に戻す。 */
    fun cancel() {
        job?.cancel()
        job = null
        output.setLength(0)
        _state.value = ClaudeLoginState.Idle
    }

    /** 動いているものを結果で終える（PTY は [run] の後始末で閉じる）。 */
    private fun finish(result: ClaudeLoginState) {
        _state.value = result
        job?.cancel()
    }

    private suspend fun run(): ClaudeLoginState {
        val info = try {
            terminals.openStandalone(agentId = agentId(), cols = TerminalRepository.MAX_DIMENSION, rows = ROWS)
        } catch (e: TerminalDeniedException) {
            return ClaudeLoginState.Failed(denial(e.reason))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return ClaudeLoginState.Failed(ClaudeLoginFailure.FAILED)
        }
        sessionId = info.sessionId
        val expiresAt = now() + limitMs
        return try {
            withTimeoutOrNull(limitMs) { follow(info.sessionId, expiresAt) } ?: ClaudeLoginState.Failed(ClaudeLoginFailure.EXPIRED)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            ClaudeLoginState.Failed(ClaudeLoginFailure.FAILED)
        } finally {
            // やり直しで次の PTY が始まっていることがあるので、自分のものだけを忘れる
            if (sessionId == info.sessionId) sessionId = null
            withContext(NonCancellable) { terminals.closeSession(info.sessionId) }
        }
    }

    /** 出力を読み、終わったら結果を返す。 */
    private suspend fun follow(id: String, expiresAt: Long): ClaudeLoginState = coroutineScope {
        val result = CompletableDeferred<ClaudeLoginState>()
        // 出力を受け始めてから送る（最初の出力を取りこぼさない）
        val events = launch(start = CoroutineStart.UNDISPATCHED) {
            terminals.events(id).collect { event ->
                when (event) {
                    is TerminalEvent.Data -> onOutput(event.data, expiresAt)?.let(result::complete)
                    is TerminalEvent.Exit -> when (event.reason) {
                        // 接続が切れた: つなぎ直してから続きを読む（下の connected で行う）
                        ExitReason.DISCONNECTED -> Unit
                        else -> result.complete(onExit(event.exitCode))
                    }
                }
            }
        }
        // Gateway の PTY は、切れてもしばらく残る（`gateway.terminal.detachedSessionTimeoutSeconds`）。つなぎ直したら戻る
        val reconnect = launch {
            terminals.connected().drop(1).collect { connected ->
                if (!connected) return@collect
                val buffer = runCatching { terminals.attachSession(id) }.getOrNull()
                if (buffer == null) {
                    result.complete(ClaudeLoginState.Failed(ClaudeLoginFailure.DISCONNECTED))
                } else if (_state.value is ClaudeLoginState.Starting) {
                    output.setLength(0)
                    onOutput(buffer, expiresAt)?.let(result::complete)
                }
            }
        }
        try {
            terminals.input(id, COMMAND)
            result.await()
        } finally {
            events.cancel()
            reconnect.cancel()
        }
    }

    /** 出力の 1 塊。終わりが決まれば結果。 */
    private fun onOutput(data: String, expiresAt: Long): ClaudeLoginState? {
        output.append(data)
        if (output.length > MAX_OUTPUT) output.delete(0, output.length - MAX_OUTPUT)
        if (_state.value != ClaudeLoginState.Starting) return null
        val clean = ClaudeLoginOutput.strip(output.toString())
        if (!ClaudeLoginOutput.waitingForCode(clean)) return null
        val url = ClaudeLoginOutput.loginUrl(clean) ?: return ClaudeLoginState.Failed(ClaudeLoginFailure.UNREADABLE)
        output.setLength(0)
        _state.value = ClaudeLoginState.Ready(url, expiresAt)
        return null
    }

    private fun onExit(exitCode: Long?): ClaudeLoginState = when {
        _state.value is ClaudeLoginState.Verifying ->
            if (ClaudeLoginOutput.succeeded(ClaudeLoginOutput.strip(output.toString()), exitCode)) ClaudeLoginState.Succeeded
            else ClaudeLoginState.Failed(ClaudeLoginFailure.REJECTED)
        exitCode == 127L || exitCode == 126L -> ClaudeLoginState.Failed(ClaudeLoginFailure.NO_CLAUDE)
        else -> ClaudeLoginState.Failed(ClaudeLoginFailure.FAILED)
    }

    private fun denial(reason: TerminalDenial) = when (reason) {
        TerminalDenial.NOT_CONNECTED -> ClaudeLoginFailure.NOT_CONNECTED
        TerminalDenial.NO_PERMISSION -> ClaudeLoginFailure.NO_PERMISSION
        TerminalDenial.DISABLED -> ClaudeLoginFailure.TERMINAL_DISABLED
        TerminalDenial.FAILED -> ClaudeLoginFailure.FAILED
    }

    companion object {
        /** 残り時間（メールのリンクや Google でのログインに時間がかかるため 10 分）。 */
        const val LIMIT_MS = 10 * 60 * 1000L
        private const val ROWS = 24
        private const val MAX_OUTPUT = 32 * 1024

        /**
         * 動かすコマンド（決まったものだけ。画面の文字をコマンドにしない）。
         * - `exec` でシェルと置き換え、`claude` の終了コードを `terminal.exit` で受け取る
         * - API キー・トークンの環境変数を外し、サブスクリプションのログインだけにする（OpenClawTweak と同じ一覧）
         * - `BROWSER=true` で、`claude` が Gateway のマシンのブラウザ（自動で戻る URL）を開かないようにする
         */
        val COMMAND: String = buildString {
            append("exec env")
            listOf(
                "ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_BASE_URL",
                "CLAUDE_CODE_OAUTH_TOKEN", "CLAUDE_CODE_OAUTH_TOKEN_FILE_DESCRIPTOR",
                "CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY",
            ).forEach { append(" -u ").append(it) }
            append(" BROWSER=true NO_COLOR=1 TERM=dumb claude auth login\r")
        }
    }
}

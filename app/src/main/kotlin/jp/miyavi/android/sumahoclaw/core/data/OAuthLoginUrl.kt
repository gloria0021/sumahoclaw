package jp.miyavi.android.sumahoclaw.core.data

import java.net.URI
import java.net.URLDecoder

/**
 * CLI のログインの URL の見分け方（ログインの帯と、設定の「Claude にログイン」で共有）。
 *
 * CLI はログインの URL を 2 本出すことがある（`claude auth login` など）。どちらかは `redirect_uri` で見分ける（先頭の文字列では見分けない）。
 * - 自動で戻る URL: `redirect_uri` が `localhost` / `127.0.0.1` / `[::1]`。CLI を動かしているマシンのブラウザでしか終われない
 * - コードを出す URL: それ以外。スマホのブラウザでも終われ、最後に出るコードを CLI に貼り戻す
 */
object OAuthLoginUrl {

    /** `redirect_uri` の値（1 つだけあるとき）。無い・2 つ以上・読めないときは null。 */
    fun redirectUri(url: String): String? {
        val query = runCatching { URI(url).rawQuery }.getOrNull() ?: return null
        val values = query.split('&').mapNotNull { pair ->
            val name = pair.substringBefore('=')
            if (name != "redirect_uri" || '=' !in pair) null
            else runCatching { URLDecoder.decode(pair.substringAfter('='), Charsets.UTF_8) }.getOrNull()
        }
        return values.singleOrNull()
    }

    /** 自動で戻る URL（この端末では終われない）。 */
    fun isLoopbackRedirect(url: String): Boolean {
        val host = redirectUri(url)?.let { runCatching { URI(it).host }.getOrNull() } ?: return false
        return host.lowercase() in LOOPBACK_HOSTS
    }

    /** コードを出す URL（`redirect_uri` がループバック以外の https）。 */
    fun isRemoteRedirect(url: String): Boolean {
        val redirect = redirectUri(url) ?: return false
        val uri = runCatching { URI(redirect) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() && uri.host.lowercase() !in LOOPBACK_HOSTS
    }

    private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")
}

/**
 * `claude auth login` の出力の読み取り（OpenClawTweak の `claude-login-gateway.mjs` と同じ判定）。
 * - 色・移動の制御を除き、URL はコードを出す URL（`redirect_uri` が `platform.claude.com/oauth/code/callback`）だけを採る
 * - CLI 2.1.333 以降の短い形（`?` のあとが不透明な識別子だけ）は、`If the browser didn't open, visit:` の次の行にあるときだけ採る
 * - 成功は、コードを送ったあとの `Login successful` と終了コード 0
 */
object ClaudeLoginOutput {
    const val CODE_CALLBACK = "https://platform.claude.com/oauth/code/callback"
    const val PROMPT = "Paste code here if prompted"
    private const val MANUAL_HINT = "If the browser didn't open, visit:"

    private val ALLOWED = setOf("https://claude.ai/oauth/authorize", "https://claude.com/cai/oauth/authorize")
    private val URL = Regex("https://[^\\s<>\"']{1,4096}")
    private val OPAQUE = Regex("^[ \\t]*(https://(?:claude\\.ai/oauth/authorize|claude\\.com/cai/oauth/authorize)\\?[A-Za-z0-9_-]{40,128})[ \\t]*[\\r\\n]")
    private val SUCCESS = Regex("(?m)(?:^|[\\r\\n])[ \\t]*Login successful\\.?[ \\t]*(?:$|[\\r\\n])")
    /** Claude が受け付ける形（`code` か `code#state`）。改行・制御文字・空白は通さない。 */
    private val CODE = Regex("^[A-Za-z0-9._~+/%=-]{1,2048}(?:#[A-Za-z0-9._~+/%=-]{1,1024})?$")
    private val ANSI = Regex("\\u001b\\[[0-?]*[ -/]*[@-~]|\\u001b\\][^\\u0007\\u001b]*(?:\\u0007|\\u001b\\\\)|\\u001b[@-Z\\\\-_]|[\\u0080-\\u009f]")

    /** 色・移動の制御を除く。 */
    fun strip(output: String): String = ANSI.replace(output, "")

    /** コードを待っているか（色を除いた出力）。 */
    fun waitingForCode(clean: String): Boolean = PROMPT in clean

    /** コードを出す URL。無ければ null。 */
    fun loginUrl(clean: String): String? {
        val manual = clean.split(Regex(Regex.escape(MANUAL_HINT) + "\\s*[\\r\\n]+")).let { if (it.size > 1) it.last() else null }
        manual?.let { OPAQUE.find(it)?.groupValues?.get(1) }?.let { return it }
        for (match in URL.findAll(clean)) {
            val uri = runCatching { URI(match.value) }.getOrNull() ?: continue
            if (uri.scheme + "://" + uri.rawAuthority + uri.rawPath !in ALLOWED || uri.rawUserInfo != null || uri.rawFragment != null) continue
            val params = uri.rawQuery.orEmpty().split('&').filter { '=' in it }.groupBy({ it.substringBefore('=') }) {
                runCatching { URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }.getOrDefault("")
            }
            if (params["redirect_uri"] != listOf(CODE_CALLBACK) || params["code"] != listOf("true")) continue
            if (listOf("client_id", "code_challenge", "state").all { params[it]?.singleOrNull()?.isNotEmpty() == true }) return match.value
        }
        return null
    }

    /** 送ってよいコード（前後の空白を除いたもの）。形が違えば null。 */
    fun normalizeCode(input: String): String? = input.trim().takeIf { CODE.matches(it) }

    /** コードを送ったあとの出力と終了コードから、ログインできたか。 */
    fun succeeded(clean: String, exitCode: Long?): Boolean = exitCode == 0L && SUCCESS.containsMatchIn(clean)
}

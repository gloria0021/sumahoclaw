package jp.miyavi.android.sumahoclaw.core.data

import java.security.SecureRandom
import java.util.Base64

/**
 * CLI がブラウザを開こうとしたことと、コマンドが終わったことを、シェルからアプリへ知らせる仕組み（spec 010 US2、
 * research R7・R8、contracts/terminal-markers.md）。ここは準備のコマンドを作ることと、アプリの印を読むことだけの純粋な関数。
 */
object TerminalBrowserHook {

    /** 合言葉（16 バイトの乱数の 16 進）。ターミナルを新しく開くたびに作る。 */
    fun newNonce(random: SecureRandom = SecureRandom()): String =
        ByteArray(NONCE_BYTES).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    /**
     * 新しく開いたシェルに打ち込む準備の 1 行（最後の `\r` 込み）。`BROWSER` を小さなスクリプトに向け、`bash`・`zsh` では
     * プロンプトの前に印を書かせる。どれもそのシェルの中だけで、設定ファイルには触れない（FR-006）。
     * 先頭の空白は、`HISTCONTROL=ignorespace`（多くの bash の既定）で履歴に残さないため。
     */
    fun hookCommand(nonce: String): String {
        require(nonce.matches(NONCE_PATTERN)) { "nonce" }
        val open = "\\033]$OSC_ID;$TAG;$nonce;open;%s\\007"
        val prompt = "\\033]$OSC_ID;$TAG;$nonce;prompt\\007"
        return " f=\"\${TMPDIR:-/tmp}/sumahoclaw-open-${nonce.take(8)}\"; " +
            "printf '%s\\n' '#!/bin/sh' " +
            "'u=\$(printf %s \"\$1\" | base64 | tr -d \"\\n\")' " +
            "'printf \"$open\" \"\$u\" 2>/dev/null >/dev/tty || printf \"$open\" \"\$u\" >&2' " +
            "> \"\$f\" && chmod 700 \"\$f\" && export BROWSER=\"\$f\"; " +
            "if [ -n \"\$ZSH_VERSION\" ]; then " +
            "_sumahoclaw_prompt() { printf '$prompt'; }; eval 'precmd_functions+=(_sumahoclaw_prompt)'; " +
            "elif [ -n \"\$BASH_VERSION\" ]; then " +
            "PROMPT_COMMAND=\"printf '$prompt'\${PROMPT_COMMAND:+;\$PROMPT_COMMAND}\"; " +
            "fi\r"
    }

    /**
     * OSC の中身（`ESC ]` と終わりの印を除いたもの）がアプリの印なら読む。合言葉が合わない・形が違う・
     * 読めない URL なら null（そのままエミュレータへ渡す）。
     */
    fun parseMarker(body: String, nonce: String?): AppMarker? {
        if (nonce == null || !body.startsWith(PREFIX)) return null
        val parts = body.removePrefix(PREFIX).split(';')
        if (parts.firstOrNull() != nonce) return null
        return when (parts.getOrNull(1)) {
            "prompt" -> AppMarker.Prompt.takeIf { parts.size == 2 }
            "open" -> {
                val encoded = parts.getOrNull(2)?.takeIf { parts.size == 3 && it.length <= MAX_ENCODED } ?: return null
                val url = runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull()?.trim() ?: return null
                AppMarker.Open(url).takeIf { url.toByteArray().size <= MAX_URL_BYTES && isWebUrl(url) }
            }
            else -> null
        }
    }

    /** `http`・`https` で、ホストがあり、空白・制御文字を含まない URL か。 */
    fun isWebUrl(url: String): Boolean = WEB_URL.matches(url)

    const val OSC_ID = "7770"
    private const val TAG = "sumahoclaw"
    private const val PREFIX = "$OSC_ID;$TAG;"
    private const val NONCE_BYTES = 16
    private val NONCE_PATTERN = Regex("[0-9a-f]{32}")
    private const val MAX_URL_BYTES = 2_048
    private const val MAX_ENCODED = (MAX_URL_BYTES + 2) / 3 * 4
    private val WEB_URL = Regex("(?i)https?://[^\\s/?#\\u0000-\\u001f\\u007f]+[^\\s\\u0000-\\u001f\\u007f]*")
}

/** アプリの印（`ESC ] 7770 ; sumahoclaw ; <合言葉> ; …`）。 */
sealed interface AppMarker {
    /** CLI がブラウザで開こうとした URL。 */
    data class Open(val url: String) : AppMarker
    /** シェルがプロンプトを出す（コマンドが終わった）。 */
    data object Prompt : AppMarker
}

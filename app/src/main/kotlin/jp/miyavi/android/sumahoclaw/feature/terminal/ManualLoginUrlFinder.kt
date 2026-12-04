package jp.miyavi.android.sumahoclaw.feature.terminal

import jp.miyavi.android.sumahoclaw.core.data.OAuthLoginUrl

/**
 * 色を除いた行を 1 行ずつ受け取り、スマホのブラウザでも終われるログインの URL を探す。
 * CLI がブラウザで開こうとする URL は `redirect_uri` が `localhost` のことが多く、Gateway のマシンでしか終われない。
 * その代わりに、CLI が手で開く用に出す URL（コードを出す URL）を帯に出すために使う。
 *
 * - `If the browser didn't open, visit:` のような案内の行と、その次の行から始まる URL（`claude` の短い形も含む）
 * - `redirect_uri` がループバック以外の https の URL
 *
 * 端末の幅で改行が入って続いた URL は、空白の無い URL の文字だけの行をつないで 1 本にする（つなぐたびに出し直す）。
 * 1 つずつ順に呼ぶ。
 */
class ManualLoginUrlFinder {
    private var armed = false
    private var hinted = false
    private var collecting: StringBuilder? = null

    fun onLine(line: String): ScanEvent.LoginUrl? {
        val text = line.trim()
        val current = collecting
        if (current != null && text.isNotEmpty() && CONTINUATION.matches(text) && !text.startsWith("https://", ignoreCase = true)) {
            current.append(text)
            return evaluate()
        }
        collecting = null
        val hint = HINT.containsMatchIn(text)
        val url = URL.find(text)
        if (url == null || (!hint && url.range.first != 0)) {
            // 案内は次の 1 行にだけ効かせる
            armed = hint
            return null
        }
        hinted = hint || armed
        armed = false
        collecting = StringBuilder(url.value.trimUrlEnd())
        return evaluate()
    }

    fun reset() {
        armed = false
        hinted = false
        collecting = null
    }

    private fun evaluate(): ScanEvent.LoginUrl? {
        val url = collecting?.toString()?.trimUrlEnd() ?: return null
        val usable = if (hinted) !OAuthLoginUrl.isLoopbackRedirect(url) else OAuthLoginUrl.isRemoteRedirect(url)
        return if (usable) ScanEvent.LoginUrl(url) else null
    }

    private companion object {
        val HINT = Regex(
            "(?i)(?:didn't|did not|doesn't|does not|can't|cannot|couldn't|could not|unable to|failed to)\\s+open|" +
                "visit:|(?:open|paste|copy)\\s+(?:this|the following)\\s+(?:url|link)",
        )
        val URL = Regex("(?i)https://[^\\s<>\"'\\u0000-\\u001f]+")
        /** 改行で続いた URL の残り（空白の無い URL の文字だけ）。 */
        val CONTINUATION = Regex("[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
    }
}

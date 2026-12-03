package jp.miyavi.android.sumahoclaw.feature.terminal

/**
 * 色を除いた行を 1 行ずつ受け取り、ログインのコードを探す（spec 010 FR-004、research R6）。
 * 手がかりの語のある行と、その次の 2 行の中にある `XXXX-XXXX` / `XXXX-XXXXX` の形をコードとする。
 * URL は同じコマンドの出力の `https` のうち、コードより前で最も新しいもの。無ければ、コードの後に出た最初のもの。
 * 1 つずつ順に呼ぶ。
 */
class LoginCodeFinder {
    /** 手がかりの語の行から、コードを探す残りの行数。 */
    private var linesToSearch = 0
    private var lastUrl: String? = null
    private var code: String? = null
    private var codeUrl: String? = null

    /** 1 行。コードが見つかった・コードの URL が分かったら、その出来事。 */
    fun onLine(line: String): ScanEvent.LoginCode? {
        val url = if (line.contains("https://", ignoreCase = true)) URL.find(line)?.value?.trimUrlEnd() else null
        if (KEYWORD.containsMatchIn(line)) linesToSearch = SEARCH_LINES
        if (linesToSearch > 0) {
            linesToSearch--
            val found = CODE.find(line)?.value
            if (found != null && found != code) {
                linesToSearch = 0
                code = found
                codeUrl = url ?: lastUrl
                url?.let { lastUrl = it }
                return ScanEvent.LoginCode(found, codeUrl)
            }
        }
        if (url != null) {
            lastUrl = url
            val current = code
            if (current != null && codeUrl == null) {
                codeUrl = url
                return ScanEvent.LoginCode(current, url)
            }
        }
        return null
    }

    fun reset() {
        linesToSearch = 0
        lastUrl = null
        code = null
        codeUrl = null
    }

    private companion object {
        const val SEARCH_LINES = 3
        val KEYWORD = Regex("(?i)one-time code|user code|device code|verification code|enter the code|enter this code")
        val CODE = Regex("\\b[A-Z0-9]{4,5}-[A-Z0-9]{4,5}\\b")
        val URL = Regex("(?i)https://[^\\s<>\"'\\u0000-\\u001f]+")
    }
}

/** URL の後ろに付いた句読点と、対応する開き括弧が URL の中に無い閉じ括弧を外す。 */
internal fun String.trimUrlEnd(): String {
    var end = length
    while (end > 0) {
        val c = this[end - 1]
        val drop = when (c) {
            '.', ',', ';', ':', '!', '?', '\'', '"' -> true
            ')' -> count(0, end, '(') < count(0, end, ')')
            ']' -> count(0, end, '[') < count(0, end, ']')
            '}' -> count(0, end, '{') < count(0, end, '}')
            else -> false
        }
        if (!drop) break
        end--
    }
    return substring(0, end)
}

private fun String.count(from: Int, to: Int, c: Char): Int {
    var n = 0
    for (i in from until to) if (this[i] == c) n++
    return n
}

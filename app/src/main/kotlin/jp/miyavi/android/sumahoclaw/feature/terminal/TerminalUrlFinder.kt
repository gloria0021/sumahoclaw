package jp.miyavi.android.sumahoclaw.feature.terminal

/** OSC 8 で文字に埋め込まれた URL（見えている文字で覚える。research R4）。 */
data class TerminalLink(val text: String, val url: String)

/**
 * 押した位置の URL を探す（spec 010 FR-001・002、research R3・R4）。[text] は押した行を折り返しの前後とつないだ 1 本の行、
 * [offset] はその中の押した文字の位置。先に OSC 8 の文字（新しいものから）を探し、無ければ URL の形を探す。
 */
fun terminalUrlAt(text: String, offset: Int, links: List<TerminalLink>): String? {
    if (offset !in text.indices || text[offset].isWhitespace()) return null
    for (link in links.asReversed()) {
        var from = 0
        while (true) {
            val at = text.indexOf(link.text, from)
            if (at < 0 || at > offset) break
            if (offset < at + link.text.length) return link.url
            from = at + 1
        }
    }
    for (match in WEB_URL.findAll(text)) {
        if (match.range.first > offset) break
        val url = match.value.trimUrlEnd()
        if (offset < match.range.first + url.length) return url
    }
    return null
}

/** 覚えておく OSC 8 の文字の数。 */
const val MAX_TERMINAL_LINKS = 256

/** 折り返しをつなぐ行の数（押した行の前後それぞれ）。 */
const val MAX_WRAPPED_ROWS = 32

private val WEB_URL = Regex("(?i)https?://[^\\s<>\"'\\u0000-\\u001f]+")

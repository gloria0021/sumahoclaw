package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

/*
 * 生成中の応答の Markdown を、確定した所から装飾して出す（マスター指定 2026-12-08。以前は応答が終わるまで生の文字で出していた）。
 * - ブロック: 閉じたブロック（空行の前・閉じたコードブロック・見出しの行・箇条書きの行・表の行）までを Markdown として描き、
 *   その先の書きかけだけを文字のまま 1 文字ずつ出す（[markdownBlockBoundaries]）
 * - 行の中: 書きかけの所でも、閉じた装飾（`コード`・**太字**・*斜体*・~~取り消し~~・[リンク](URL)）は記号を消して装飾する
 *   （[streamingInline]）。閉じていない記号は文字のまま
 */

/**
 * 確定したブロックの終わりの位置（その位置より前は、あとから文字が届いても Markdown の解釈が変わらない）を、前から順に返す。
 * 区切りは、コードブロックの外の 空行の後・見出しの行の後・区切り線の行の後・箇条書きの行の後・表の行の後（区切りの行が来てから）と、
 * 閉じたコードブロックの後。段落と引用は、続きの行がつながりうるので空行まで待つ。末尾の改行の無い行は書きかけとして数えない。
 */
internal fun markdownBlockBoundaries(text: String): IntArray {
    val out = ArrayList<Int>()
    var fence: String? = null   // 開いているコードブロックの印（``` や ~~~ の並び）
    var tableHeader = false     // 直前の行が表の見出しになりうる（| で始まる）
    var inTable = false
    var start = 0
    while (true) {
        val nl = text.indexOf('\n', start)
        if (nl < 0) break
        val line = text.substring(start, nl)
        val end = nl + 1
        val trimmed = line.trimStart()
        val indent = line.length - trimmed.length
        if (fence != null) {
            if (indent < 4 && trimmed.startsWith(fence) && trimmed.trimEnd().all { it == fence!![0] }) {
                fence = null
                out += end
            }
        } else {
            val open = FENCE.matchAt(trimmed, 0)?.takeIf { indent < 4 }
            when {
                // コードブロックは前の段落を切る（前までは確定）。書きかけのコードは、残りの文字の側で等幅にして出す
                open != null -> { fence = open.value; tableHeader = false; inTable = false; out += start }
                trimmed.isBlank() -> { tableHeader = false; inTable = false; out += end }
                indent < 4 && (HEADING.matchesAt(trimmed) || RULE.matches(trimmed.trimEnd())) -> {
                    tableHeader = false; inTable = false; out += end
                }
                trimmed.startsWith("|") -> {
                    if (inTable) out += end
                    else if (tableHeader && TABLE_DELIMITER.matches(trimmed.trimEnd())) { inTable = true; out += end }
                    else tableHeader = true
                }
                indent < 4 && LIST_ITEM.matchesAt(trimmed) -> { tableHeader = false; inTable = false; out += end }
                else -> { tableHeader = false; inTable = false }
            }
        }
        start = end
    }
    return out.toIntArray()
}

/** [boundaries] のうち [limit] 以下でいちばん後ろの区切り（無ければ 0）。 */
internal fun lastBoundaryAtOrBefore(boundaries: IntArray, limit: Float): Int {
    var best = 0
    for (b in boundaries) { if (b <= limit) best = b else break }
    return best
}

/** 行の中の装飾の色と形（画面のテーマから作って渡す）。 */
internal data class InlineStyles(val code: SpanStyle, val link: SpanStyle)

/**
 * 書きかけのブロックの文字に、閉じた行の中の装飾を付ける。閉じた装飾の記号は消し、閉じていない記号は文字のまま残す。
 * 書きかけのコードブロック（``` で始まる）は、最初の行の印を消して、中身を等幅で出す。
 * 箇条書きの印（`- ` など）は、同じ長さの `• ` にする（文字の数を変えないので、1 文字ずつ出す位置がずれない）。
 */
internal fun streamingInline(tail: String, styles: InlineStyles): AnnotatedString {
    // 書きかけのコードブロック: 印の行を消して、中身を等幅で出す（区切りはコードブロックの前で切るので、ここでは頭にしか来ない）
    if (tail.trimStart().let { FENCE.matchAt(it, 0) != null }) {
        val body = tail.substringAfter('\n', "")
        return buildAnnotatedString { withStyle(styles.code) { append(body) } }
    }
    return buildAnnotatedString { appendInline(tail, styles, lineStart = true) }
}

private fun AnnotatedString.Builder.appendInline(text: String, styles: InlineStyles, lineStart: Boolean) {
    var i = 0
    var atStart = lineStart
    while (i < text.length) {
        if (atStart) {
            atStart = false
            val m = BULLET.matchAt(text, i)
            if (m != null) {
                append(m.groupValues[1]); append("• ")
                i = m.range.last + 1
                continue
            }
        }
        val c = text[i]
        if (c == '\n') { append(c); i++; atStart = true; continue }
        val span = inlineSpanAt(text, i)
        if (span == null) { append(c); i++; continue }
        val (end, inner, kind) = span
        when (kind) {
            Inline.CODE -> withStyle(styles.code) { append(inner) }
            Inline.LINK -> withStyle(styles.link) { appendInline(inner, styles, lineStart = false) }
            else -> withStyle(kind.style!!) { appendInline(inner, styles, lineStart = false) }
        }
        i = end
    }
}

private enum class Inline(val style: SpanStyle?) {
    CODE(null),
    BOLD(SpanStyle(fontWeight = FontWeight.Bold)),
    ITALIC(SpanStyle(fontStyle = FontStyle.Italic)),
    STRIKE(SpanStyle(textDecoration = TextDecoration.LineThrough)),
    LINK(null),
}

/** [i] から始まる閉じた装飾（終わりの次の位置・中身・種類）。同じ行の中で閉じていなければ null。 */
private fun inlineSpanAt(s: String, i: Int): Triple<Int, String, Inline>? {
    val lineEnd = s.indexOf('\n', i).let { if (it < 0) s.length else it }
    fun closed(open: String, kind: Inline, wordEdge: Boolean = false): Triple<Int, String, Inline>? {
        if (!s.startsWith(open, i)) return null
        val from = i + open.length
        if (from >= lineEnd || s[from].isWhitespace()) return null
        if (wordEdge && i > 0 && s[i - 1].isLetterOrDigit()) return null
        var close = s.indexOf(open, from + 1)
        while (close in from + 1 until lineEnd) {
            val okEdge = !wordEdge || close + open.length >= s.length || !s[close + open.length].isLetterOrDigit()
            if (!s[close - 1].isWhitespace() && okEdge) return Triple(close + open.length, s.substring(from, close), kind)
            close = s.indexOf(open, close + 1)
        }
        return null
    }
    return when (s[i]) {
        '`' -> {
            val close = s.indexOf('`', i + 1)
            if (close in i + 2 until lineEnd) Triple(close + 1, s.substring(i + 1, close), Inline.CODE) else null
        }
        '*' -> closed("**", Inline.BOLD) ?: closed("*", Inline.ITALIC)
        '_' -> closed("__", Inline.BOLD, wordEdge = true) ?: closed("_", Inline.ITALIC, wordEdge = true)
        '~' -> closed("~~", Inline.STRIKE)
        '[' -> {
            val m = LINK.matchAt(s, i) ?: return null
            if (m.range.last >= lineEnd) null else Triple(m.range.last + 1, m.groupValues[1], Inline.LINK)
        }
        else -> null
    }
}

private val FENCE = Regex("(`{3,}|~{3,})")
private val HEADING = Regex("#{1,6}(\\s|$)")
private val RULE = Regex("([-*_])(\\s*\\1){2,}")
private val LIST_ITEM = Regex("([-*+]|\\d{1,9}[.)])\\s")
private val TABLE_DELIMITER = Regex("\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?")
private val BULLET = Regex("([ \\t]*)[-*+] (?!\\[)")
private val LINK = Regex("\\[([^\\]\\n]+)]\\(([^)\\s]+)\\)")

private fun Regex.matchesAt(s: String) = matchAt(s, 0) != null

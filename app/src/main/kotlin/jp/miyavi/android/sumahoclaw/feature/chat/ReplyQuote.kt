package jp.miyavi.android.sumahoclaw.feature.chat

import androidx.compose.runtime.Immutable
import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart

/**
 * エージェントの発言への返信（マスター指定 2026-12-11。見た目は案 C: 元の発言の小さな吹き出しを自分の吹き出しの上端に重ねる）。
 *
 * Gateway の `chat.send` には返信先の欄が無いので、元の発言の書き出しを Markdown の引用にして本文の先頭に付けて送る
 * （エージェントには普通の引用付きの発言として届く）。会話を開き直したときは、自分の発言が引用で始まり、その中身が
 * それより前のエージェントの発言の書き出しと一致すれば返信として見せる（[resolveReply]）。
 */

/** 入力中の返信先。[messageId] は元の発言（押すと飛ぶ先）、[excerpt] は引用にして送る書き出し。 */
@Immutable
data class ReplyTarget(val messageId: String, val excerpt: String)

/** 会話の中の返信（自分の発言）。[sourceId] は元の発言、[excerpt] は重ねる吹き出しの 1 行、[body] は引用を外した本文。 */
@Immutable
data class ReplyRef(val sourceId: String, val excerpt: String, val body: String)

/**
 * 引用にする書き出し。Markdown の行頭の印を外し、空でない先頭の [REPLY_EXCERPT_LINES] 行を 1 行ずつ、合わせて [REPLY_EXCERPT_CHARS] 字まで。
 * 切ったら末尾に「…」。エージェントは会話の流れを持っているので、どれへの返信かが分かれば足りる（プロンプトを膨らませない）。
 */
internal fun replyExcerpt(text: String): String {
    val lines = text.lineSequence()
        .map(::stripLineMarks)
        .filter(String::isNotBlank)
        .toList()
    val picked = lines.take(REPLY_EXCERPT_LINES)
    val joined = picked.joinToString("\n")
    val cut = joined.length > REPLY_EXCERPT_CHARS
    val body = if (cut) joined.take(REPLY_EXCERPT_CHARS).trimEnd() else joined
    return if (cut || lines.size > picked.size) "$body$ELLIPSIS" else body
}

/** 行頭の Markdown の印（見出し・引用・箇条書き・コードの柵）と、行の中の強調・コードの印を外す。 */
private fun stripLineMarks(line: String): String =
    line.trim()
        .replace(LINE_MARK, "")
        .replace("**", "").replace("__", "").replace("`", "")
        .trim()

/** 送る本文。返信先の書き出しを、ほかの引用より前の引用にする。 */
internal fun withReply(text: String, reply: ReplyTarget?, quotes: List<String>): String =
    withQuotes(text, listOfNotNull(reply?.excerpt) + quotes)

/**
 * 自分の発言の先頭の引用を返信として読む。引用の行（`> `）が続き、空行のあとに本文がある形だけ。
 * 引用の中身（比べるための形）と本文を返す。
 */
internal fun parseReplyQuote(text: String): Pair<String, String>? {
    if (!text.startsWith(">")) return null
    val lines = text.lines()
    val quoteEnd = lines.indexOfFirst { !it.startsWith(">") }
    if (quoteEnd <= 0) return null
    val body = lines.drop(quoteEnd).joinToString("\n").trim()
    if (body.isEmpty()) return null
    val needle = normalizeForMatch(lines.take(quoteEnd).joinToString("\n") { it.removePrefix(">").trim() })
    return if (needle.isEmpty()) null else needle to body
}

/** 比べるための形（空白をそろえ、末尾の「…」を外す）。 */
private fun normalizeForMatch(text: String): String =
    text.removeSuffix(ELLIPSIS).replace(WHITESPACE, " ").trim()

/**
 * [message]（自分の発言）が [earlier]（それより前のエージェントの発言。新しい順）のどれかへの返信なら、その返信を返す。
 * 元の発言から作った書き出しが、引用の中身と同じなら返信とみなす（「プロンプトに入力」で文の途中を引用したものは返信にしない）。
 */
internal fun resolveReply(message: ChatMessage, earlier: List<ChatMessage>): ReplyRef? {
    if (message.role != ChatMessage.Role.USER || message.parts.any { it !is MessagePart.Text }) return null
    val (needle, body) = parseReplyQuote(message.text) ?: return null
    val source = earlier.firstOrNull { candidate ->
        val text = candidate.text
        text.isNotBlank() && normalizeForMatch(replyExcerpt(text)) == needle
    } ?: return null
    return ReplyRef(source.id, replyExcerpt(source.text).replace('\n', ' '), body)
}

/** 返信先を探すときに遡るエージェントの発言の数（古すぎる発言への引用は、ただの引用として出す）。 */
internal const val REPLY_SEARCH_LIMIT = 200

private const val REPLY_EXCERPT_LINES = 2
private const val REPLY_EXCERPT_CHARS = 200
private const val ELLIPSIS = "…"
private val LINE_MARK = Regex("^(#{1,6}\\s+|>\\s*|[-*+]\\s+|\\d{1,9}[.)]\\s+|```\\S*|~~~\\S*)")
private val WHITESPACE = Regex("\\s+")

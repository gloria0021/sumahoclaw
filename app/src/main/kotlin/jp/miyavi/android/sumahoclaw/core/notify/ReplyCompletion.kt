package jp.miyavi.android.sumahoclaw.core.notify

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart

/** 会話の最後に見た状態（実行中か、最後の動きの時刻）。 */
internal data class ObservedSession(val running: Boolean, val updatedAt: Long?)

/** 通知を確かめる契機。push-sender の SessionTracker と同じ。 */
internal sealed interface SessionChange {
    /** 実行中 → 止まった（応答の完了）。 */
    data object Completed : SessionChange

    /** 止まったまま新しい動きがあった（自動化の結果が会話に届いたかもしれない。[since] より新しいものだけ）。 */
    data class Committed(val since: Long) : SessionChange
}

/** 前の状態から今の状態への変化。初めて見た会話（[prev] が null）と、実行中のあいだは何もしない。 */
internal fun sessionChange(prev: ObservedSession?, next: ObservedSession): SessionChange? {
    if (prev == null || next.running) return null
    if (prev.running) return SessionChange.Completed
    val since = prev.updatedAt ?: return null
    val now = next.updatedAt ?: return null
    return if (now > since) SessionChange.Committed(since) else null
}

/** 止まったままの動きで通知してよい応答か。[since] より新しく会話に届いた自動化の結果だけ（題の変更などで古い応答を出し直さない）。 */
internal fun isNewAutomationResult(reply: ChatMessage, since: Long): Boolean =
    reply.automationResult && (reply.timestamp ?: 0) > since

/**
 * 通知にする応答。最後の利用者の文より後の、最後のエージェントの応答（エラーは除く）。無ければ null。
 */
internal fun replyToNotify(messages: List<ChatMessage>): ChatMessage? {
    val lastUser = messages.indexOfLast { it.role == ChatMessage.Role.USER }
    return messages.drop(lastUser + 1).lastOrNull { message ->
        message.role == ChatMessage.Role.ASSISTANT && !message.isError && message.notice == null &&
            message.parts.any { it is MessagePart.Text && it.markdown.isNotBlank() || it is MessagePart.Image }
    }
}

/** 通知の本文。Markdown の記号を除いた冒頭（[limit] 文字まで）。文が無く画像だけなら [imageLabel]。 */
internal fun notificationText(message: ChatMessage, imageLabel: String, limit: Int = REPLY_TEXT_LIMIT): String {
    val text = plainText(message.parts.filterIsInstance<MessagePart.Text>().joinToString("\n") { it.markdown })
    if (text.isEmpty()) return imageLabel
    return if (text.length <= limit) text else text.take(limit).trimEnd() + "…"
}

/**
 * Markdown の記号を落とした文（通知は装飾を描けないため）。改行は残し、行の中の空白は 1 つに、空行は 1 つまでにまとめる
 * （広げた通知は改行どおりに出る。マスター指定 2026-12-07）。push-sender の plainText と同じ。
 */
internal fun plainText(markdown: String): String = markdown
    .replace(Regex("\\r\\n?"), "\n")
    .replace(Regex("```[^\\n]*\\n?"), "")
    .replace(Regex("`([^`]*)`"), "$1")
    .replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("(?m)^[ \\t]{0,3}(#{1,6}|>+|[-*+]|\\d+\\.)[ \\t]+"), "")
    .replace(Regex("(\\*\\*|__|~~)(.+?)\\1"), "$2")
    .replace(Regex("(?<![\\w*])[*_](?!\\s)(.+?)(?<!\\s)[*_](?![\\w*])"), "$1")
    .replace(Regex("<[^>]+>"), "")
    .replace(Regex("[^\\S\\n]+"), " ")
    .replace(Regex(" ?\\n ?"), "\n")
    .replace(Regex("\\n{3,}"), "\n\n")
    .trim()

/** 閉じた通知の 1 行。改行を空白にする（広げた通知は改行のまま）。 */
internal fun oneLine(text: String): String = text.replace(Regex("\\s*\\n\\s*"), " ")

private const val REPLY_TEXT_LIMIT = 300

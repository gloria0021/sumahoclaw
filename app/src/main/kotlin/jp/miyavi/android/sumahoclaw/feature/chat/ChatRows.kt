package jp.miyavi.android.sumahoclaw.feature.chat

import androidx.compose.runtime.Immutable
import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.SystemNotice
import jp.miyavi.android.sumahoclaw.core.data.MessagePart

/**
 * 会話の一覧の 1 行。続いたツールの実行は 1 行にまとめ、次にエージェントの応答が来たらその応答の見出しに入れる。
 * 変わっていない行は前と同じインスタンスを使い回す（履歴を取り直しても、表示済みの行を組み立て直さない）。
 */
@Immutable
data class ChatRow(
    /** LazyColumn の key（`chatRowKeys`）。 */
    val key: String,
    val items: List<MessageUi>,
    /** ツールだけの行ならその全部、応答の行なら応答の前に続いたツールの呼び出し。 */
    val tools: List<MessagePart.ToolCall>,
    /** 同じ実行の応答が続くときのつながり（連結して見せる。マスター指定 2026-12-08）。 */
    val chain: ReplyChain = ReplyChain.NONE,
    /** 自分の発言がエージェントの発言への返信なら、その返信（元の発言を上端に重ねて見せる。マスター指定 2026-12-11）。 */
    val reply: ReplyRef? = null,
) {
    val last: MessageUi get() = items.last()

    /** ツールの実行だけの行（応答はまだ来ていない）。 */
    val toolsOnly: Boolean get() = contentType == CONTENT_TOOLS

    /** 行の形ごとに LazyColumn の部品を使い回す。 */
    val contentType: Int get() {
        val message = last.message
        return when {
            message.notice != null -> CONTENT_NOTICE
            message.parts.isEmpty() -> CONTENT_MODEL_CHANGE
            message.parts.all { it is MessagePart.ToolCall } -> CONTENT_TOOLS
            message.role == ChatMessage.Role.USER -> CONTENT_USER
            else -> CONTENT_REPLY
        }
    }

    internal companion object {
        const val CONTENT_NOTICE = 0
        const val CONTENT_MODEL_CHANGE = 1
        const val CONTENT_TOOLS = 2
        const val CONTENT_USER = 3
        const val CONTENT_REPLY = 4
    }
}

/**
 * 同じ実行のエージェントの応答が続くときのつながり（マスター指定 2026-12-08）。
 * [before] は前（古い方）に同じ実行の応答の行がある、[after] は後ろに続く。続いた応答は吹き出しを分けたまま並べ、
 * 下の 1 行（時刻・回答時間・ツールの開閉・コピー・リアクション）は最後の吹き出しの下に 1 回だけ出す。[copyText] と [tools] は最後の行で、
 * 続いた応答の全文と、あいだのツールの実行の全部（吹き出しのあいだにツールの開閉を挟むとつながって見えないため、まとめて下の 1 行に置く）
 */
@Immutable
data class ReplyChain(
    val before: Boolean,
    val after: Boolean,
    val copyText: String? = null,
    val tools: List<MessagePart.ToolCall> = emptyList(),
) {
    val linked: Boolean get() = before || after

    companion object {
        val NONE = ReplyChain(before = false, after = false)
    }
}

/**
 * スラッシュコマンドの直後に Claude CLI の記録から取り込まれた、そのコマンドの引数と同じ文の利用者の発言を除く
 * （`/goal 全部進めて` の次に「全部進めて」だけの吹き出しが重なって出ていた。マスター指摘 2026-12-13）。
 */
internal fun dropCliCommandEchoes(messages: List<ChatMessage>): List<ChatMessage> {
    if (messages.none { it.importedFromCli }) return messages
    return messages.filterIndexed { i, message ->
        val previous = messages.getOrNull(i - 1)
        !(message.importedFromCli && message.role == ChatMessage.Role.USER && previous != null && previous.role == ChatMessage.Role.USER &&
            !previous.importedFromCli && previous.text.startsWith("/") && commandArguments(previous.text).let { it.isNotEmpty() && it == message.text.trim() })
    }
}

/** `/名前 引数` の引数（空白で区切った後ろ。無ければ空）。 */
private fun commandArguments(text: String): String {
    val end = text.indexOfFirst(Char::isWhitespace)
    return if (end < 0) "" else text.substring(end).trim()
}

/**
 * 記録から一覧の行を作る。前の行と中身が同じメッセージは前の [MessageUi] を、メッセージが全部同じ行は前の [ChatRow] をそのまま使う。
 * Markdown の解析は作り直したメッセージだけ。メインスレッドの外で呼ぶ。
 */
internal fun buildChatRows(
    recorded: List<ChatMessage>,
    previous: List<ChatRow>,
    timeFormatter: (Long) -> String,
    parseMarkdown: (ChatMessage) -> List<com.mikepenz.markdown.model.State>,
): List<ChatRow> {
    val messages = dropCliCommandEchoes(recorded)
    val oldItems = previous.flatMap { it.items }
    val oldByKey = chatRowKeys(oldItems.map { it.message.id }).zip(oldItems).toMap()
    val keys = chatRowKeys(messages.map { it.id })
    val items = formatMessages(messages, timeFormatter).mapIndexed { i, fresh ->
        val old = oldByKey[keys[i]]
        if (old != null && old.message == fresh.message && old.timeLabel == fresh.timeLabel &&
            old.elapsedMs == fresh.elapsedMs && old.modelChange == fresh.modelChange
        ) old else fresh.copy(markdown = parseMarkdown(fresh.message))
    }
    val groups = groupChatRows(items)
    val rowKeys = chatRowKeys(groups.map { it.first().message.id })
    val oldRows = previous.associateBy { it.key }
    val chains = replyChains(groups)
    val replies = replyRefs(groups, chains)
    return groups.mapIndexed { i, group ->
        val old = oldRows[rowKeys[i]]
        if (old != null && old.chain == chains[i] && old.reply == replies[i] && old.items.size == group.size && old.items.indices.all { old.items[it] === group[it] }) old
        else ChatRow(rowKeys[i], group, rowTools(group), chains[i], replies[i])
    }
}

/**
 * 行ごとの返信（自分の発言の行だけ）。行は古い順なので、それまでのエージェントの発言を新しい順に [REPLY_SEARCH_LIMIT] 件まで持って比べる。
 * ほかの会話から届いたもの・お知らせは返信先にしない
 */
internal fun replyRefs(groups: List<List<MessageUi>>, chains: List<ReplyChain> = replyChains(groups)): List<ReplyRef?> {
    val recent = ArrayDeque<ChatMessage>()
    return groups.mapIndexed { index, group ->
        val last = group.last().message
        val reply = if (last.role == ChatMessage.Role.USER && last.text.startsWith(">")) resolveReply(last, recent) else null
        // 送信側も最後の行の copyText から引用する。ジャンプ先はその行の ID。
        val combined = chains[index].copyText
        group.forEach { ui ->
            val m = if (combined != null && ui.message === last) {
                last.copy(parts = listOf(MessagePart.Text(combined)))
            } else ui.message
            if (m.role == ChatMessage.Role.ASSISTANT && m.notice == null && !m.interSession && m.text.isNotBlank()) {
                recent.addFirst(m)
                if (recent.size > REPLY_SEARCH_LIMIT) recent.removeLast()
            }
        }
        reply
    }
}

/** 応答の行か（お知らせ・ツールだけ・利用者の発言ではない、エージェントの本文の行）。 */
private fun List<MessageUi>.isReply(): Boolean {
    val message = last().message
    return message.role == ChatMessage.Role.ASSISTANT && message.notice == null && message.parts.isNotEmpty() &&
        !message.parts.all { it is MessagePart.ToolCall }
}

/**
 * 隣り合う応答の行が同じ実行（runId が同じ。どちらかに無ければ、あいだに利用者の発言が無いのでつなぐ）なら、つながりを付ける。
 * 行は古い順に並んでいる
 */
internal fun replyChains(groups: List<List<MessageUi>>): List<ReplyChain> {
    fun linked(a: List<MessageUi>, b: List<MessageUi>): Boolean {
        if (!a.isReply() || !b.isReply()) return false
        // ほかの会話から届いたメッセージを挟めば別のやりとり。自動化の結果も単独（マスター指摘 2026-12-09）
        if (b.first().message.notice is SystemNotice.Forwarded) return false
        if (a.last().message.automationResult || b.last().message.automationResult) return false
        val ra = a.last().message.runId
        val rb = b.last().message.runId
        return ra == null || rb == null || ra == rb
    }
    val before = BooleanArray(groups.size) { i -> i > 0 && linked(groups[i - 1], groups[i]) }
    val after = BooleanArray(groups.size) { i -> i + 1 < groups.size && before[i + 1] }
    return groups.indices.map { i ->
        if (!before[i] && !after[i]) return@map ReplyChain.NONE
        if (after[i]) return@map ReplyChain(before[i], after = true)
        // 最後の行に、続いた応答の全文（コピー用）と、あいだのツールの実行の全部
        var start = i
        while (start > 0 && before[start]) start--
        val range = start..i
        val copy = range.map { groups[it].last().message.text.trim() }.filter(String::isNotEmpty).joinToString("\n\n")
        val tools = range.flatMap { r -> groups[r].flatMap { it.message.parts.filterIsInstance<MessagePart.ToolCall>() } }
        ReplyChain(before[i], after = false, copy, tools)
    }
}

/** 続いたツールの実行を 1 つにまとめ、次に来たエージェントの応答と同じ行にする。 */
private fun groupChatRows(items: List<MessageUi>): List<List<MessageUi>> = buildList {
    var tools = mutableListOf<MessageUi>()
    // ほかの会話から届いたメッセージは、続く返事と同じ行にする（返事の吹き出しに重ねて出す。マスター指定 2026-12-09）
    var forwarded: MessageUi? = null
    fun flush() {
        forwarded?.let { add(listOf(it)) }
        forwarded = null
        if (tools.isNotEmpty()) {
            add(tools)
            tools = mutableListOf()
        }
    }
    for (item in items) {
        val toolOnly = item.message.parts.isNotEmpty() && item.message.parts.all { it is MessagePart.ToolCall }
        val isReply = item.message.role == ChatMessage.Role.ASSISTANT && item.message.notice == null
        when {
            item.message.notice is SystemNotice.Forwarded -> {
                flush()
                forwarded = item
            }
            toolOnly -> tools += item
            isReply && (tools.isNotEmpty() || forwarded?.answeredBy(item) == true) -> {
                // 届いたメッセージへの返事でなければ（別の実行・自動化の結果）、届いたものは単独の行にする
                val answers = forwarded?.answeredBy(item) == true
                if (!answers) forwarded?.let { add(listOf(it)) }
                add(listOfNotNull(forwarded.takeIf { answers }) + tools + item)
                forwarded = null
                tools = mutableListOf()
            }
            else -> {
                flush()
                add(listOf(item))
            }
        }
    }
    flush()
}

/**
 * [reply] がこの届いたメッセージへの返事か。run が分かれば一致で、分からなければ自動化の結果でないことで決める
 * （届いたメッセージに返事をせず、次に自動化の結果が来たときにつなげない。マスター指摘 2026-12-09）。
 */
private fun MessageUi.answeredBy(reply: MessageUi): Boolean {
    if (reply.message.automationResult) return false
    val asked = message.runId
    val answered = reply.message.runId
    return asked == null || answered == null || asked == answered
}

private fun rowTools(group: List<MessageUi>): List<MessagePart.ToolCall> {
    val last = group.last().message
    val toolOnly = last.parts.isNotEmpty() && last.parts.all { it is MessagePart.ToolCall }
    return (if (toolOnly) group else group.dropLast(1)).flatMap { it.message.parts.filterIsInstance<MessagePart.ToolCall>() }
}

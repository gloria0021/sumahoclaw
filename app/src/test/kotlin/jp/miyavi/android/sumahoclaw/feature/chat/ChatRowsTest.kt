package jp.miyavi.android.sumahoclaw.feature.chat

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.Parse
import jp.miyavi.android.sumahoclaw.core.gateway.Frames
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/** 履歴を取り直しても、変わっていない行は前と同じインスタンスを使い回す（表示済みの行を組み立て直さない）。 */
class ChatRowsTest {
    private fun message(json: String): ChatMessage = Parse.message(Frames.json.parseToJsonElement(json).jsonObject, 0)!!
    private fun user(id: String, text: String) = message("""{"role":"user","content":"$text","__openclaw":{"id":"$id"}}""")
    private fun reply(id: String, text: String) = message("""{"role":"assistant","content":"$text","__openclaw":{"id":"$id"}}""")
    private fun tool(id: String) = message(
        """{"role":"assistant","content":[{"type":"toolCall","id":"c-$id","name":"read","arguments":{}}],"__openclaw":{"id":"$id"}}""",
    )

    private var parses = 0
    private fun build(messages: List<ChatMessage>, previous: List<ChatRow> = emptyList()) =
        buildChatRows(messages, previous, { "t" }) { parses++; emptyList() }

    /** 取り直すたびに Parse し直したのと同じ（中身は同じで別のインスタンス）。 */
    private fun refetched(vararg messages: ChatMessage) = messages.map { it.copy() }

    @Test fun sameHistory_reusesEveryRowAndSkipsMarkdown() {
        val first = build(listOf(user("u1", "hi"), reply("a1", "hello")))
        parses = 0
        val second = build(refetched(user("u1", "hi"), reply("a1", "hello")), first)
        assertEquals(2, second.size)
        second.indices.forEach { assertSame(first[it], second[it]) }
        assertEquals(0, parses)
    }

    @Test fun appendedMessage_keepsExistingRows() {
        val first = build(listOf(user("u1", "hi"), reply("a1", "hello")))
        parses = 0
        val second = build(refetched(user("u1", "hi"), reply("a1", "hello"), user("u2", "next")), first)
        assertSame(first[0], second[0])
        assertSame(first[1], second[1])
        assertEquals("next", second[2].last.message.text)
        assertEquals(1, parses)
    }

    @Test fun changedMessage_rebuildsOnlyThatRow() {
        val first = build(listOf(user("u1", "hi"), reply("a1", "hel")))
        val second = build(refetched(user("u1", "hi"), reply("a1", "hello")), first)
        assertSame(first[0], second[0])
        assertNotSame(first[1], second[1])
        assertEquals(first[1].key, second[1].key)
    }

    @Test fun toolsJoinTheNextReply_andRowGrowsWhenReplyArrives() {
        val first = build(listOf(user("u1", "go"), tool("t1")))
        assertEquals(2, first.size)
        assertEquals(1, first[1].tools.size)
        val second = build(refetched(user("u1", "go"), tool("t1"), reply("a1", "done")), first)
        assertEquals(2, second.size)
        // 同じ行（key は最初のツール）に応答が入り、応答の前のツールとして持つ
        assertEquals(first[1].key, second[1].key)
        assertEquals("done", second[1].last.message.text)
        assertEquals(1, second[1].tools.size)
        assertSame(first[1].items[0], second[1].items[0])
    }

    // ---- 続いた応答のつながり（2026-12-08）----

    private fun runReply(id: String, text: String, run: String) =
        message("""{"role":"assistant","content":"$text","runId":"$run","__openclaw":{"id":"$id"}}""")

    @Test fun consecutiveRepliesOfOneRun_areLinked_footerOnlyOnLast() {
        val rows = build(listOf(user("u1", "go"), runReply("a1", "first", "r1"), tool("t1"), runReply("a2", "second", "r1"), runReply("a3", "third", "r1")))
        assertEquals(ReplyChain.NONE, rows[0].chain)
        assertEquals(ReplyChain(before = false, after = true), rows[1].chain)
        // ツールの後の応答もつながる（ツールはその応答の行に入る）
        assertEquals(ReplyChain(before = true, after = true), rows[2].chain)
        assertEquals(1, rows[2].tools.size)
        // 最後の行だけが、全文のコピーと、あいだのツールの実行の全部を持つ
        val last = rows[3].chain
        assertEquals(true, last.before)
        assertEquals(false, last.after)
        assertEquals("first\n\nsecond\n\nthird", last.copyText)
        assertEquals(listOf("c-t1"), last.tools.map { it.callId })
    }

    @Test fun differentRunsOrUserBetween_areNotLinked() {
        val rows = build(listOf(runReply("a1", "one", "r1"), runReply("a2", "two", "r2"), user("u1", "hi"), runReply("a3", "three", "r2")))
        rows.forEach { assertEquals(ReplyChain.NONE, it.chain) }
    }

    private fun forwarded(id: String) = message(
        """{"role":"assistant","content":"please","provenance":{"kind":"inter_session","sourceSessionKey":"agent:blue:main","sourceTool":"sessions_send"},"__openclaw":{"id":"$id"}}""",
    )

    @Test fun forwardedMessage_sharesRowWithToolsAndReply() {
        val rows = build(listOf(user("u1", "hi"), forwarded("f1"), tool("t1"), reply("a1", "done"), forwarded("f2")))
        assertEquals(listOf(listOf("u1"), listOf("f1", "t1", "a1"), listOf("f2")), rows.map { r -> r.items.map { it.message.id } })
        // 行の目印は届いたメッセージ（返事が届いても同じ行のまま）
        assertEquals(rows[1].key, build(listOf(user("u1", "hi"), forwarded("f1"))).last().key)
    }

    @Test fun forwardedWithoutReply_keepsPendingToolsSeparate() {
        val rows = build(listOf(forwarded("f1"), tool("t1")))
        assertEquals(listOf(listOf("f1"), listOf("t1")), rows.map { r -> r.items.map { it.message.id } })
    }

    private fun forwardedRun(id: String, run: String) = message(
        """{"role":"assistant","content":"report","idempotencyKey":"$run:user","provenance":{"kind":"inter_session","sourceSessionKey":"agent:blue:main","sourceTool":"sessions_send"},"__openclaw":{"id":"$id","idempotencyKey":"$run:user"}}""",
    )
    private fun replyRun(id: String, run: String) = message("""{"role":"assistant","content":"ok","__openclaw":{"id":"$id","runId":"$run"}}""")
    private fun automation(id: String) = message(
        """{"role":"assistant","content":"today","openclawAutomation":{"kind":"cron","jobId":"j","runId":"cron:j:1"},"__openclaw":{"id":"$id"}}""",
    )

    @Test fun unansweredForwarded_staysAlone_andIsNotChained() {
        // ブルーからの 1 通目にキノが返し、2 通目には返さず、次に朝の自動化の結果が来た
        val rows = build(listOf(forwardedRun("f1", "r1"), replyRun("a1", "r1"), forwardedRun("f2", "r2"), automation("c1")))
        assertEquals(listOf(listOf("f1", "a1"), listOf("f2"), listOf("c1")), rows.map { r -> r.items.map { it.message.id } })
        rows.forEach { assertEquals(ReplyChain.NONE, it.chain) }
    }

    @Test fun replyOfAnotherRun_isNotAttachedToForwarded() {
        val rows = build(listOf(forwardedRun("f1", "r1"), replyRun("a1", "other")))
        assertEquals(listOf(listOf("f1"), listOf("a1")), rows.map { r -> r.items.map { it.message.id } })
    }

    // /goal の直後に CLI の記録から取り込まれた同じ文は出さない（マスター指摘 2026-12-13）
    @Test fun cliEchoOfCommandArguments_isDropped() {
        val sent = user("u1", "/goal 全部進めてOK")
        val echo = message("""{"role":"user","content":"全部進めてOK","__openclaw":{"id":"e1","importedFrom":"claude-cli"}}""")
        val rows = build(listOf(sent, echo, reply("a1", "了解")))
        assertEquals(listOf("u1", "a1"), rows.flatMap { it.items }.map { it.message.id })
        // 違う文・コマンドでない直前・利用者が自分で送った同じ文は残す
        val other = message("""{"role":"user","content":"別の文","__openclaw":{"id":"e2","importedFrom":"claude-cli"}}""")
        assertEquals(2, dropCliCommandEchoes(listOf(sent, other)).size)
        assertEquals(2, dropCliCommandEchoes(listOf(user("u2", "全部進めてOK"), echo)).size)
        assertEquals(2, dropCliCommandEchoes(listOf(sent, user("u3", "全部進めてOK"))).size)
    }
}

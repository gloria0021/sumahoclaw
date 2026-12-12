package jp.miyavi.android.sumahoclaw.feature.chat

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** エージェントの発言への返信（マスター指定 2026-12-11）。 */
class ReplyQuoteTest {
    private fun msg(id: String, role: ChatMessage.Role, text: String) =
        ChatMessage(id, role, listOf(MessagePart.Text(text)), timestamp = 1, runId = null, isError = false, truncated = false)

    private val answer = msg(
        "a1", ChatMessage.Role.ASSISTANT,
        "## 方針\n\nこの機能は **3 段**で組む。\n- ボタンは応答の下の 1 行\n- 入力欄に帯\n\n```kotlin\nval x = 1\n```",
    )

    @Test fun excerpt_takesTwoPlainLines_andMarksTheCut() {
        assertEquals("方針\nこの機能は 3 段で組む。…", replyExcerpt(answer.text))
        assertEquals("短い返事", replyExcerpt("短い返事"))
        val long = "あ".repeat(300)
        val cut = replyExcerpt(long)
        assertEquals(201, cut.length)
        assertTrue(cut.endsWith("…"))
    }

    @Test fun sentReply_isRecognized_andShowsBodyOnly() {
        val target = ReplyTarget(answer.id, replyExcerpt(answer.text))
        val sent = withReply("帯は引用と形を変えたい", target, emptyList())
        assertEquals("> 方針\n> この機能は 3 段で組む。…\n\n帯は引用と形を変えたい", sent)
        val reply = resolveReply(msg("u1", ChatMessage.Role.USER, sent), listOf(answer))
        assertNotNull(reply)
        assertEquals("a1", reply!!.sourceId)
        assertEquals("帯は引用と形を変えたい", reply.body)
        assertEquals("方針 この機能は 3 段で組む。…", reply.excerpt)
    }

    @Test fun replyComesBeforeOtherQuotes() {
        val target = ReplyTarget("a1", "元の発言")
        assertEquals("> 元の発言\n\n> 選んだ文\n\n本文", withReply("本文", target, listOf("選んだ文")))
    }

    @Test fun partialQuote_orUnknownSource_isNotAReply() {
        // 「プロンプトに入力」で文の途中を引用したものは、返信にしない
        assertNull(resolveReply(msg("u2", ChatMessage.Role.USER, "> 3 段で組む\n\nどういうこと？"), listOf(answer)))
        // 引用だけで本文が無い
        assertNull(resolveReply(msg("u3", ChatMessage.Role.USER, "> 方針"), listOf(answer)))
        // 元の発言が見つからない
        assertNull(resolveReply(msg("u4", ChatMessage.Role.USER, "> 消えた発言\n\n本文"), listOf(answer)))
        // 引用で始まらない
        assertNull(parseReplyQuote("本文\n> 後ろの引用"))
    }

    @Test fun rows_resolveAgainstEarlierRepliesOnly() {
        val sent = withReply("了解", ReplyTarget("a1", replyExcerpt(answer.text)), emptyList())
        val user = msg("u1", ChatMessage.Role.USER, sent)
        fun ui(m: ChatMessage) = MessageUi(m, timeLabel = null, elapsedMs = null)
        // 元の発言より前に返信が来ることはない（後ろの発言とは照らさない）
        assertNull(replyRefs(listOf(listOf(ui(user)), listOf(ui(answer))))[0])
        assertEquals("a1", replyRefs(listOf(listOf(ui(answer)), listOf(ui(user))))[1]?.sourceId)
    }

    @Test fun consecutiveAnswersUseTheSameTextForSendingAndRestoring() {
        val first = msg("a1", ChatMessage.Role.ASSISTANT, "確認します")
        val last = msg("a2", ChatMessage.Role.ASSISTANT, "完了しました")
        fun row(message: ChatMessage) = listOf(MessageUi(message, timeLabel = null, elapsedMs = null))
        val rows = listOf(row(first), row(last))
        val quoted = replyExcerpt(replyChains(rows).last().copyText!!)
        val sent = withReply("了解", ReplyTarget(last.id, quoted), emptyList())
        val ref = replyRefs(rows + listOf(row(msg("u", ChatMessage.Role.USER, sent)))).last()!!
        assertEquals("a2", ref.sourceId)
        assertEquals("確認します 完了しました", ref.excerpt)
        assertEquals("了解", ref.body)
    }
}

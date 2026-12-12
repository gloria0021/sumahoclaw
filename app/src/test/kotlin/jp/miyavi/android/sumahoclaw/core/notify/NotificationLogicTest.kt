package jp.miyavi.android.sumahoclaw.core.notify

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationLogicTest {
    private fun msg(
        id: String, role: ChatMessage.Role, text: String? = null, error: Boolean = false, image: Boolean = false,
        timestamp: Long? = null, automation: Boolean = false,
    ) = ChatMessage(
        id = id, role = role,
        parts = listOfNotNull(text?.let { MessagePart.Text(it) }, if (image) MessagePart.Image("u", null, "image/png") else null),
        timestamp = timestamp, runId = null, isError = error, truncated = false, automationResult = automation,
    )

    @Test
    fun sessionChange_completionAndIdleActivity() {
        fun o(running: Boolean, at: Long?) = ObservedSession(running, at)
        assertNull(sessionChange(null, o(false, 5)))
        assertNull(sessionChange(o(false, 5), o(true, 6)))
        assertEquals(SessionChange.Completed, sessionChange(o(true, 6), o(false, 7)))
        assertEquals(SessionChange.Committed(7), sessionChange(o(false, 7), o(false, 9)))
        assertNull(sessionChange(o(false, 9), o(false, 9)))
        assertNull(sessionChange(o(false, null), o(false, 9)))
    }

    // 止まったままの動きでは、それより新しく会話に届いた自動化の結果だけを通知する（マスター指摘 2026-12-13）
    @Test
    fun idleActivity_onlyNewAutomationResults() {
        val a = ChatMessage.Role.ASSISTANT
        assertTrue(isNewAutomationResult(msg("r", a, "今日の予定", timestamp = 10, automation = true), since = 5))
        assertFalse(isNewAutomationResult(msg("r", a, "今日の予定", timestamp = 5, automation = true), since = 5))
        assertFalse(isNewAutomationResult(msg("r", a, "普段の応答", timestamp = 10), since = 5))
        assertFalse(isNewAutomationResult(msg("r", a, "時刻なし", automation = true), since = 5))
    }

    @Test
    fun replyToNotify_lastAssistantAfterLastUser() {
        val u = ChatMessage.Role.USER
        val a = ChatMessage.Role.ASSISTANT
        assertEquals("a2", replyToNotify(listOf(msg("u1", u, "q"), msg("a1", a, "x"), msg("a2", a, "y")))?.id)
        assertNull(replyToNotify(listOf(msg("a1", a, "x"), msg("u1", u, "q"))))
        assertNull(replyToNotify(listOf(msg("u1", u, "q"), msg("a1", a, "boom", error = true))))
        assertEquals("a1", replyToNotify(listOf(msg("u1", u, "q"), msg("a1", a, image = true)))?.id)
    }

    @Test
    fun text_stripsMarkdownAndTrims() {
        val m = msg("a", ChatMessage.Role.ASSISTANT, "## Done\n- **built** the `app`\n[link](http://x)\n```kotlin\nval x = 1\n```")
        assertEquals("Done\nbuilt the app\nlink\nval x = 1", notificationText(m, "画像"))
        assertEquals("a b\n\nc", plainText("  a \t b  \r\n\n\n\n- c "))
        assertEquals("Done built the app link val x = 1", oneLine(notificationText(m, "画像")))
        assertEquals("a b c", oneLine("a b\n\nc"))
        assertEquals("画像", notificationText(msg("b", ChatMessage.Role.ASSISTANT, image = true), "画像"))
        val long = notificationText(msg("c", ChatMessage.Role.ASSISTANT, "あ".repeat(400)), "画像")
        assertEquals(301, long.length)
        assertTrue(long.endsWith("…"))
    }
}

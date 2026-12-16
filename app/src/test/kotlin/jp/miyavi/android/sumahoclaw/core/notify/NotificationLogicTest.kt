package jp.miyavi.android.sumahoclaw.core.notify

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
    fun runCompleted_onlyRunningToStopped() {
        assertTrue(isRunCompleted(true, false))
        assertFalse(isRunCompleted(null, false))
        assertFalse(isRunCompleted(false, false))
        assertFalse(isRunCompleted(true, true))
    }

    // 自動化は実行の終わりを全部受け、会話に結果が届いたものだけ通知する（マスター指定 2026-12-15）
    @Test
    fun automationRun_readsEveryFinishedRun() {
        val job = buildJsonObject {
            put("id", "j"); put("name", "朝の予定"); put("agentId", "oracle")
            put("state", buildJsonObject { put("lastRunAtMs", 7) })
        }
        val delivered = automationRun(buildJsonObject {
            put("action", "finished"); put("jobId", "j"); put("delivered", true); put("deliveryStatus", "delivered"); put("runAtMs", 100); put("job", job)
        })
        assertEquals(AutomationRun("j", "朝の予定", "oracle", 100, delivered = true), delivered)
        val silent = automationRun(buildJsonObject { put("action", "finished"); put("deliveryStatus", "not-delivered"); put("job", job) })
        assertEquals(AutomationRun("j", "朝の予定", "oracle", 7, delivered = false), silent)
        assertNull(automationRun(buildJsonObject { put("action", "started"); put("jobId", "j") }))
        assertNull(automationRun(buildJsonObject { put("action", "finished") }))
        assertTrue(showsAutomation(true, "agent:oracle:main"))
        assertFalse(showsAutomation(false, "agent:oracle:main"))
        assertFalse(showsAutomation(true, null))
    }

    @Test
    fun automationDestinationAndResult() {
        assertEquals("agent:o:main", automationDestination(buildJsonObject {
            put("owner", buildJsonObject { put("sessionKey", "agent:o:main") }); put("sessionKey", "agent:x:main")
        }))
        assertEquals("agent:x:main", automationDestination(buildJsonObject { put("sessionKey", "agent:x:main") }))
        assertNull(automationDestination(buildJsonObject { }))
        assertEquals("oracle", agentIdOfKey("agent:oracle:main"))
        assertNull(agentIdOfKey("global"))
        val a = ChatMessage.Role.ASSISTANT
        fun result(id: String, job: String, at: Long) = msg(id, a, "結果", timestamp = at, automation = true).copy(automationJobId = job)
        val messages = listOf(result("old", "j", 50), msg("u", ChatMessage.Role.USER, "q", timestamp = 120), result("new", "j", 150), result("other", "k", 160))
        assertEquals("new", automationResultFor(messages, "j", 100)?.id)
        assertNull(automationResultFor(listOf(result("old", "j", 50)), "j", 100))
        assertNull(automationResultFor(listOf(msg("r", a, "普段の応答", timestamp = 200)), "j", 100))
        assertNull(automationResultFor(messages, "z", 0))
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

package jp.miyavi.android.sumahoclaw.feature.chat

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.Parse
import jp.miyavi.android.sumahoclaw.core.gateway.Frames
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElapsedTest {
    private fun message(json: String, index: Int): ChatMessage = Parse.message(Frames.json.parseToJsonElement(json).jsonObject, index)!!

    private fun user(t: Long, i: Int) = message("""{"role":"user","content":"hi","timestamp":$t,"idempotencyKey":"u$i"}""", i)
    private fun reply(t: Long, run: String, i: Int) = message("""{"role":"assistant","content":"ok","timestamp":$t,"__openclaw":{"runId":"$run"}}""", i)
    private fun fromOtherSession(t: Long, i: Int) = message(
        """{"role":"assistant","content":"review please","timestamp":$t,"provenance":{"kind":"inter_session","sourceSessionKey":"agent:a:main"}}""",
        i,
    )

    @Test fun interSession_isNotAReply_andStartsTheNextOne() {
        val day = 86_400_000L
        val messages = listOf(user(0, 0), reply(5_000, "u0", 1), fromOtherSession(day, 2), reply(day + 76_000, "r1", 3))
        assertTrue(messages[2].interSession)
        // 依頼そのものには時間を出さない（前は前の利用者の発言から測って 1 日と出ていた）。返信は依頼から測る
        assertEquals(listOf(null, 5_000L, null, 76_000L), formatMessages(messages) { "" }.map { it.elapsedMs })
    }

    @Test fun automationResult_hasNoElapsed() {
        val result = message(
            """{"role":"assistant","content":"today","timestamp":90000,"openclawAutomation":{"kind":"cron","jobId":"j","runId":"cron:j:1"}}""",
            2,
        )
        assertTrue(result.automationResult)
        val messages = listOf(user(0, 0), reply(5_000, "u0", 1), result)
        assertEquals(listOf(null, 5_000L, null), formatMessages(messages) { "" }.map { it.elapsedMs })
    }
}

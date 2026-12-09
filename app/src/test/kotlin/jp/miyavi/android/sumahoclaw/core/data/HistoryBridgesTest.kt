package jp.miyavi.android.sumahoclaw.core.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 日次リセットをまたいで遡る目印（マスター指定 2026-12-09）。 */
class HistoryBridgesTest {
    private fun msg(id: String, t: Long, text: String = "hi", role: String = "assistant") =
        Parse.message(Json.parseToJsonElement("""{"role":"$role","content":"$text","timestamp":$t,"__openclaw":{"id":"$id"}}""").jsonObject, 0)!!
    private fun dailyReset(id: String, t: Long) =
        Parse.message(Json.parseToJsonElement("""{"role":"system","content":"Reset","timestamp":$t,"__openclaw":{"id":"$id","kind":"reset"}}""").jsonObject, 0)!!

    private val day1 = listOf(msg("a", 100), msg("b", 200), msg("c", 300), msg("carried", 400))

    @Test fun dailyReset_keepsLastUnseenMessageAsBridge() {
        val before = updateHistoryBridges(null, "s1", day1, tailHasOlder = true)
        // リセット後の窓: 引き継がれた行から始まり、それより前へはつながらない
        val after = updateHistoryBridges(before, "s1", listOf(msg("carried", 400), dailyReset("r", 500), msg("d", 600, role = "user")), tailHasOlder = false)!!
        assertEquals(listOf(BridgeAnchor("c", 300)), after.bridges)
        assertEquals(BridgeAnchor("c", 300), after.next(400))
        // 目印より前まで読めたら、その目印はもう使わない
        assertNull(after.next(300))
    }

    @Test fun windowStillConnected_addsNoBridge() {
        val before = updateHistoryBridges(null, "s1", day1, tailHasOlder = true)
        val after = updateHistoryBridges(before, "s1", day1.drop(1) + msg("e", 700), tailHasOlder = true)!!
        assertEquals(emptyList<BridgeAnchor>(), after.bridges)
    }

    @Test fun manualReset_dropsBridges() {
        val before = updateHistoryBridges(null, "s1", day1, tailHasOlder = true)
        val crossed = updateHistoryBridges(before, "s1", listOf(msg("d", 600)), tailHasOlder = false)!!
        assertEquals(1, crossed.bridges.size)
        val manual = updateHistoryBridges(crossed, "s1", listOf(msg("x", 800, "/reset", role = "user"), msg("y", 900)), tailHasOlder = false)!!
        assertEquals(emptyList<BridgeAnchor>(), manual.bridges)
    }

    @Test fun otherSessionId_dropsBridges() {
        val before = updateHistoryBridges(null, "s1", day1, tailHasOlder = true)
        val other = updateHistoryBridges(before, "s2", listOf(msg("d", 600)), tailHasOlder = false)!!
        assertEquals(emptyList<BridgeAnchor>(), other.bridges)
        assertEquals("s2", other.sessionId)
    }

    @Test fun severalDays_chainOlderBridges() {
        var b = updateHistoryBridges(null, "s1", listOf(msg("a", 100), msg("b", 200)), tailHasOlder = true)
        b = updateHistoryBridges(b, "s1", listOf(msg("c", 300)), tailHasOlder = false)
        b = updateHistoryBridges(b, "s1", listOf(msg("d", 400)), tailHasOlder = false)!!
        assertEquals(BridgeAnchor("c", 300), b.next(400))
        assertEquals(BridgeAnchor("b", 200), b.next(300))
    }
}

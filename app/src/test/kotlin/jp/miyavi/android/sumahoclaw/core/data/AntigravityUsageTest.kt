package jp.miyavi.android.sumahoclaw.core.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AntigravityUsageTest {
    // agy 1.5.21 の `agy -p /usage --output-format json` の実際の出力（説明文は短くした）
    private val json = """{"conversation_id":"","status":"SUCCESS","response":"…","duration_seconds":0,"num_turns":0,""" +
        """"command":{"name":"usage","data":{"groups":[""" +
        """{"name":"Gemini Models","buckets":[""" +
        """{"id":"gemini-weekly","window":"weekly","remaining_fraction":0.986356258392334,"reset_time":"2026-12-08T12:29:41Z"},""" +
        """{"id":"gemini-5h","window":"5h","remaining_fraction":0.9754249453544617,"reset_time":"2026-12-01T17:29:41Z"}]},""" +
        """{"name":"Claude and GPT models","buckets":[""" +
        """{"id":"3p-weekly","window":"weekly","remaining_fraction":1,"reset_time":"1970-01-01T00:00:00Z"},""" +
        """{"id":"3p-5h","window":"5h","remaining_fraction":1,"reset_time":"1970-01-01T00:00:00Z"}]}]}}}"""

    @Test fun readsGroupsAsUsedFractionsWithFiveHoursFirst() {
        val usage = parseAgyUsage(json)!!
        assertEquals("Antigravity", usage.name)
        assertEquals(ANTIGRAVITY_PROVIDER_IDS, usage.ids)
        assertEquals(listOf("5h", "weekly", "5h", "weekly"), usage.windows.map { it.label })
        assertEquals(listOf("Gemini", "Gemini", "Claude/GPT", "Claude/GPT"), usage.windows.map { it.group })
        assertEquals(0.0246f, usage.windows[0].usedFraction, 0.0001f)
        assertEquals(Instant.parse("2026-12-01T17:29:41Z").toEpochMilli(), usage.windows[0].resetAt)
    }

    @Test fun unusedWindowHasNoReset() {
        val unused = parseAgyUsage(json)!!.windows.last()
        assertEquals(0f, unused.usedFraction)
        assertNull(unused.resetAt)
    }

    @Test fun waitsForEndMarkerAndTreatsFailureAsEmpty() {
        val nonce = "n0nce"
        val start = "\u001e$nonce:start\u001e\r\n"
        assertNull(parseAgyUsageOutput(agyUsageCommand(nonce) + start + json, nonce))
        assertEquals(1, parseAgyUsageOutput("$start$json\r\n\u001e$nonce:end:0\u001e\r\n", nonce)!!.size)
        assertTrue(parseAgyUsageOutput("$start\r\n\u001e$nonce:end:127\u001e\r\n", nonce)!!.isEmpty())
        assertTrue(parseAgyUsageOutput("$start{\"status\":\"ERROR\"}\r\n\u001e$nonce:end:0\u001e\r\n", nonce)!!.isEmpty())
    }

    @Test fun missingCommandIsToldApartFromFailure() {
        val nonce = "n0nce"
        val start = "\u001e$nonce:start\u001e\r\n"
        fun result(body: String, code: Int) =
            "$start$body\r\n\u001e$nonce:end:$code\u001e\r\n".let { out -> cliUsageResult(out, nonce) { parseAgyUsageOutput(out, nonce) } }
        assertNull(cliUsageResult(start, nonce) { parseAgyUsageOutput(start, nonce) })
        assertEquals(CliUsageResult.Missing, result("", 127))
        assertEquals(CliUsageResult.Missing, result("", 126))
        assertEquals(CliUsageResult.Failed, result("", 1))
        assertEquals(CliUsageResult.Failed, result("{\"status\":\"ERROR\"}", 0))
        assertEquals("Antigravity", (result(json, 0) as CliUsageResult.Loaded).value.name)
    }

    @Test fun groupLabelFitsTheBand() {
        assertEquals("Gemini", agyGroupLabel("Gemini Models"))
        assertEquals("Claude/GPT", agyGroupLabel("Claude and GPT models"))
    }
}

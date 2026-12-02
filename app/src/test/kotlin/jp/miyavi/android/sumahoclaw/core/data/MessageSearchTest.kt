package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.feature.chat.message.searchHighlightRanges
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSearchTest {
    @Test
    fun parsesHits() {
        val root = Json.parseToJsonElement(
            """{"results":[{"sessionKey":"agent:a:main","sessionId":"s1","messageId":"m1","role":"user","timestamp":1795349852911,"snippet":"モデル、エフォート","score":7.3}],"truncated":true}""",
        ).jsonObject
        val result = MessageSearch.parse(root)
        assertEquals(1, result.hits.size)
        val hit = result.hits.single()
        assertEquals("m1", hit.messageId)
        assertEquals("s1", hit.sessionId)
        assertTrue(hit.fromUser)
        assertEquals(1795349852911L, hit.timestamp)
        assertTrue(result.truncated)
    }

    @Test
    fun highlightsEachTermWithoutOverlap() {
        val ranges = searchHighlightRanges("Effort スライダーの effort", "effort スライダー")
        assertEquals(listOf(0..5, 7..11, 14..19), ranges)
    }
}

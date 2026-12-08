package jp.miyavi.android.sumahoclaw.core.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** 会話のメッセージへのリアクション（`session.reactions.*`。マスター指定 2026-12-08）。 */
class ReactionsTest {
    @Test fun parse_keepsEmojiAndCount_dropsBroken() {
        val array = Json.parseToJsonElement(
            """[{"emoji":"✅","count":2,"identities":[{"id":"gateway-owner"}]},{"emoji":"","count":1},{"emoji":"👍","count":0},{"count":3}]""",
        ).jsonArray
        assertEquals(listOf(ReactionSummary("✅", 2)), Parse.reactions(array))
    }

    @Test fun localReaction_addsOnce_andRemoves() {
        val empty = emptyMap<String, List<ReactionSummary>>()
        val added = empty.withLocalReaction("m1", "✅", remove = false)
        assertEquals(mapOf("m1" to listOf(ReactionSummary("✅", 1))), added)
        // もう付いていれば増やさない
        assertEquals(added, added.withLocalReaction("m1", "✅", remove = false))
        // 外すと、その絵文字が無くなったメッセージは一覧から消える
        assertEquals(empty, added.withLocalReaction("m1", "✅", remove = true))
    }

    @Test fun withReactions_replacesAndClears() {
        val map = mapOf("m1" to listOf(ReactionSummary("✅", 1)), "m2" to listOf(ReactionSummary("✅", 1)))
        assertEquals(mapOf("m2" to listOf(ReactionSummary("✅", 1))), map.withReactions("m1", emptyList()))
        assertEquals(listOf(ReactionSummary("✅", 2)), map.withReactions("m1", listOf(ReactionSummary("✅", 2)))["m1"])
    }
}

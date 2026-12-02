package jp.miyavi.android.sumahoclaw.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MergeTailTest {
    private fun msg(id: String) = ChatMessage(id, ChatMessage.Role.USER, listOf(MessagePart.Text(id)), 0L, null, isError = false, truncated = false)
    private fun ids(list: List<ChatMessage>?) = list?.map { it.id }

    @Test
    fun keepsOlderUpToTheNewTailStart() {
        // 読み足した a b と、前の末尾 c d e。新しい末尾は d e f（窓が 1 つ進んだ）
        val current = listOf("a", "b", "c", "d", "e").map(::msg)
        val tail = listOf("d", "e", "f").map(::msg)
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), ids(mergeTail(current, tail)))
    }

    @Test
    fun skipsFallbackIdsWhenFindingTheJoint() {
        val current = listOf("a", "b", "c").map(::msg)
        val tail = listOf("i3-0", "b", "c", "d").map(::msg)
        assertEquals(listOf("a", "i3-0", "b", "c", "d"), ids(mergeTail(current, tail)))
    }

    @Test
    fun returnsNullWhenTheTailDoesNotConnect() {
        val current = listOf("a", "b").map(::msg)
        assertNull(mergeTail(current, listOf("x", "y").map(::msg)))
    }
}

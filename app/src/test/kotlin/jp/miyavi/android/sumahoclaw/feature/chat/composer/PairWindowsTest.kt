package jp.miyavi.android.sumahoclaw.feature.chat.composer

import jp.miyavi.android.sumahoclaw.core.data.UsageWindow
import org.junit.Assert.assertEquals
import org.junit.Test

class PairWindowsTest {
    @Test
    fun fiveHoursAndWeekBecomeOnePair() {
        val short = UsageWindow("5h", 0.2f, null)
        val long = UsageWindow("Week", 0.4f, null)
        val (pairs, singles) = pairWindows(listOf(short, long))
        assertEquals(listOf(short to long), pairs)
        assertEquals(emptyList<UsageWindow>(), singles)
    }

    @Test
    fun pairsPerGroupAndLeavesTheRest() {
        val g5 = UsageWindow("5h", 0.1f, null, "Gemini")
        val gw = UsageWindow("week", 0.2f, null, "Gemini")
        val c5 = UsageWindow("5h", 0.3f, null, "Claude/GPT")
        val day = UsageWindow("day", 0.5f, null)
        val (pairs, singles) = pairWindows(listOf(g5, c5, gw, day))
        assertEquals(listOf(g5 to gw), pairs)
        assertEquals(listOf(c5, day), singles)
    }
}

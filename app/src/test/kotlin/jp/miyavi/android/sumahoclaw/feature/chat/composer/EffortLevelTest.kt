package jp.miyavi.android.sumahoclaw.feature.chat.composer

import jp.miyavi.android.sumahoclaw.core.data.SettingChoice
import jp.miyavi.android.sumahoclaw.core.designsystem.EffortHeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EffortLevelTest {
    private val levels = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max").map { SettingChoice(it, it) }

    @Test
    fun offFillsNothingAndLowestFillsOne() {
        assertEquals(0, EffortLevel.of(levels, "off")!!.filled)
        assertEquals(1, EffortLevel.of(levels, "minimal")!!.filled)
        assertEquals(6, EffortLevel.of(levels, "max")!!.segments)
    }

    @Test
    fun lowIsOneSegmentWithoutOff() {
        val noOff = listOf("low", "medium", "high", "xhigh").map { SettingChoice(it, it) }
        val low = EffortLevel.of(noOff, "low")!!
        assertEquals(1, low.filled)
        assertEquals(4, low.segments)
    }

    @Test
    fun heatFollowsLevel() {
        assertEquals(EffortHeat.NORMAL, EffortLevel.of(levels, "medium")!!.heat)
        assertEquals(EffortHeat.WARM, EffortLevel.of(levels, "high")!!.heat)
        assertEquals(EffortHeat.HOT, EffortLevel.of(levels, "xhigh")!!.heat)
        assertEquals(EffortHeat.HOT, EffortLevel.of(levels, "max")!!.heat)
    }

    @Test
    fun unknownLevelIsHidden() {
        assertNull(EffortLevel.of(levels, "turbo"))
    }
}

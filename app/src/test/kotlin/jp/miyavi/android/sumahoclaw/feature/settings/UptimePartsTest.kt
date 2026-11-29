package jp.miyavi.android.sumahoclaw.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class UptimePartsTest {
    private fun ms(d: Long, h: Long, m: Long, s: Long = 0) = ((d * 24 + h) * 60 + m) * 60_000 + s * 1000

    @Test fun splitsDaysHoursMinutes() = assertEquals(Triple(2L, 14L, 13L), uptimeParts(ms(2, 14, 13, 59)))

    @Test fun underAnHour() = assertEquals(Triple(0L, 0L, 5L), uptimeParts(ms(0, 0, 5, 30)))

    @Test fun negativeIsZero() = assertEquals(Triple(0L, 0L, 0L), uptimeParts(-1))
}

package jp.miyavi.android.sumahoclaw.feature.automation

import jp.miyavi.android.sumahoclaw.core.data.isValidCron
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CronChoiceTest {
    @Test
    fun readsCommonShapes() {
        assertEquals(CronChoice(CronFrequency.DAILY, listOf(ClockTime(8, 0))), CronChoice.of("0 8 * * *"))
        assertEquals(CronFrequency.WEEKDAYS, CronChoice.of("30 7 * * 1-5").frequency)
        assertEquals(setOf(1, 3, 5), CronChoice.of("0 9 * * 1,3,5").days)
        assertEquals(setOf(20), CronChoice.of("0 8 20 * *").monthDays)
        assertEquals(CronFrequency.MONTHLY, CronChoice.of("0 8 20 * *").frequency)
        assertEquals(CronFrequency.HOURLY, CronChoice.of("15 * * * *").frequency)
        assertEquals(CronFrequency.CUSTOM, CronChoice.of("*/15 * * * *").frequency)
    }

    @Test
    fun buildsExpressions() {
        val c = CronChoice(CronFrequency.WEEKLY, listOf(ClockTime(22, 5)), days = setOf(5, 1))
        assertEquals("5 22 * * 1,5", c.toExpr())
        assertEquals("5 22 31 * *", c.copy(frequency = CronFrequency.MONTHLY, monthDays = setOf(31)).toExpr())
        assertEquals("45 * * * *", c.copy(frequency = CronFrequency.HOURLY, hourlyMinutes = setOf(45)).toExpr())
        assertEquals(null, c.copy(frequency = CronFrequency.CUSTOM).toExpr())
        // 複数（マスター指定 2026-12-09）
        assertEquals("0 8,14 * * *", CronChoice(CronFrequency.DAILY, listOf(ClockTime(14, 0), ClockTime(8, 0))).toExpr())
        assertEquals("0 10 15,30 * *", CronChoice(CronFrequency.MONTHLY, listOf(ClockTime(10, 0)), monthDays = setOf(30, 15)).toExpr())
        assertEquals("0,30 * * * *", c.copy(frequency = CronFrequency.HOURLY, hourlyMinutes = setOf(30, 0)).toExpr())
    }

    @Test
    fun timesMustBeMinuteByHour() {
        assertTrue(timesFit(listOf(ClockTime(8, 0), ClockTime(14, 0))))
        assertTrue(timesFit(listOf(ClockTime(8, 0), ClockTime(8, 30), ClockTime(14, 0), ClockTime(14, 30))))
        assertFalse(timesFit(listOf(ClockTime(8, 0), ClockTime(14, 30))))
    }

    @Test
    fun rejectsOutOfRangeNumbers() {
        // 2026-12-08: 日の 0 を送って Gateway に「day: -1」で断られていた
        assertFalse(isValidCron("0 8 0 * *"))
        assertFalse(isValidCron("60 8 * * *"))
        assertFalse(isValidCron("0 24 * * *"))
        assertFalse(isValidCron("0 8 * 13 *"))
        assertFalse(isValidCron("0 8 * * 8"))
        assertFalse(isValidCron("*/0 * * * *"))
        assertFalse(isValidCron("0 8 * *"))
    }

    @Test
    fun acceptsUsualForms() {
        listOf("0 8 * * *", "*/15 * * * *", "0 9-18/2 * * 1-5", "0 0 L * *", "0 8 * * MON-FRI", "0 0 1 JAN *", "30 0 8 * * *", "0 0 * * 5#2", "0 0 15W * *")
            .forEach { assertTrue(it, isValidCron(it)) }
    }
}

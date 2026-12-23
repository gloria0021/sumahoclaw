package jp.miyavi.android.sumahoclaw.feature.automation

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.CronSchedule

/** 時刻（時・分）。 */
data class ClockTime(val hour: Int, val minute: Int) : Comparable<ClockTime> {
    override fun compareTo(other: ClockTime): Int = compareValuesBy(this, other, ClockTime::hour, ClockTime::minute)
    override fun toString(): String = "%d:%02d".format(hour, minute)
}

/**
 * 予定を、人が読む形に分けたもの（文言は画面で当てる）。時刻・日・分は複数を持てる（「毎日 8:00・14:00」「毎月 15日・30日」。マスター指定 2026-12-09）。
 * cron は分と時の組み合わせ（掛け合わせ）で書くので、[times] はその掛け合わせ。
 */
sealed interface ScheduleSummary {
    data class Daily(val times: List<ClockTime>) : ScheduleSummary
    data class Weekdays(val times: List<ClockTime>) : ScheduleSummary
    /** [days] は 0 = 日曜 〜 6 = 土曜。 */
    data class Weekly(val days: List<Int>, val times: List<ClockTime>) : ScheduleSummary
    /** [days] は 1〜31。 */
    data class Monthly(val days: List<Int>, val times: List<ClockTime>) : ScheduleSummary
    data class Hourly(val minutes: List<Int>) : ScheduleSummary
    data class EveryMinutes(val minutes: Int) : ScheduleSummary
    data class EveryHours(val hours: Int, val minute: Int) : ScheduleSummary
    data class Raw(val expr: String) : ScheduleSummary
    data class Interval(val everyMs: Long) : ScheduleSummary
    data class Once(val atMs: Long?, val raw: String) : ScheduleSummary
    data class Other(val kind: String) : ScheduleSummary
}

/** よくある形の cron 式だけを言葉にする。それ以外は式のまま。 */
fun summarizeSchedule(schedule: CronSchedule): ScheduleSummary = when (schedule) {
    is CronSchedule.Every -> ScheduleSummary.Interval(schedule.everyMs)
    is CronSchedule.At -> ScheduleSummary.Once(parseInstant(schedule.at), schedule.at)
    is CronSchedule.Other -> ScheduleSummary.Other(schedule.kind)
    is CronSchedule.Cron -> summarizeCron(schedule.expr)
}

internal fun summarizeCron(expr: String): ScheduleSummary {
    val fields = expr.trim().split(Regex("\\s+"))
    val raw = ScheduleSummary.Raw(expr.trim())
    if (fields.size != 5) return raw
    val (min, hour, dom, mon, dow) = fields
    if (mon != "*") return raw
    val minutes = parseNumbers(min, 0..59)
    val hours = parseNumbers(hour, 0..23)
    val times = if (minutes != null && hours != null) hours.flatMap { h -> minutes.map { m -> ClockTime(h, m) } }.sorted() else null
    return when {
        times != null && dom == "*" && dow == "*" -> ScheduleSummary.Daily(times)
        times != null && dom == "*" -> {
            val days = parseDays(dow) ?: return raw
            if (days == listOf(1, 2, 3, 4, 5)) ScheduleSummary.Weekdays(times) else ScheduleSummary.Weekly(days, times)
        }
        times != null && dow == "*" -> parseNumbers(dom, 1..31)?.let { ScheduleSummary.Monthly(it, times) } ?: raw
        dom != "*" || dow != "*" -> raw
        minutes != null && hour == "*" -> ScheduleSummary.Hourly(minutes)
        min.startsWith("*/") && hour == "*" -> min.removePrefix("*/").toIntOrNull()?.takeIf { it > 0 }?.let(ScheduleSummary::EveryMinutes) ?: raw
        minutes?.size == 1 && hour.startsWith("*/") -> hour.removePrefix("*/").toIntOrNull()?.takeIf { it > 0 }?.let { ScheduleSummary.EveryHours(it, minutes.single()) } ?: raw
        else -> raw
    }
}

/** 数の並び（`8`・`8,14`）を、範囲の中の数の並びにする（重なりを除いて昇順）。範囲・間隔の書き方は読まない。 */
private fun parseNumbers(field: String, range: IntRange): List<Int>? {
    val values = field.split(',').map { it.toIntOrNull()?.takeIf { n -> n in range } ?: return null }
    return values.distinct().sorted()
}

/** 曜日の指定（`1,3,5`・`1-5`・`MON`）を 0〜6 の並びにする。7 は日曜。 */
internal fun parseDays(field: String): List<Int>? {
    val names = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
    fun day(token: String): Int? = token.toIntOrNull()?.takeIf { it in 0..7 }?.let { it % 7 }
        ?: names.indexOf(token.uppercase()).takeIf { it >= 0 }
    val days = sortedSetOf<Int>()
    for (part in field.split(',')) {
        val range = part.split('-')
        when (range.size) {
            1 -> days += day(range[0]) ?: return null
            2 -> {
                val from = day(range[0]) ?: return null
                val to = range[1].let { if (it == "7") 7 else day(it) } ?: return null
                if (to < from) return null
                (from..to).forEach { days += it % 7 }
            }
            else -> return null
        }
    }
    return days.toList()
}

private fun parseInstant(text: String): Long? = runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
    ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
    ?: runCatching { ZonedDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()

@Composable
fun scheduleText(schedule: CronSchedule): String {
    val separator = stringResource(R.string.schedule_day_separator)
    val times = { list: List<ClockTime> -> list.joinToString(separator) }
    return when (val s = summarizeSchedule(schedule)) {
        is ScheduleSummary.Daily -> stringResource(R.string.schedule_daily, times(s.times))
        is ScheduleSummary.Weekdays -> stringResource(R.string.schedule_weekdays, times(s.times))
        is ScheduleSummary.Weekly -> {
            val names = stringArrayResourceCompat()
            stringResource(R.string.schedule_weekly, s.days.joinToString(separator) { names[it] }, times(s.times))
        }
        is ScheduleSummary.Monthly -> {
            val day = stringResource(R.string.schedule_month_day)
            stringResource(R.string.schedule_monthly, s.days.joinToString(separator) { day.format(it) }, times(s.times))
        }
        is ScheduleSummary.Hourly -> {
            val minute = stringResource(R.string.schedule_hourly_minute)
            stringResource(R.string.schedule_hourly, s.minutes.joinToString(separator) { minute.format(it) })
        }
        is ScheduleSummary.EveryMinutes -> stringResource(R.string.schedule_every_minutes, s.minutes)
        is ScheduleSummary.EveryHours -> stringResource(R.string.schedule_every_hours, s.hours)
        is ScheduleSummary.Raw -> stringResource(R.string.schedule_cron, s.expr)
        is ScheduleSummary.Interval -> intervalText(s.everyMs)
        is ScheduleSummary.Once -> stringResource(
            R.string.schedule_once,
            s.atMs?.let { absoluteTime(androidx.compose.ui.platform.LocalContext.current, it) } ?: s.raw,
        )
        is ScheduleSummary.Other -> stringResource(R.string.schedule_other, s.kind)
    }
}

@Composable
private fun intervalText(everyMs: Long): String = when {
    everyMs % DAY_MS == 0L -> stringResource(R.string.schedule_every_days, (everyMs / DAY_MS).toInt())
    everyMs % HOUR_MS == 0L -> stringResource(R.string.schedule_every_hours, (everyMs / HOUR_MS).toInt())
    else -> stringResource(R.string.schedule_every_minutes, (everyMs / MINUTE_MS).toInt().coerceAtLeast(1))
}

@Composable
private fun stringArrayResourceCompat(): Array<String> =
    androidx.compose.ui.platform.LocalContext.current.resources.getStringArray(R.array.schedule_day_names)

/** 「11 時間後」「13 時間前」。 */
fun relativeTime(ms: Long, now: Long = System.currentTimeMillis()): String =
    DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

/** 「11月23日 0:00」。 */
fun absoluteTime(context: Context, ms: Long): String =
    DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

@Composable
fun durationText(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> stringResource(R.string.duration_seconds, seconds.toInt().coerceAtLeast(if (ms > 0) 1 else 0))
        seconds < 3600 -> stringResource(R.string.duration_minutes, (seconds / 60).toInt(), (seconds % 60).toInt())
        else -> stringResource(R.string.duration_hours, (seconds / 3600).toInt(), ((seconds % 3600) / 60).toInt())
    }
}

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 86_400_000L

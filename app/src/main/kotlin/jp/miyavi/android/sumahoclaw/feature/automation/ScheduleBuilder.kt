package jp.miyavi.android.sumahoclaw.feature.automation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing

/*
 * cron 式を、人が選んで組み立てる部分（マスター指定 2026-12-08）。頻度をチップで選び、時刻は時計の Picker、
 * 曜日と日はボタンで選ぶ。組み立てた式は下の式の欄にそのまま入り、式の欄を直接書き換えれば、こちらも読み直す。
 * 選んで表せない式（「15 分ごと」など）は「カスタム」として、式の欄だけで書く。
 */

/** 頻度。 */
internal enum class CronFrequency { DAILY, WEEKDAYS, WEEKLY, MONTHLY, HOURLY, CUSTOM }

/** 選んで組み立てる cron（[days] は 0 = 日曜 〜 6 = 土曜、[monthDay] は 1〜31）。 */
internal data class CronChoice(
    val frequency: CronFrequency,
    val hour: Int,
    val minute: Int,
    val days: Set<Int> = setOf(1),
    val monthDay: Int = 1,
) {
    /** 式（カスタムは null。式の欄の文字を使う）。 */
    fun toExpr(): String? = when (frequency) {
        CronFrequency.DAILY -> "$minute $hour * * *"
        CronFrequency.WEEKDAYS -> "$minute $hour * * 1-5"
        CronFrequency.WEEKLY -> "$minute $hour * * ${days.sorted().joinToString(",")}"
        CronFrequency.MONTHLY -> "$minute $hour $monthDay * *"
        CronFrequency.HOURLY -> "$minute * * * *"
        CronFrequency.CUSTOM -> null
    }

    /** 頻度を変える（時刻・曜日・日は引き継ぐ）。 */
    fun withFrequency(next: CronFrequency): CronChoice = copy(frequency = next)

    companion object {
        /** 式から読む。選んで表せない形はカスタム（時刻は読める所だけ引き継ぐ）。 */
        fun of(expr: String): CronChoice {
            val fields = expr.trim().split(Regex("\\s+"))
            val minute = fields.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0
            val hour = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..23 } ?: DEFAULT_HOUR
            return when (val s = summarizeCron(expr)) {
                is ScheduleSummary.Daily -> CronChoice(CronFrequency.DAILY, s.hour, s.minute)
                is ScheduleSummary.Weekdays -> CronChoice(CronFrequency.WEEKDAYS, s.hour, s.minute, days = (1..5).toSet())
                is ScheduleSummary.Weekly -> CronChoice(CronFrequency.WEEKLY, s.hour, s.minute, days = s.days.toSet())
                is ScheduleSummary.Monthly -> CronChoice(CronFrequency.MONTHLY, s.hour, s.minute, monthDay = s.day)
                is ScheduleSummary.Hourly -> CronChoice(CronFrequency.HOURLY, hour, s.minute)
                else -> CronChoice(CronFrequency.CUSTOM, hour, minute)
            }
        }
    }
}

private const val DEFAULT_HOUR = 9
private const val WEEK_DAYS = 7
private const val MONTH_DAYS = 31
private val HOURLY_MINUTES = listOf(0, 15, 30, 45)

/**
 * 頻度・時刻・曜日・日を選んで cron 式を組み立てる。[expr] が今の式、[onExpr] で組み立てた式を返す。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun CronChooser(expr: String, onExpr: (String) -> Unit, modifier: Modifier = Modifier) {
    // 式から毎回読む（式の欄を直接書き換えても追従する）。カスタムを選んだあとは、ほかの頻度を選ぶまでカスタムのまま
    var customPicked by rememberSaveable { mutableStateOf(false) }
    val parsed = remember(expr) { CronChoice.of(expr) }
    val choice = if (customPicked) parsed.withFrequency(CronFrequency.CUSTOM) else parsed
    fun pick(next: CronChoice) {
        customPicked = next.frequency == CronFrequency.CUSTOM
        next.toExpr()?.let(onExpr)
    }
    var pickingTime by rememberSaveable { mutableStateOf(false) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            CronFrequency.entries.forEach { f ->
                FilterChip(
                    selected = choice.frequency == f,
                    onClick = {
                        // 平日は月〜金。毎週へ移るときは、平日のままだと平日と読み直されるので月曜から始める
                        val base = when {
                            f == CronFrequency.WEEKDAYS -> choice.copy(days = (1..5).toSet())
                            f == CronFrequency.WEEKLY && choice.frequency != CronFrequency.WEEKLY -> choice.copy(days = setOf(1))
                            else -> choice
                        }
                        pick(base.withFrequency(f))
                    },
                    label = { Text(stringResource(f.label()), maxLines = 1) },
                )
            }
        }
        when (choice.frequency) {
            CronFrequency.WEEKLY -> WeekdayPicker(choice.days) { days -> pick(choice.copy(days = days)) }
            CronFrequency.MONTHLY -> MonthDayPicker(choice.monthDay) { day -> pick(choice.copy(monthDay = day)) }
            else -> Unit
        }
        when (choice.frequency) {
            CronFrequency.HOURLY -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.cron_pick_minute_label),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                HOURLY_MINUTES.forEach { m ->
                    FilterChip(
                        selected = choice.minute == m,
                        onClick = { pick(choice.copy(minute = m)) },
                        label = { Text(stringResource(R.string.cron_pick_minute_value, m)) },
                    )
                }
            }
            CronFrequency.CUSTOM -> Unit
            else -> {
                val time = remember(choice.hour, choice.minute) {
                    LocalTime.of(choice.hour, choice.minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                }
                val cd = stringResource(R.string.cron_pick_time_cd, time)
                FilledTonalButton(onClick = { pickingTime = true }, modifier = Modifier.semantics { contentDescription = cd }) {
                    Icon(painterResource(R.drawable.ic_huge_clock), contentDescription = null, modifier = Modifier.size(Spacing.l + Spacing.xs / 2))
                    Text(time, modifier = Modifier.padding(start = Spacing.s))
                }
            }
        }
    }

    if (pickingTime) {
        val state = rememberTimePickerState(initialHour = choice.hour, initialMinute = choice.minute, is24Hour = true)
        TimePickerDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text(stringResource(R.string.cron_pick_time_title)) },
            confirmButton = {
                TextButton(onClick = {
                    pickingTime = false
                    pick(choice.copy(hour = state.hour, minute = state.minute))
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) { TimePicker(state) }
    }
}

private fun CronFrequency.label(): Int = when (this) {
    CronFrequency.DAILY -> R.string.preset_daily
    CronFrequency.WEEKDAYS -> R.string.preset_weekdays
    CronFrequency.WEEKLY -> R.string.cron_pick_weekly
    CronFrequency.MONTHLY -> R.string.cron_pick_monthly
    CronFrequency.HOURLY -> R.string.preset_hourly
    CronFrequency.CUSTOM -> R.string.cron_pick_custom
}

/** 曜日（日〜土）。最後の 1 つは外せない。 */
@Composable
private fun WeekdayPicker(selected: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val names = remember(Locale.getDefault()) {
        (0 until WEEK_DAYS).map { d -> DayOfWeek.of(if (d == 0) 7 else d).getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        names.forEachIndexed { d, name ->
            val on = d in selected
            FilledIconToggleButton(
                checked = on,
                onCheckedChange = { checked ->
                    val next = if (checked) selected + d else selected - d
                    if (next.isNotEmpty()) onChange(next)
                },
            ) { Text(name, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** 日（1〜31）。カレンダーと同じ 7 列で並べる。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthDayPicker(selected: Int, onChange: (Int) -> Unit) {
    FlowRow(
        maxItemsInEachRow = WEEK_DAYS,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        (1..MONTH_DAYS).forEach { day ->
            FilledIconToggleButton(checked = day == selected, onCheckedChange = { if (it) onChange(day) }) {
                Text(day.toString(), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (selected > 28) {
        Text(
            stringResource(R.string.cron_pick_month_day_short_months),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

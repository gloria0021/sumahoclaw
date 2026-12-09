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

/**
 * 選んで組み立てる cron（[days] は 0 = 日曜 〜 6 = 土曜、[monthDays] は 1〜31、[hourlyMinutes] は毎時の分）。
 * 時刻・曜日・日・分はどれも複数を選べる（「毎日 8:00・14:00」「毎月 15日・30日」。マスター指定 2026-12-09）。
 * cron は分と時を掛け合わせて書くので、時刻は「分の並び × 時の並び」で表せる組み合わせだけ（[timesFit]）。
 */
internal data class CronChoice(
    val frequency: CronFrequency,
    val times: List<ClockTime> = listOf(ClockTime(DEFAULT_HOUR, 0)),
    val days: Set<Int> = setOf(1),
    val monthDays: Set<Int> = setOf(1),
    val hourlyMinutes: Set<Int> = setOf(0),
) {
    /** 式（カスタムは null。式の欄の文字を使う）。 */
    fun toExpr(): String? {
        val minutes = times.map { it.minute }.distinct().sorted().joinToString(",")
        val hours = times.map { it.hour }.distinct().sorted().joinToString(",")
        return when (frequency) {
            CronFrequency.DAILY -> "$minutes $hours * * *"
            CronFrequency.WEEKDAYS -> "$minutes $hours * * 1-5"
            CronFrequency.WEEKLY -> "$minutes $hours * * ${days.sorted().joinToString(",")}"
            CronFrequency.MONTHLY -> "$minutes $hours ${monthDays.sorted().joinToString(",")} * *"
            CronFrequency.HOURLY -> "${hourlyMinutes.sorted().joinToString(",")} * * * *"
            CronFrequency.CUSTOM -> null
        }
    }

    /** 頻度を変える（時刻・曜日・日は引き継ぐ）。 */
    fun withFrequency(next: CronFrequency): CronChoice = copy(frequency = next)

    companion object {
        /** 式から読む。選んで表せない形はカスタム（時刻は読める所だけ引き継ぐ）。 */
        fun of(expr: String): CronChoice {
            val fields = expr.trim().split(Regex("\\s+"))
            val minute = fields.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0
            val hour = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..23 } ?: DEFAULT_HOUR
            val fallback = listOf(ClockTime(hour, minute))
            return when (val s = summarizeCron(expr)) {
                is ScheduleSummary.Daily -> CronChoice(CronFrequency.DAILY, s.times)
                is ScheduleSummary.Weekdays -> CronChoice(CronFrequency.WEEKDAYS, s.times, days = (1..5).toSet())
                is ScheduleSummary.Weekly -> CronChoice(CronFrequency.WEEKLY, s.times, days = s.days.toSet())
                is ScheduleSummary.Monthly -> CronChoice(CronFrequency.MONTHLY, s.times, monthDays = s.days.toSet())
                is ScheduleSummary.Hourly -> CronChoice(CronFrequency.HOURLY, hourlyMinutes = s.minutes.toSet())
                else -> CronChoice(CronFrequency.CUSTOM, fallback)
            }
        }
    }
}

/** この時刻の組を 1 つの cron 式で表せるか（分の並び × 時の並び と同じになるか）。 */
internal fun timesFit(times: Collection<ClockTime>): Boolean {
    val set = times.toSet()
    val minutes = set.map { it.minute }.toSet()
    val hours = set.map { it.hour }.toSet()
    return set.isNotEmpty() && set.size == minutes.size * hours.size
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
    // 編集中の時刻（null は閉じている）と、表せない組を選んだ知らせ
    var editing by remember { mutableStateOf<TimeEdit?>(null) }
    var unfit by rememberSaveable(expr) { mutableStateOf(false) }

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
            CronFrequency.MONTHLY -> MonthDayPicker(choice.monthDays) { days -> pick(choice.copy(monthDays = days)) }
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
                // 毎時の分も複数選べる（最後の 1 つは外せない）
                HOURLY_MINUTES.forEach { m ->
                    val on = m in choice.hourlyMinutes
                    FilterChip(
                        selected = on,
                        onClick = {
                            val next = if (on) choice.hourlyMinutes - m else choice.hourlyMinutes + m
                            if (next.isNotEmpty()) pick(choice.copy(hourlyMinutes = next))
                        },
                        label = { Text(stringResource(R.string.cron_pick_minute_value, m)) },
                    )
                }
            }
            CronFrequency.CUSTOM -> Unit
            else -> TimesPicker(
                times = choice.times,
                onEdit = { editing = it },
                onAdd = { editing = TimeEdit.NEW },
                unfit = unfit,
            )
        }
    }

    // 時刻を選ぶ: 足す（[TimeEdit.NEW]）か、押した時刻を変える・消す
    val target = editing
    if (target != null) {
        val start = choice.times.getOrNull(target.index) ?: choice.times.lastOrNull() ?: ClockTime(DEFAULT_HOUR, 0)
        val state = rememberTimePickerState(initialHour = start.hour, initialMinute = start.minute, is24Hour = true)
        fun apply(next: List<ClockTime>) {
            val sorted = next.distinct().sorted()
            if (timesFit(sorted)) {
                unfit = false
                pick(choice.copy(times = sorted))
            } else {
                // 分と時の掛け合わせで書けない組（8:00 と 14:30 など）は選べない
                unfit = true
            }
            editing = null
        }
        TimePickerDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(if (target == TimeEdit.NEW) R.string.cron_pick_time_add_title else R.string.cron_pick_time_title)) },
            confirmButton = {
                TextButton(onClick = {
                    val picked = ClockTime(state.hour, state.minute)
                    apply(if (target == TimeEdit.NEW) choice.times + picked else choice.times.mapIndexed { i, t -> if (i == target.index) picked else t })
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                Row {
                    if (target != TimeEdit.NEW && choice.times.size > 1) {
                        TextButton(onClick = { apply(choice.times.filterIndexed { i, _ -> i != target.index }) }) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                    TextButton(onClick = { editing = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        ) { TimePicker(state) }
    }
}

/** 時刻の編集の対象（[index] 番目の時刻。[NEW] は足す）。 */
@androidx.compose.runtime.Immutable
private data class TimeEdit(val index: Int) {
    companion object { val NEW = TimeEdit(-1) }
}

/** 選んだ時刻の並び。押すとその時刻を変える・消す。最後に「時刻を追加」。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimesPicker(times: List<ClockTime>, onEdit: (TimeEdit) -> Unit, onAdd: () -> Unit, unfit: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            times.forEachIndexed { i, t ->
                val label = remember(t) { LocalTime.of(t.hour, t.minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) }
                val cd = stringResource(R.string.cron_pick_time_cd, label)
                FilledTonalButton(onClick = { onEdit(TimeEdit(i)) }, modifier = Modifier.semantics { contentDescription = cd }) {
                    Icon(painterResource(R.drawable.ic_huge_clock), contentDescription = null, modifier = Modifier.size(Spacing.l + Spacing.xs / 2))
                    Text(label, modifier = Modifier.padding(start = Spacing.s))
                }
            }
            TextButton(onClick = onAdd) {
                Icon(painterResource(R.drawable.ic_huge_plus), contentDescription = null, modifier = Modifier.size(Spacing.l + Spacing.xs / 2))
                Text(stringResource(R.string.cron_pick_time_add), modifier = Modifier.padding(start = Spacing.s))
            }
        }
        if (unfit) {
            Text(
                stringResource(R.string.cron_pick_time_unfit),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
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
    // 言語はアプリの設定から読む（切り替えに追従する）
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: Locale.ROOT
    val names = remember(locale) {
        (0 until WEEK_DAYS).map { d -> DayOfWeek.of(if (d == 0) 7 else d).getDisplayName(TextStyle.SHORT, locale) }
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

/** 日（1〜31）。カレンダーと同じ 7 列で並べ、複数を選べる（最後の 1 つは外せない）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthDayPicker(selected: Set<Int>, onChange: (Set<Int>) -> Unit) {
    FlowRow(
        maxItemsInEachRow = WEEK_DAYS,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        (1..MONTH_DAYS).forEach { day ->
            FilledIconToggleButton(
                checked = day in selected,
                onCheckedChange = { checked ->
                    val next = if (checked) selected + day else selected - day
                    if (next.isNotEmpty()) onChange(next)
                },
            ) {
                Text(day.toString(), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (selected.any { it > 28 }) {
        Text(
            stringResource(R.string.cron_pick_month_day_short_months),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

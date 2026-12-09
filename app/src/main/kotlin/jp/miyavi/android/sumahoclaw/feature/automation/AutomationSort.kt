package jp.miyavi.android.sumahoclaw.feature.automation

import jp.miyavi.android.sumahoclaw.core.data.Automation
import jp.miyavi.android.sumahoclaw.core.data.CronSchedule
import jp.miyavi.android.sumahoclaw.core.data.lastActivityAtMs
import jp.miyavi.android.sumahoclaw.core.settings.AutomationOrder

/*
 * 自動化の一覧の並び替え（マスター指定 2026-12-08）。
 * - カテゴリ: どれくらいの頻度で動くかで分ける（毎日・毎週・毎月・その他・無効。マスター指定 2026-12-09。切り替えは無く、いつも分ける）
 * - 並び順: 実行順（次の実行が近い順。次の予定が無いものは後ろに、最後に動いた・変わった新しい順）/ カスタム（手で並べた順に固定）
 * 並び順はアプリ全体で 1 つ、カスタムの並びはエージェントごとに覚える。
 */

/** 一覧のまとまり（見出しの順）。 */
enum class AutomationCadence { DAILY, WEEKLY, MONTHLY, OTHER, DISABLED }

data class AutomationSection(val cadence: AutomationCadence, val jobs: List<Automation>)

/** 並び替えの設定に従って並べ、頻度のまとまりに分ける（空のまとまりは出さない）。 */
fun arrangeAutomations(jobs: List<Automation>, order: AutomationOrder, customIds: List<String>): List<AutomationSection> {
    val sorted = when (order) {
        AutomationOrder.RUN -> jobs.sortedWith(runOrder)
        AutomationOrder.CUSTOM -> {
            // 手で並べた順。まだ並べていない（新しく増えた）ものは、その後ろに実行順で続ける
            val rank = customIds.withIndex().associate { (i, id) -> id to i }
            val (known, fresh) = jobs.partition { it.id in rank }
            known.sortedBy { rank.getValue(it.id) } + fresh.sortedWith(runOrder)
        }
    }
    val byCadence = sorted.groupBy(::cadenceOf)
    return AutomationCadence.entries.mapNotNull { cadence -> byCadence[cadence]?.let { AutomationSection(cadence, it) } }
}

/**
 * どのまとまりに入るか。表示の言い方（毎日・1時間ごと・平日）ではなく、1 週間に動く回数で決める:
 * 5 回以上は毎日（1時間ごと・平日も入る）、1 回以上は毎週（48時間ごとなど）、31 日に 1 回以上は毎月、それより少ない・繰り返さない・読めない式はその他。
 */
fun cadenceOf(job: Automation): AutomationCadence {
    if (!job.enabled) return AutomationCadence.DISABLED
    val perWeek = runsPerWeek(job.schedule) ?: return AutomationCadence.OTHER
    return when {
        perWeek >= DAILY_RUNS_PER_WEEK -> AutomationCadence.DAILY
        perWeek >= 1.0 - EPSILON -> AutomationCadence.WEEKLY
        perWeek >= MONTHLY_RUNS_PER_WEEK - EPSILON -> AutomationCadence.MONTHLY
        else -> AutomationCadence.OTHER
    }
}

/** 1 週間に動くおよその回数。数えられない（1 回きり・きっかけで動く・読めない式）なら null。 */
internal fun runsPerWeek(schedule: CronSchedule): Double? = when (val s = summarizeSchedule(schedule)) {
    is ScheduleSummary.Daily -> 7.0 * s.times.size
    is ScheduleSummary.Weekdays -> 5.0 * s.times.size
    is ScheduleSummary.Weekly -> s.days.size.toDouble() * s.times.size
    is ScheduleSummary.Monthly -> s.days.size * s.times.size * WEEKS_PER_MONTH_INVERSE
    is ScheduleSummary.Hourly -> HOURS_PER_WEEK * s.minutes.size
    is ScheduleSummary.EveryMinutes -> MINUTES_PER_WEEK / s.minutes
    is ScheduleSummary.EveryHours -> HOURS_PER_WEEK / s.hours
    is ScheduleSummary.Interval -> if (s.everyMs > 0) WEEK_MS / s.everyMs else null
    is ScheduleSummary.Raw, is ScheduleSummary.Once, is ScheduleSummary.Other -> null
}

private const val DAILY_RUNS_PER_WEEK = 5.0
/** 31 日に 1 回。 */
private const val MONTHLY_RUNS_PER_WEEK = 7.0 / 31.0
/** 1 か月を 52 / 12 週とみる。 */
private const val WEEKS_PER_MONTH_INVERSE = 12.0 / 52.0
private const val HOURS_PER_WEEK = 168.0
private const val MINUTES_PER_WEEK = 10_080.0
private const val WEEK_MS = 604_800_000.0
private const val EPSILON = 1e-9

/** 実行順: 次の実行が近い順。次の予定が無い（無効・1 回きりで済んだ）ものは後ろに、最後に動いた・変わった新しい順、同じなら名前順。 */
private val runOrder: Comparator<Automation> =
    compareBy<Automation, Long?>(nullsLast()) { job -> job.nextRunAtMs.takeIf { job.enabled } }
        .thenByDescending { it.lastActivityAtMs ?: Long.MIN_VALUE }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

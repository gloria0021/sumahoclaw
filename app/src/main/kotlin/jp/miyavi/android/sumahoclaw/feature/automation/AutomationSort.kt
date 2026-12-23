package jp.miyavi.android.sumahoclaw.feature.automation

import jp.miyavi.android.sumahoclaw.core.data.Automation
import jp.miyavi.android.sumahoclaw.core.data.CronSchedule
import jp.miyavi.android.sumahoclaw.core.data.lastActivityAtMs
import jp.miyavi.android.sumahoclaw.core.settings.AutomationOrder

/*
 * 自動化の一覧の並び替え（マスター指定 2026-12-08）。
 * - カテゴリ: どれくらいの頻度で動くかで分ける（毎時・毎日・毎週・毎月・その他・無効。マスター指定 2026-12-09・23。切り替えは無く、いつも分ける）
 * - 並び順: 実行順（次の実行が近い順。次の予定が無いものは後ろに、最後に動いた・変わった新しい順）/ カスタム（手で並べた順に固定）
 * 並び順はアプリ全体で 1 つ、カスタムの並びはエージェントごとに覚える。
 */

/** 一覧のまとまり（見出しの順）。 */
enum class AutomationCadence { HOURLY, DAILY, WEEKLY, MONTHLY, OTHER, DISABLED }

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
 * どのまとまりに入るか。表示の言い方（毎日・1時間ごと・平日）ではなく、動く日が週に何日あるかと、その日に何回動くかで決める:
 * 週 5 日以上なら、1 日 2 回以上は毎時（1時間ごと・6時間ごと・毎日 8:00・14:00）、1 日 1 回は毎日（24時間ごと・平日も）。
 * 週 1 日以上は毎週（48時間ごと・月曜の 8:00・14:00 など）、31 日に 1 日以上は毎月、それより少ない・繰り返さない・読めない式はその他。
 * （毎時はマスター指定 2026-12-23。以前は 1 週間に動く回数だけで分け、1時間ごとも毎日に入れていた）
 */
fun cadenceOf(job: Automation): AutomationCadence {
    if (!job.enabled) return AutomationCadence.DISABLED
    val rhythm = rhythmOf(job.schedule) ?: return AutomationCadence.OTHER
    return when {
        rhythm.daysPerWeek >= DAILY_DAYS_PER_WEEK ->
            if (rhythm.runsPerDay >= HOURLY_RUNS_PER_DAY) AutomationCadence.HOURLY else AutomationCadence.DAILY
        rhythm.daysPerWeek >= 1.0 - EPSILON -> AutomationCadence.WEEKLY
        rhythm.daysPerWeek >= MONTHLY_DAYS_PER_WEEK - EPSILON -> AutomationCadence.MONTHLY
        else -> AutomationCadence.OTHER
    }
}

/** 動く日が週におよそ何日あるかと、動く日に何回動くか。 */
private data class Rhythm(val daysPerWeek: Double, val runsPerDay: Double)

/** 数えられない（1 回きり・きっかけで動く・読めない式）なら null。 */
private fun rhythmOf(schedule: CronSchedule): Rhythm? = when (schedule) {
    is CronSchedule.Every -> when {
        schedule.everyMs <= 0 -> null
        schedule.everyMs <= DAY_MS -> Rhythm(7.0, DAY_MS / schedule.everyMs)
        else -> Rhythm(7.0 * DAY_MS / schedule.everyMs, 1.0)
    }
    is CronSchedule.Cron -> rhythmOfCron(schedule.expr)
    is CronSchedule.At, is CronSchedule.Other -> null
}

/** 言葉にできず式のまま出すもの（9〜18 時の毎時など）も数える。月を絞った式と、日と曜日の両方を絞った式は数えない。 */
private fun rhythmOfCron(expr: String): Rhythm? {
    val fields = expr.trim().split(Regex("\\s+"))
    if (fields.size != 5) return null
    val (min, hour, dom, mon, dow) = fields
    if (mon != "*") return null
    val runsPerDay = (countOf(min, 0..59) ?: return null) * (countOf(hour, 0..23) ?: return null)
    val daysPerWeek = when {
        dom == "*" && dow == "*" -> 7.0
        dom == "*" -> parseDays(dow)?.size?.toDouble()
        dow == "*" -> countOf(dom, 1..31)?.let { it * MONTHS_PER_WEEK }
        else -> null
    } ?: return null
    return Rhythm(daysPerWeek, runsPerDay.toDouble())
}

/** cron の 1 つの欄が指す値の数。並び（8,14）・範囲（9-18）・間隔（9-18/2、`*` に /15）を読み、読めなければ null。 */
private fun countOf(field: String, range: IntRange): Int? {
    val values = mutableSetOf<Int>()
    for (part in field.split(',')) {
        val pieces = part.split('/')
        if (pieces.size > 2) return null
        val step = if (pieces.size == 2) pieces[1].toIntOrNull()?.takeIf { it > 0 } ?: return null else 1
        val span = if (pieces[0] == "*") {
            range
        } else {
            val ends = pieces[0].split('-').map { end -> end.toIntOrNull()?.takeIf { it in range } ?: return null }
            when {
                ends.size == 2 -> ends[0]..ends[1]
                ends.size == 1 && pieces.size == 1 -> ends[0]..ends[0]
                else -> return null
            }
        }
        if (span.isEmpty()) return null
        values += span step step
    }
    return values.size
}

private const val DAILY_DAYS_PER_WEEK = 5.0
private const val HOURLY_RUNS_PER_DAY = 2.0
/** 31 日に 1 日。 */
private const val MONTHLY_DAYS_PER_WEEK = 7.0 / 31.0
/** 1 か月を 52 / 12 週とみる。 */
private const val MONTHS_PER_WEEK = 12.0 / 52.0
private const val DAY_MS = 86_400_000.0
private const val EPSILON = 1e-9

/** 実行順: 次の実行が近い順。次の予定が無い（無効・1 回きりで済んだ）ものは後ろに、最後に動いた・変わった新しい順、同じなら名前順。 */
private val runOrder: Comparator<Automation> =
    compareBy<Automation, Long?>(nullsLast()) { job -> job.nextRunAtMs.takeIf { job.enabled } }
        .thenByDescending { it.lastActivityAtMs ?: Long.MIN_VALUE }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

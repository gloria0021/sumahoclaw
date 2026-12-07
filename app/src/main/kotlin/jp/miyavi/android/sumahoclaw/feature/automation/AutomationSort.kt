package jp.miyavi.android.sumahoclaw.feature.automation

import jp.miyavi.android.sumahoclaw.core.data.Automation
import jp.miyavi.android.sumahoclaw.core.data.lastActivityAtMs
import jp.miyavi.android.sumahoclaw.core.settings.AutomationGrouping
import jp.miyavi.android.sumahoclaw.core.settings.AutomationOrder

/*
 * 自動化の一覧の並び替え（マスター指定 2026-12-08。サピエンスのタスクの並び替えと同じ形）。
 * - カテゴリ: なし / 有効・無効（有効の見出しの下に有効、無効の見出しの下に無効）
 * - 並び順: 実行順（次の実行が近い順。次の予定が無いものは後ろに、最後に動いた・変わった新しい順）/ カスタム（手で並べた順に固定）
 * カテゴリと並び順はアプリ全体で 1 つ、カスタムの並びはエージェントごとに覚える。
 */

/** 一覧のまとまり。[enabled] が null なら見出しを出さない（カテゴリなし）。 */
data class AutomationSection(val enabled: Boolean?, val jobs: List<Automation>)

/** 並び替えの設定に従って、一覧をまとまりに分けて並べる。 */
fun arrangeAutomations(jobs: List<Automation>, grouping: AutomationGrouping, order: AutomationOrder, customIds: List<String>): List<AutomationSection> {
    val sorted = when (order) {
        AutomationOrder.RUN -> jobs.sortedWith(runOrder)
        AutomationOrder.CUSTOM -> {
            // 手で並べた順。まだ並べていない（新しく増えた）ものは、その後ろに実行順で続ける
            val rank = customIds.withIndex().associate { (i, id) -> id to i }
            val (known, fresh) = jobs.partition { it.id in rank }
            known.sortedBy { rank.getValue(it.id) } + fresh.sortedWith(runOrder)
        }
    }
    return when (grouping) {
        AutomationGrouping.NONE -> listOf(AutomationSection(null, sorted))
        AutomationGrouping.ENABLED -> listOf(
            AutomationSection(true, sorted.filter { it.enabled }),
            AutomationSection(false, sorted.filterNot { it.enabled }),
        ).filter { it.jobs.isNotEmpty() }
    }
}

/** 実行順: 次の実行が近い順。次の予定が無い（無効・1 回きりで済んだ）ものは後ろに、最後に動いた・変わった新しい順、同じなら名前順。 */
private val runOrder: Comparator<Automation> =
    compareBy<Automation, Long?>(nullsLast()) { job -> job.nextRunAtMs.takeIf { job.enabled } }
        .thenByDescending { it.lastActivityAtMs ?: Long.MIN_VALUE }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

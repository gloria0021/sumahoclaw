package jp.miyavi.android.sumahoclaw.core.settings

import kotlinx.serialization.Serializable

/**
 * 自動化の一覧の並び替え（マスター指定 2026-12-08）。並べ方は feature/automation/AutomationSort.kt の arrangeAutomations。
 * カテゴリ（頻度で分ける）はいつも分けるので設定に持たない（2026-12-09。前の `grouping` は読むときに捨てる）。
 */
enum class AutomationOrder { RUN, CUSTOM }

@Serializable
data class AutomationSort(
    val order: AutomationOrder = AutomationOrder.RUN,
    /** エージェントごとの手で並べた順（自動化の id）。 */
    val custom: Map<String, List<String>> = emptyMap(),
)

/** 手で並べた順を、エージェントごとに差し替える。 */
fun AutomationSort.withCustom(agentId: String, ids: List<String>): AutomationSort = copy(custom = custom + (agentId to ids))

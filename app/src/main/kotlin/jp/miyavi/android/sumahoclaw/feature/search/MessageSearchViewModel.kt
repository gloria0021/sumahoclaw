package jp.miyavi.android.sumahoclaw.feature.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import jp.miyavi.android.sumahoclaw.core.data.Agent
import jp.miyavi.android.sumahoclaw.core.data.MessageSearch
import jp.miyavi.android.sumahoclaw.core.data.SearchHit
import jp.miyavi.android.sumahoclaw.core.data.SessionSummary
import jp.miyavi.android.sumahoclaw.core.data.SessionsRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.settings.visible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 1 つの会話で当たった分（見出しと、その下の当たったメッセージ）。 */
@Immutable
data class SessionHits(
    val sessionKey: String,
    val session: SessionSummary?,
    val agent: Agent?,
    /** 新しい順。 */
    val hits: List<SearchHit>,
) {
    val latest: Long get() = hits.maxOfOrNull { it.timestamp ?: 0L } ?: 0L
}

@Immutable
data class MessageSearchUiState(
    val query: String = "",
    /** 絞り込むエージェント（null なら全員。マスター指定 2026-12-02）。 */
    val agentId: String? = null,
    /** 絞り込みのチップに並べるエージェント（サイドパネルと同じ並び・表示）。 */
    val agents: List<Agent> = emptyList(),
    /** 会話ごとにまとめた結果（いちばん新しい一致の新しい順）。 */
    val groups: List<SessionHits> = emptyList(),
    val searching: Boolean = false,
    val failed: Boolean = false,
    /** 探し終えたか（まだ一度も探していない・打っている途中なら false）。 */
    val searched: Boolean = false,
    val truncated: Boolean = false,
    val indexing: Boolean = false,
) {
    val hitCount: Int get() = groups.sumOf { it.hits.size }
}

/**
 * 会話の検索の画面（サイドパネルの検索のボタンから）。Gateway の全文検索（`sessions.search` の `scope`）で、
 * すべてのエージェントの会話の中身を探す。上のチップでエージェントを 1 人に絞れる（もう一度押すと全員に戻る。マスター指定 2026-12-02）。日次リセットより前・読み込んでいない古い部分も入る。
 */
class MessageSearchViewModel(
    private val gateway: GatewayClient,
    sessions: SessionsRepository,
    settings: jp.miyavi.android.sumahoclaw.core.settings.SettingsStore,
    private val handle: SavedStateHandle,
) : ViewModel() {
    private val query = MutableStateFlow(handle.get<String>(KEY_QUERY).orEmpty())
    private val agentId = MutableStateFlow(handle.get<String>(KEY_AGENT))
    private val result = MutableStateFlow(SearchOutcome())
    private var job: Job? = null

    val state: StateFlow<MessageSearchUiState> = combine(query, agentId, result, sessions.agents, settings.agentLayout) { q, a, r, agents, layout ->
        val byId = agents.agents.associateBy(Agent::id)
        // 結果は、探したときの語とエージェントが今の条件と同じときだけ出す（変えた直後に前の結果を押して、
        // 別のエージェントの会話を開かないように。CJ レビュー 2026-12-05）。違うあいだは探している最中として見せる
        val current = r.query == q.trim() && r.agentId == a
        MessageSearchUiState(
            query = q,
            agentId = a,
            agents = layout.visible(agents.agents),
            groups = if (!current) emptyList() else r.hits.groupBy { it.sessionKey }.map { (key, hits) ->
                SessionHits(
                    sessionKey = key,
                    session = r.sessions[key],
                    agent = byId[r.sessions[key]?.agentId ?: agentOfKey(key)],
                    hits = hits.sortedByDescending { it.timestamp ?: 0L },
                )
            }.sortedByDescending { it.latest },
            searching = r.searching || (!current && q.isNotBlank()),
            failed = current && r.failed,
            searched = current && r.searched,
            truncated = current && r.truncated,
            indexing = current && r.indexing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MessageSearchUiState(query = query.value))

    init {
        if (query.value.isNotBlank()) search(immediately = true)
    }

    fun setQuery(value: String) {
        query.value = value
        handle[KEY_QUERY] = value
        search(immediately = false)
    }

    /** キーボードの検索のボタン（待たずに探す）。 */
    fun submit() = search(immediately = true)

    fun retry() = search(immediately = true)

    /** エージェントで絞る。選んでいるエージェントをもう一度押すと全員に戻る。絞ると Gateway にそのエージェントだけを頼み直す（25 件の上限を絞った先で使う）。 */
    fun toggleAgent(id: String) {
        val next = if (agentId.value == id) null else id
        agentId.value = next
        handle[KEY_AGENT] = next
        search(immediately = true)
    }

    private fun search(immediately: Boolean) {
        job?.cancel()
        val q = query.value.trim()
        if (q.isEmpty()) {
            result.value = SearchOutcome()
            return
        }
        val agent = agentId.value
        job = viewModelScope.launch {
            if (!immediately) delay(DEBOUNCE_MS)
            result.update { it.copy(searching = true, failed = false) }
            val found = try {
                MessageSearch.acrossSessions(gateway, agentId = agent, query = q)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            result.value = if (found == null) {
                SearchOutcome(query = q, agentId = agent, failed = true, searched = true)
            } else {
                SearchOutcome(
                    query = q,
                    agentId = agent,
                    hits = found.hits,
                    sessions = found.sessions.associateBy(SessionSummary::key),
                    searched = true,
                    truncated = found.truncated,
                    indexing = found.indexing,
                )
            }
        }
    }

    private data class SearchOutcome(
        /** 探したときの語（前後の空白を除いたもの）とエージェント。今の条件と違えば結果を出さない。 */
        val query: String = "",
        val agentId: String? = null,
        val hits: List<SearchHit> = emptyList(),
        val sessions: Map<String, SessionSummary> = emptyMap(),
        val searching: Boolean = false,
        val failed: Boolean = false,
        val searched: Boolean = false,
        val truncated: Boolean = false,
        val indexing: Boolean = false,
    )

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_AGENT = "agentId"
        const val DEBOUNCE_MS = 500L
        const val STOP_TIMEOUT_MS = 5_000L

        /** `agent:<id>:...` の id。 */
        fun agentOfKey(key: String): String? = key.split(':').takeIf { it.size > 2 && it[0] == "agent" }?.get(1)
    }
}

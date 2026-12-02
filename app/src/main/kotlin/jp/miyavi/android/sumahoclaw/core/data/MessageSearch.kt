package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.array
import jp.miyavi.android.sumahoclaw.core.gateway.asObject
import jp.miyavi.android.sumahoclaw.core.gateway.bool
import jp.miyavi.android.sumahoclaw.core.gateway.string
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 会話の検索で当たった 1 件（`sessions.search` の結果の 1 行）。 */
data class SearchHit(
    val sessionKey: String,
    /** 当たったメッセージがある記録（日次リセットの前なら今と違うことがある）。前後を読むときに渡す。 */
    val sessionId: String?,
    val messageId: String,
    val fromUser: Boolean,
    val timestamp: Long?,
    /** 一致の前後の抜粋（Gateway が 300 字までに切る）。 */
    val snippet: String,
)

data class SearchResult(
    val hits: List<SearchHit>,
    /** 横断検索のときだけ、当たったセッションの行。 */
    val sessions: List<SessionSummary> = emptyList(),
    /** 25 件を超えて当たった（語を足して絞る）。 */
    val truncated: Boolean = false,
    /** 索引が最新か確かめられなかった（結果は使えるが、足りないことがある）。 */
    val indexing: Boolean = false,
)

/**
 * Gateway の全文検索（`sessions.search`。Control UI のコマンドパレットと同じ）。読み込んでいない古い部分や
 * 日次リセットより前も探せる。探すのは利用者と応答の本文だけ（ツールの結果・思考・画像は入らない）。
 */
object MessageSearch {
    /** 1 つの会話の中を探す。 */
    suspend fun inSession(gateway: GatewayClient, sessionKey: String, query: String): SearchResult =
        request(gateway, buildJsonObject {
            put("query", query)
            put("sessionKeys", buildJsonArray { add(JsonPrimitive(sessionKey)) })
            put("limit", MAX_HITS)
        })

    /** 会話をまとめて探す（検索の画面）。[agentId] が null ならすべてのエージェント。 */
    suspend fun acrossSessions(gateway: GatewayClient, agentId: String?, query: String): SearchResult =
        request(gateway, buildJsonObject {
            put("query", query)
            put("scope", buildJsonObject {
                agentId?.let { put("agentId", it) }
                put("excludeSubagents", true)
                put("excludeCron", true)
                put("excludeSystem", true)
                put("excludeDock", true)
            })
            put("limit", MAX_HITS)
        })

    private suspend fun request(gateway: GatewayClient, params: JsonObject): SearchResult {
        val root = gateway.request("sessions.search", params, timeoutMs = SEARCH_TIMEOUT_MS).asObject()
        return parse(root)
    }

    internal fun parse(root: JsonObject?): SearchResult = SearchResult(
        hits = root?.array("results").orEmpty().mapNotNull { el ->
            val hit = el.asObject() ?: return@mapNotNull null
            SearchHit(
                sessionKey = hit.string("sessionKey") ?: return@mapNotNull null,
                sessionId = hit.string("sessionId"),
                messageId = hit.string("messageId") ?: return@mapNotNull null,
                fromUser = hit.string("role") == "user",
                timestamp = (hit["timestamp"] as? JsonPrimitive)?.longOrNull,
                snippet = hit.string("snippet").orEmpty(),
            )
        },
        sessions = root?.array("sessions").orEmpty().mapNotNull { Parse.session(it.asObject()) },
        truncated = root?.bool("truncated") == true,
        indexing = root?.bool("indexing") == true,
    )

    /** Gateway が返す上限。 */
    const val MAX_HITS = 25
    /** Gateway は 1 回の検索に最大 90 秒かける（docs/concepts/session-search.md）。 */
    private const val SEARCH_TIMEOUT_MS = 90_000L
}

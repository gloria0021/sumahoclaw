package jp.miyavi.android.sumahoclaw.core.data

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 日次リセットをまたいで古い方へ読むための目印（マスター指定 2026-12-09）。
 *
 * Gateway の日次リセットは同じ会話の中で記録を始め直し、新しい記録の先頭より前へは `olderCursor` でつながらない。
 * ただし前の記録のメッセージは、その ID を指定すれば今も読める。そこでアプリが読んだ末尾のメッセージの ID を端末に覚えておき、
 * リセット後の行き止まりから、その続き（前の記録）を読む。端末には目印だけを残し、中身は残さない（いつも Gateway から読む）。
 *
 * - [recent]: 最後に読んだ末尾の窓のメッセージ（新しい方から [RECENT_LIMIT] 件）。次のリセットの向こう側の目印の候補
 * - [bridges]: リセットの向こう側の目印（各リセットの直前の、今の記録に無いメッセージ）。古い方へ順に使う
 */
@Serializable
data class HistoryBridges(
    val sessionId: String,
    val recent: List<BridgeAnchor> = emptyList(),
    val bridges: List<BridgeAnchor> = emptyList(),
) {
    /** いちばん古く見えている時刻 [oldest] より前にある目印のうち、いちばん新しいもの。 */
    fun next(oldest: Long?): BridgeAnchor? =
        if (oldest == null) null else bridges.filter { it.timestamp < oldest }.maxByOrNull { it.timestamp }

    fun without(anchor: BridgeAnchor): HistoryBridges = copy(bridges = bridges.filterNot { it.messageId == anchor.messageId })

    companion object {
        const val RECENT_LIMIT = 20
        const val BRIDGE_LIMIT = 60
    }
}

@Serializable
data class BridgeAnchor(val messageId: String, val timestamp: Long)

/** 目印の置き場所（会話のキーごと）。 */
interface HistoryBridgeStore {
    fun load(sessionKey: String): HistoryBridges?
    fun save(sessionKey: String, value: HistoryBridges?)
}

/** 覚えない（テストと、置き場所を渡さないとき）。 */
object NoHistoryBridges : HistoryBridgeStore {
    override fun load(sessionKey: String): HistoryBridges? = null
    override fun save(sessionKey: String, value: HistoryBridges?) = Unit
}

class SharedPreferencesHistoryBridgeStore(private val prefs: SharedPreferences) : HistoryBridgeStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(sessionKey: String): HistoryBridges? =
        prefs.getString(sessionKey, null)?.let { runCatching { json.decodeFromString(HistoryBridges.serializer(), it) }.getOrNull() }

    override fun save(sessionKey: String, value: HistoryBridges?) {
        prefs.edit().apply {
            if (value == null) remove(sessionKey) else putString(sessionKey, json.encodeToString(HistoryBridges.serializer(), value))
        }.apply()
    }
}

/**
 * 末尾の窓を読み直したときに目印を更新する。
 * - 会話の ID が変わった（別の会話に作り直された）、または利用者が手で `/reset`・`/new` を送っていれば、前の目印は捨てる（手で区切った向こうは見せない）
 * - 窓がそれより前へつながらない（[tailHasOlder] が false）とき、前に覚えた末尾のうち今の窓に無いいちばん新しいものを、リセットの向こう側の目印にする
 */
internal fun updateHistoryBridges(
    stored: HistoryBridges?,
    sessionId: String?,
    tail: List<ChatMessage>,
    tailHasOlder: Boolean,
): HistoryBridges? {
    if (sessionId == null) return stored
    val manualReset = tail.any { (it.notice as? SystemNotice.Reset)?.kind?.let { kind -> kind != ResetKind.UNKNOWN } == true }
    val previous = stored?.takeIf { it.sessionId == sessionId && !manualReset }
    val anchors = tail.mapNotNull { m -> m.timestamp?.takeIf { !m.id.startsWith("i") }?.let { BridgeAnchor(m.id, it) } }
    val tailIds = anchors.mapTo(HashSet()) { it.messageId }
    val oldest = anchors.minOfOrNull { it.timestamp }
    val crossed = if (previous == null || tailHasOlder || oldest == null) null else previous.recent
        .filter { it.messageId !in tailIds && it.timestamp <= oldest }
        .maxByOrNull { it.timestamp }
    val bridges = (previous?.bridges.orEmpty() + listOfNotNull(crossed))
        .distinctBy { it.messageId }
        .sortedByDescending { it.timestamp }
        .take(HistoryBridges.BRIDGE_LIMIT)
    return HistoryBridges(sessionId, anchors.takeLast(HistoryBridges.RECENT_LIMIT), bridges)
}

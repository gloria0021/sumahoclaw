package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayEvent
import jp.miyavi.android.sumahoclaw.core.gateway.array
import jp.miyavi.android.sumahoclaw.core.gateway.asObject
import jp.miyavi.android.sumahoclaw.core.gateway.bool
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.gateway.string
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 1 つの会話の状態。 */
data class ChatState(
    val sessionKey: String,
    val agentId: String,
    val sessionId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    /** 生成中の応答（delta を組み立てたもの）。 */
    val live: LiveRun? = null,
    val running: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
    /** まだ会話に取り込まれていない送信。取り消せるもの（[PendingInput.cancellable]）と、送信済みで読まれ待ちのものがある。 */
    val pending: List<PendingInput> = emptyList(),
    /** 今の実行が始まった時刻（考え中の経過時間に使う）。実行していなければ null。 */
    val runStartedAt: Long? = null,
    /** 今の実行の段階（status の phase、または実行中のツール名）。 */
    val activity: RunActivity? = null,
    val activeRunId: String? = null,
    val usageByRun: Map<String, RunOutputUsage> = emptyMap(),
    internal val completedRunIds: List<String> = emptyList(),
    /** 今の一覧より古いメッセージが Gateway にまだあるか（上へスクロールで読み足す。日次リセットより前も残っている）。 */
    val hasOlder: Boolean = false,
    /** 古い分を読み足している最中か。 */
    val loadingOlder: Boolean = false,
    /** 古い分を読み足せなかった（自動では読み直さず、押して再試行）。 */
    val olderFailed: Boolean = false,
    /** 古い方へ続きを読む目印（`chat.history` の `olderCursor`）。 */
    internal val olderCursor: String? = null,
    /** 日次リセットをまたいだ継ぎ目の行（[SystemNotice.HistoryGap] の id）→ そこから続きを読む目印（newerCursor）。 */
    internal val gapCursors: Map<String, String> = emptyMap(),
    /** 続きを読んでいる継ぎ目の行の id。 */
    val loadingGap: String? = null,
    /** 古い分を読み足したか（取り直しで末尾の窓が動いても、つながる所までは読み足した分を残す）。 */
    internal val extended: Boolean = false,
    /**
     * 検索で遠いメッセージへ飛び、その前後だけの窓を見ている（最新の末尾とはつながっていない）。
     * このあいだは取り直しで一覧を差し替えず、下へ読み進めて末尾に追いつくか「最新へ」でつなぎ直す。
     */
    val detached: Boolean = false,
    /** 飛んだ先の窓より新しいメッセージがまだあるか。 */
    val hasNewer: Boolean = false,
    val loadingNewer: Boolean = false,
    /** 新しい方を読み進められなかった（窓と目印は残し、自動では読み直さず、押して再試行。CJ レビュー 2026-12-05）。 */
    val newerFailed: Boolean = false,
    internal val newerCursor: String? = null,
    /** メッセージごとのリアクション（記録の id → 絵文字ごとの数。`session.reactions.list` と `session.reaction`）。 */
    val reactions: Map<String, List<ReactionSummary>> = emptyMap(),
) {
    val reportedOutputTokens: Long? get() = usageByRun[activeRunId ?: live?.runId]?.tokens

    /** OpenClaw の手元のキューにあり、取り消せる送信（入力欄の上のピル）。 */
    val queuedInputs: List<PendingInput> get() = pending.filter { it.cancellable }

    /** 送信済みで、まだ会話に取り込まれていない送信（会話の末尾に「未読」の吹き出しで出す）。 */
    val sentInputs: List<PendingInput> get() = pending.filterNot { it.cancellable }
}

/** 絵文字ごとの数（Gateway の MessageReactionSummary。誰が付けたかは使わない）。 */
data class ReactionSummary(val emoji: String, val count: Int)

/** [messageId] のリアクションを差し替える（空なら消す）。 */
internal fun Map<String, List<ReactionSummary>>.withReactions(messageId: String, list: List<ReactionSummary>) =
    if (list.isEmpty()) this - messageId else this + (messageId to list)

/** 送る前に画面だけ先に変える（付けるなら 1 つ足し、外すならその絵文字を消す）。 */
internal fun Map<String, List<ReactionSummary>>.withLocalReaction(messageId: String, emoji: String, remove: Boolean): Map<String, List<ReactionSummary>> {
    val current = this[messageId].orEmpty()
    val next = if (remove) current.filterNot { it.emoji == emoji }
    else if (current.any { it.emoji == emoji }) current
    else current + ReactionSummary(emoji, 1)
    return withReactions(messageId, next)
}

/** 考え中の表示に出す、今していること。 */
sealed interface RunActivity {
    data class Phase(val phase: String) : RunActivity
    data class Tool(val name: String) : RunActivity
    /** コンテキストを圧縮している（agent の compaction の流れ）。 */
    data object Compacting : RunActivity
}

/**
 * 会話に取り込まれていない送信。`local` は応答（ack）を待っている手元の送信、そうでなければ Gateway の pendingInputs（state = queued）。
 * `runId` は chat.send の idempotencyKey と同じで、キャンセル（chat.abort + discardPendingInput）に使う。
 *
 * [cancellable] は Gateway が「OpenClaw のキューにある」と示した送信（`queued: true`）だけ。実行中の会話へ差し込み済み・差し込みの
 * 順番待ちの送信は、Gateway からも取り下げられないので送信済みとして扱う（ピルに取り消しを出さない）。
 */
data class PendingInput(
    val runId: String,
    val text: String,
    val local: Boolean,
    val hasAttachments: Boolean = false,
    val cancellable: Boolean = false,
    /** 吹き出しに出す中身（文字と画像）。 */
    val parts: List<MessagePart> = emptyList(),
)

/** 送る画像（Base64 にしたもの）。 */
/** 送る添付（画像かファイル）。画像以外は Gateway が保存して、記録に添付のリンクとして出す。 */
data class OutgoingImage(val mimeType: String, val base64: String, val fileName: String?) {
    val isImage: Boolean get() = mimeType.startsWith("image/")
}

/**
 * 1 つの会話を受け持つ。履歴を取り、開いているあいだは `sessions.messages.subscribe` で更新を受ける（research R4）。
 * 表示する応答の文字は `chat` の流れだけから組み立てる（`agent` と両方を足すと二重になる）。
 */
class ChatSession(
    private val gateway: GatewayClient,
    private val scope: CoroutineScope,
    val sessionKey: String,
    val agentId: String,
    /** 日次リセットをまたいで遡る目印の置き場所（[HistoryBridges]）。 */
    private val bridgeStore: HistoryBridgeStore = NoHistoryBridges,
) {
    private val _state = MutableStateFlow(ChatState(sessionKey, agentId))
    /** 日次リセットの向こう側を読む目印（端末から読み、末尾を読み直すたびに更新する）。 */
    @Volatile private var bridges: HistoryBridges? = bridgeStore.load(sessionKey)
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private var jobs = mutableListOf<Job>()
    private var refreshJob: Job? = null
    /** 履歴の取り直しを 1 本ずつ流し、待っているあいだに重なった頼みは 1 回にまとめる。 */
    private val refreshLock = Mutex()
    private val refreshRequests = AtomicLong()
    @Volatile private var refreshCovered = 0L
    private var subscribed = false
    /** アプリが裏にあるあいだ（文字ごとの流れを止めている。spec 006 FR-004）。 */
    @Volatile private var paused = false

    /** アプリが裏に回った。開いていれば購読を止める（電池のため。全会話の状態の変化は別で届く）。 */
    fun pause() {
        if (paused) return
        paused = true
        if (subscribed) {
            subscribed = false
            scope.launch { runCatching { gateway.request("sessions.messages.unsubscribe", keyParams()) } }
        }
    }

    /** アプリが前に戻った。開いていれば購読し直し、裏にいたあいだの分を取り直す。 */
    fun resume() {
        if (!paused) return
        paused = false
        if (jobs.isEmpty()) return
        scope.launch {
            if (gateway.state.value is ConnectionState.Connected) {
                subscribe()
                refreshHistory()
            }
        }
    }

    /** 画面に出たら呼ぶ。履歴の取得と購読を始める。 */
    fun open() {
        if (jobs.isNotEmpty()) return
        jobs += scope.launch {
            var wasConnected = false
            gateway.state.collect { state ->
                val connected = state is ConnectionState.Connected
                if (connected && !wasConnected && !paused) {
                    subscribed = false
                    subscribe()
                    refreshHistory()
                }
                wasConnected = connected
            }
        }
        jobs += scope.launch { gateway.events.collect(::onEvent) }
    }

    /** 画面から外れたら呼ぶ。購読を解除する（裏ではイベントを絞る。FR-122）。 */
    fun close() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        if (subscribed) {
            subscribed = false
            scope.launch { runCatching { gateway.request("sessions.messages.unsubscribe", keyParams()) } }
        }
    }

    private suspend fun subscribe() {
        runCatching {
            gateway.request("sessions.messages.subscribe", buildJsonObject {
                put("key", sessionKey)
                put("agentId", agentId)
                put("includeApprovals", true)
            })
            subscribed = true
        }
    }

    /**
     * 履歴を取り直す。取り直しの最中に頼まれた分は、終わってから 1 回だけ取り直す（通知・実行の終わり・再接続が重なっても
     * 同じ履歴を何度も解析して一覧を差し替えない）。解析は呼び元によらずメインスレッドの外で行う。
     */
    suspend fun refreshHistory() {
        val request = refreshRequests.incrementAndGet()
        refreshLock.withLock {
            // 頼んだあとに始まった取り直しが済んでいれば、その結果に含まれている
            if (refreshCovered >= request) return
            val covers = refreshRequests.get()
            withContext(Dispatchers.Default) {
                fetchHistory()
                fetchReactions()
            }
            refreshCovered = covers
        }
    }

    /** リアクションを取り直す（使えない Gateway や失敗なら今のまま）。 */
    private suspend fun fetchReactions() {
        if (!gateway.supports("session.reactions.list")) return
        val root = runCatching { gateway.request("session.reactions.list", reactionParams()).asObject() }.getOrNull() ?: return
        val byMessage = root.obj("reactions")?.mapNotNull { (id, el) ->
            (el as? kotlinx.serialization.json.JsonArray)?.let { id to Parse.reactions(it) }
        }?.toMap() ?: return
        _state.update { it.copy(reactions = byMessage.filterValues { list -> list.isNotEmpty() }) }
    }

    /** リアクションを付ける・外せるか（Gateway が対応しているか）。 */
    val reactionsSupported: Boolean get() = gateway.supports("session.reactions.set")

    /**
     * メッセージにリアクションを付ける（[remove] なら外す）。画面は先に変え、失敗したら戻して false。
     * Gateway は付けたことをエージェントの次の実行へ知らせる（Control UI のリアクションと同じ `session.reactions.set`）
     */
    suspend fun setReaction(messageId: String, emoji: String, remove: Boolean): Boolean {
        val before = _state.value.reactions
        _state.update { it.copy(reactions = it.reactions.withLocalReaction(messageId, emoji, remove)) }
        return runCatching {
            gateway.request("session.reactions.set", buildJsonObject {
                put("sessionKey", sessionKey)
                put("agentId", agentId)
                put("messageId", messageId)
                put("emoji", emoji)
                if (remove) put("remove", true)
            }).asObject()
        }.onSuccess { root ->
            val list = root?.array("reactions")?.let { Parse.reactions(kotlinx.serialization.json.JsonArray(it)) } ?: return@onSuccess
            _state.update { it.copy(reactions = it.reactions.withReactions(messageId, list)) }
        }.onFailure {
            _state.update { it.copy(reactions = before) }
        }.isSuccess
    }

    private fun reactionParams() = buildJsonObject {
        put("sessionKey", sessionKey)
        put("agentId", agentId)
    }

    private suspend fun fetchHistory() {
        val requestedState = _state.value
        runCatching {
            gateway.request("chat.history", buildJsonObject {
                put("sessionKey", sessionKey)
                put("agentId", agentId)
                put("limit", HISTORY_LIMIT)
            }).asObject()
        }.onSuccess { root ->
            val messages = parseMessages(root, indexBase = 0)
            val tailCursor = root?.string("olderCursor")
            val tailHasOlder = tailCursor != null || root?.bool("hasMore") == true
            val reportedRun = root?.obj("inFlightRun")
            val reportedRunId = reportedRun?.string("runId")
            val replayUsage = reportedRun?.array("events").orEmpty().mapNotNull { it.asObject()?.let(::parseRunOutputUsage) }
            val sessionInfo = Parse.session(root?.obj("sessionInfo"))
            val queued = root?.obj("pendingInputs")?.array("items").orEmpty().mapNotNull { el ->
                val item = el as? JsonObject ?: return@mapNotNull null
                val runId = item.string("runId")?.removeSuffix(":user") ?: return@mapNotNull null
                if (item.string("state") != "queued") return@mapNotNull null
                val text = (item["message"] as? JsonObject)?.let { Parse.contentParts(it["content"]) }
                    ?.filterIsInstance<MessagePart.Text>()?.joinToString("\n") { it.markdown }
                    ?: (item["message"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val message = item.obj("message")
                val hasAttachments = message?.let { Parse.contentParts(it["content"]).any { part -> part is MessagePart.Image } ||
                    it.obj("__openclaw")?.array("media").orEmpty().isNotEmpty() } == true
                val parts = message?.let { m ->
                    val media = Parse.attachedMedia(m.obj("__openclaw")?.array("media").orEmpty())
                    media + Parse.contentParts(m["content"])
                } ?: listOfNotNull(text?.takeIf(String::isNotBlank)?.let { MessagePart.Text(it) })
                PendingInput(runId, text.orEmpty(), local = false, hasAttachments = hasAttachments, cancellable = item.bool("queued") == true, parts = parts)
            }
            val sessionId = root?.string("sessionId") ?: requestedState.sessionId
            bridges = updateHistoryBridges(bridges, sessionId, messages, tailHasOlder).also { bridgeStore.save(sessionKey, it) }
            val bridgeBeyondTail = bridges?.next(messages.firstOrNull { it.timestamp != null }?.timestamp) != null
            _state.update { current ->
                val reportedRunEnded = reportedRunId != null && reportedRunId in current.completedRunIds
                val inFlight = reportedRun.takeUnless { reportedRunEnded }
                val runChanged = current.activeRunId != requestedState.activeRunId ||
                    current.completedRunIds != requestedState.completedRunIds
                // 先に届いたライブ通知を古い履歴で上書きしない。完了後は実行 ID のない
                // セッション概要だけで推論中に戻さない（概要は完了直後に古いことがある）。
                val running = if (runChanged) current.running else inFlight != null ||
                    (!reportedRunEnded && sessionInfo?.running == true &&
                        (current.running || current.completedRunIds.isEmpty()))
                // 生成中の応答は、手元の delta の方が新しければそれを残す
                val live = inFlight?.string("runId")?.let { runId ->
                    val fetched = inFlight.string("text").orEmpty()
                    val local = current.live?.takeIf { it.runId == runId }?.text.orEmpty()
                    LiveRun(runId, if (local.length > fetched.length) local else fetched)
                }
                // 途中の文（ツールの前の一言など）が会話の記録に入ったら、生成中の表示からは外す（Control UI と同じ。二重に出さない）
                fun LiveRun.withoutCommitted(): LiveRun = copy(text = withoutCommitted(text, runId, messages))
                // 履歴に取り込まれた送信と、Gateway が受け付け待ちにしている送信は手元の一覧から外す
                val known = messages.mapNotNull { it.runId }.toSet() + queued.map { it.runId }
                val localPending = current.pending.filter { it.local && it.runId !in known }
                // 実行の始まりは、最後の利用者のメッセージの時刻（無ければ今）
                val activeRunId = if (!running) null else if (runChanged) current.activeRunId
                    else inFlight?.string("runId") ?: current.activeRunId
                val startedAt = when {
                    !running -> null
                    else -> {
                        // 実行中の応答はその実行の利用者のメッセージから始まっている。途中のツールの通知などで手元に入った「今」より前ならそちらを使う。
                        // 別の実行のメッセージ（履歴に残らない /compact などで、前の送信が最後の利用者のメッセージになる）は使わない
                        val runUser = messages.lastOrNull { it.role == ChatMessage.Role.USER }
                            ?.takeIf { activeRunId != null && it.runId == activeRunId }?.timestamp
                        listOfNotNull(runUser, current.runStartedAt).minOrNull() ?: System.currentTimeMillis()
                    }
                }
                // 古い分を読み足していれば、新しい末尾の窓の先頭とつながる所まで残す。つながらなければ（リセット・巻き戻しなど）末尾だけに戻す
                // 検索で飛んだ先を見ているあいだは、一覧を差し替えない（実行の状態などだけ新しくする）
                val merged = if (current.extended && !current.detached) mergeTail(current.messages, messages) else null
                current.copy(
                    sessionId = root?.string("sessionId") ?: current.sessionId,
                    messages = if (current.detached) current.messages else withoutTranscriptEchoes(withoutDuplicateResets(merged ?: messages)),
                    extended = current.detached || merged != null,
                    olderCursor = if (current.detached || merged != null) current.olderCursor else tailCursor,
                    // 日次リセットで行き止まりでも、その向こう側の目印があれば遡れる
                    hasOlder = if (current.detached || merged != null) current.hasOlder else tailHasOlder || bridgeBeyondTail,
                    pending = localPending + queued.map { item ->
                        val mine = current.pending.firstOrNull { it.runId == item.runId }
                        item.copy(
                            hasAttachments = item.hasAttachments || mine?.hasAttachments == true,
                            // 手元で送った画像は、Gateway の一覧より先に中身があるので、それを使う
                            parts = if (mine != null && mine.parts.any { it is MessagePart.Image && it.base64 != null }) mine.parts else item.parts,
                        )
                    }.distinctBy { it.runId },
                    runStartedAt = startedAt,
                    activity = if (running) current.activity else null,
                    activeRunId = activeRunId,
                    usageByRun = replayUsage.fold(current.usageByRun) { acc, usage -> acc.withUsage(usage) },
                    live = (if (runChanged) current.live else live)?.withoutCommitted(),
                    running = running,
                    loading = false,
                    error = null,
                )
            }
        }.onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
    }

    /**
     * 上へスクロールしたときに、古いメッセージを 1 ページ読み足す（Control UI と同じく `olderCursor` で遡る）。
     * 目印が使えないとき（新しいメッセージで窓が動いた・切れた）は、いちばん古いメッセージの前後を ID で読み、それより前だけ使う。
     * 見えない行だけのページは、目印がある限り続けて読む（Gateway の決まり）。取り直しと重ならないよう同じ鍵で流す。
     */
    suspend fun loadOlder(retry: Boolean = false) {
        val before = _state.value
        if (!before.hasOlder || before.loadingOlder || (before.olderFailed && !retry)) return
        _state.update { it.copy(loadingOlder = true, olderFailed = false) }
        refreshLock.withLock {
            withContext(Dispatchers.Default) {
                val result = runCatching {
                    var cursor = _state.value.olderCursor
                    val older = mutableListOf<ChatMessage>()
                    var page = 0
                    // 記録の先頭で行き止まり: 日次リセットの向こう側（前の記録）を目印から読む
                    val bridge = if (cursor == null && !_state.value.detached) bridges?.next(oldestTimestamp()) else null
                    var gap: Pair<String, String>? = null
                    if (bridge != null) {
                        val read = bridgePage(bridge, indexBase = -(++olderPages) * OLDER_INDEX_STRIDE)
                        older.addAll(read.messages)
                        cursor = read.cursor
                        gap = read.gap
                    }
                    while (bridge == null || (older.isEmpty() && cursor != null)) {
                        val read = olderPage(cursor, indexBase = -(++olderPages) * OLDER_INDEX_STRIDE)
                        older.addAll(0, read.messages)
                        cursor = read.cursor
                        if (older.isNotEmpty() || cursor == null || ++page >= OLDER_EMPTY_PAGES) break
                    }
                    Triple(older, cursor, gap)
                }
                _state.update { current ->
                    result.fold(
                        onSuccess = { (older, cursor, gap) ->
                            val known = current.messages.mapTo(HashSet()) { it.id }
                            val combined = withoutTranscriptEchoes(withoutDuplicateResets(older.filterNot { it.id in known } + current.messages))
                            val beyond = !current.detached && bridges?.next(combined.firstOrNull { it.timestamp != null }?.timestamp) != null
                            current.copy(
                                messages = combined,
                                olderCursor = cursor,
                                gapCursors = gap?.let { current.gapCursors + it } ?: current.gapCursors,
                                hasOlder = cursor != null || beyond,
                                extended = true,
                                loadingOlder = false,
                            )
                        },
                        onFailure = { current.copy(loadingOlder = false, olderFailed = true) },
                    )
                }
            }
        }
    }

    /**
     * 検索で当たったメッセージを一覧に出す。もうあれば何もしない。近ければ古い方へ読み足し、
     * それでも届かなければ（日次リセットより前など）その前後だけの窓に切り替える。出せたら true。
     */
    suspend fun reveal(messageId: String, sessionId: String?): Boolean {
        fun present() = _state.value.messages.any { it.id == messageId }
        if (present()) return true
        for (page in 0 until JUMP_OLDER_PAGES) {
            val now = _state.value
            if (!now.hasOlder || now.detached) break
            loadOlder(retry = true)
            if (present()) return true
            if (_state.value.olderFailed) break
        }
        return refreshLock.withLock {
            withContext(Dispatchers.Default) {
                val root = gateway.request("chat.history", buildJsonObject {
                    put("sessionKey", sessionKey)
                    put("agentId", agentId)
                    put("messageId", messageId)
                    sessionId?.let { put("sessionId", it) }
                    put("limit", OLDER_PAGE_LIMIT)
                }).asObject()
                val parsed = parseMessages(root, indexBase = -(++olderPages) * OLDER_INDEX_STRIDE)
                if (parsed.none { it.id == messageId }) return@withContext false
                val older = root?.string("olderCursor")
                val newer = root?.string("newerCursor")
                _state.update {
                    it.copy(
                        messages = withoutTranscriptEchoes(withoutDuplicateResets(parsed)),
                        extended = true,
                        detached = true,
                        olderCursor = older,
                        hasOlder = older != null,
                        olderFailed = false,
                        newerCursor = newer,
                        hasNewer = true,
                        newerFailed = false,
                    )
                }
                true
            }
        }
    }

    /**
     * 飛んだ先の窓から、新しい方へ 1 ページ読み進める。末尾に追いついたら（目印が無くなったら）最新の末尾とつなぎ直す。
     * 読めなかったとき（通信の失敗）は「追いついた」と見なさず、窓と目印を残して [ChatState.newerFailed] にする。
     * 自動では読み直さない（下の端で失敗を繰り返さないため）。押して再試行するときは [retry]（CJ レビュー 2026-12-05）。
     */
    suspend fun loadNewer(retry: Boolean = false) {
        val before = _state.value
        if (!before.detached || before.loadingNewer || (before.newerFailed && !retry)) return
        _state.update { it.copy(loadingNewer = true, newerFailed = false) }
        refreshLock.withLock {
            withContext(Dispatchers.Default) {
                val cursor = _state.value.newerCursor
                val root = if (cursor == null) null else try {
                    gateway.request("chat.history", buildJsonObject {
                        put("sessionKey", sessionKey)
                        put("agentId", agentId)
                        put("cursor", cursor)
                        put("limit", OLDER_PAGE_LIMIT)
                    }).asObject() ?: throw IllegalStateException("chat.history returned no object")
                } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                    // 応答の待ち切れ（GatewayClient の withTimeout）は、取得の失敗と同じに扱う（CJ 再レビュー 2026-12-05）
                    _state.update { it.copy(loadingNewer = false, newerFailed = true) }
                    return@withContext
                } catch (e: kotlinx.coroutines.CancellationException) {
                    _state.update { it.copy(loadingNewer = false) }
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(loadingNewer = false, newerFailed = true) }
                    return@withContext
                }
                val next = root?.string("newerCursor")
                if (root != null && root.bool("windowReset") != true && next != null) {
                    val newer = parseMessages(root, indexBase = -(++olderPages) * OLDER_INDEX_STRIDE)
                    _state.update { current ->
                        val known = current.messages.mapTo(HashSet()) { it.id }
                        current.copy(
                            messages = withoutTranscriptEchoes(withoutDuplicateResets(current.messages + newer.filterNot { it.id in known })),
                            newerCursor = next,
                            loadingNewer = false,
                        )
                    }
                } else {
                    // 末尾に追いついた（目印が無い・次の目印が無い・Gateway が窓を作り直した）: 最新の末尾を読み、つながる所まで今の一覧を残す
                    if (root != null && root.bool("windowReset") != true) {
                        val newer = parseMessages(root, indexBase = -(++olderPages) * OLDER_INDEX_STRIDE)
                        _state.update { current ->
                            val known = current.messages.mapTo(HashSet()) { it.id }
                            current.copy(messages = current.messages + newer.filterNot { it.id in known })
                        }
                    }
                    _state.update { it.copy(detached = false, newerCursor = null, hasNewer = false, loadingNewer = false, newerFailed = false) }
                    fetchHistory()
                }
            }
        }
    }

    /** 飛んだ先の窓を捨てて、最新の末尾に戻る（「最新へ」のボタン）。 */
    suspend fun returnToLatest() {
        if (!_state.value.detached) return
        refreshLock.withLock {
            _state.update {
                it.copy(detached = false, extended = false, newerCursor = null, hasNewer = false, loadingNewer = false, newerFailed = false, olderFailed = false)
            }
            withContext(Dispatchers.Default) { fetchHistory() }
        }
    }

    private class OlderPage(val messages: List<ChatMessage>, val cursor: String?, val gap: Pair<String, String>? = null)

    private fun oldestTimestamp(): Long? = _state.value.messages.firstOrNull { it.timestamp != null }?.timestamp

    /**
     * 日次リセットの向こう側を、目印のメッセージから読む。目印の前後と、そこから前の記録の終わりまで（今の一覧と重なる所まで）を返し、
     * 続きは目印の `olderCursor` で遡る。
     * - Gateway が正常に答えたうえで目印が読めない（消えた・別の記録に移った・窓が切れた）ときだけ、目印を捨てて空を返す
     * - 失敗（切断・待ち切れ・Gateway の一時的な不調や権限の失敗）は投げる。目印は残し、呼び出し側が再試行を出す
     * - 前の記録の終わりまで [BRIDGE_NEWER_PAGES] ページで届かなければ、継ぎ目に [SystemNotice.HistoryGap] の行を置き、
     *   続きの目印（newerCursor）を [OlderPage.gap] で返す（行を押すと [fillGap] で続きを読む）
     */
    private suspend fun bridgePage(anchor: BridgeAnchor, indexBase: Int): OlderPage {
        val stored = bridges
        val root = gateway.request("chat.history", buildJsonObject {
            put("sessionKey", sessionKey)
            put("agentId", agentId)
            put("messageId", anchor.messageId)
            stored?.sessionId?.let { put("sessionId", it) }
            put("limit", OLDER_PAGE_LIMIT)
        }).asObject()
        val parsed = if (root == null || root.bool("windowReset") == true) emptyList() else parseMessages(root, indexBase)
        if (parsed.none { it.id == anchor.messageId }) {
            bridges = stored?.without(anchor).also { bridgeStore.save(sessionKey, it) }
            return OlderPage(emptyList(), null)
        }
        val known = _state.value.messages.mapTo(HashSet()) { it.id }
        val read = readTowardsKnown(root?.string("newerCursor")?.let { CONT_CURSOR + it }, parsed, known, indexBase)
        val messages = read.messages.filterNot { it.id in known }
        val gapId = "$HISTORY_GAP_ID_PREFIX${anchor.messageId}"
        val gap = read.cursor?.let { historyGap(gapId, messages.lastOrNull { m -> m.timestamp != null }?.timestamp ?: anchor.timestamp) }
        return OlderPage(messages + listOfNotNull(gap), root?.string("olderCursor"), read.cursor?.let { gapId to it })
    }

    /**
     * [first] に続けて、続きの印 [start] から今の一覧（[known]）と重なる所まで読む。失敗は投げる。
     * 続きの印は `c:<newerCursor>` か `m:<メッセージの id>`（そのメッセージの次から）。上限で止まった・読めなくなったときは、
     * 次に読む印を [OlderPage.cursor] で返す（継ぎ目を残す）。読み切れたら null。
     * - 目印（cursor）が切れた（windowReset）ら、最後に読めたメッセージ（無ければ [restartFrom]）の次から引き直す
     *   （切れたのを「続きなし」と取り違えると、未取得の所が続いて見える。コードレビュー 2026-12-11）
     */
    private suspend fun readTowardsKnown(
        start: String?,
        first: List<ChatMessage>,
        known: Set<String>,
        indexBase: Int,
        restartFrom: String? = null,
    ): OlderPage {
        val collected = first.toMutableList()
        var cont = start
        var pages = 0
        while (cont != null && collected.none { it.id in known }) {
            if (pages++ >= BRIDGE_NEWER_PAGES) return OlderPage(collected.distinctBy { it.id }, cont)
            val byMessage = cont.startsWith(CONT_MESSAGE)
            val value = cont.substring(2)
            val root = gateway.request("chat.history", buildJsonObject {
                put("sessionKey", sessionKey)
                put("agentId", agentId)
                if (byMessage) {
                    put("messageId", value)
                    bridges?.sessionId?.let { put("sessionId", it) }
                } else put("cursor", value)
                put("limit", OLDER_PAGE_LIMIT)
            }).asObject()
            if (root == null || root.bool("windowReset") == true) {
                val last = collected.lastOrNull { it.realId() }?.id ?: restartFrom
                // 目印が切れた: 最後に読めたメッセージから引き直す。それも読めなければ、ここで止めて継ぎ目を残す
                if (!byMessage && last != null) { cont = CONT_MESSAGE + last; continue }
                return OlderPage(collected.distinctBy { it.id }, cont)
            }
            var page = parseMessages(root, indexBase - pages * OLDER_INDEX_STRIDE)
            if (byMessage) {
                val at = page.indexOfFirst { it.id == value }
                if (at < 0) return OlderPage(collected.distinctBy { it.id }, cont)
                page = page.drop(at + 1)
            }
            collected += page
            cont = root.string("newerCursor")?.let { CONT_CURSOR + it }
        }
        return OlderPage(collected.distinctBy { it.id }, null)
    }

    private fun ChatMessage.realId() = !id.startsWith(FALLBACK_ID_PREFIX) && !id.startsWith(HISTORY_GAP_ID_PREFIX)

    /**
     * 継ぎ目の行を押したとき、そこから今の一覧と重なる所まで続きを読み、継ぎ目の前に足す。読み切れたら継ぎ目の行を消し、
     * まだ残れば継ぎ目を新しい目印で残す。失敗したら継ぎ目はそのまま（もう一度押せる）。
     */
    suspend fun fillGap(gapId: String) {
        val cursor = _state.value.gapCursors[gapId] ?: return
        if (_state.value.loadingGap != null) return
        _state.update { it.copy(loadingGap = gapId) }
        refreshLock.withLock {
            withContext(Dispatchers.Default) {
                val known = _state.value.messages.filterNot { it.id == gapId }.mapTo(HashSet()) { it.id }
                val messagesNow = _state.value.messages
                val before = messagesNow.subList(0, maxOf(0, messagesNow.indexOfFirst { it.id == gapId })).lastOrNull { it.realId() }?.id
                val result = runCatching {
                    readTowardsKnown(cursor, emptyList(), known, indexBase = -(++olderPages) * OLDER_INDEX_STRIDE, restartFrom = before)
                }
                _state.update { current ->
                    val read = result.getOrNull() ?: return@update current.copy(loadingGap = null)
                    val at = current.messages.indexOfFirst { it.id == gapId }
                    if (at < 0) return@update current.copy(loadingGap = null, gapCursors = current.gapCursors - gapId)
                    val added = read.messages.filterNot { it.id in known }
                    val gap = read.cursor?.let { current.messages[at].copy(timestamp = added.lastOrNull { m -> m.timestamp != null }?.timestamp ?: current.messages[at].timestamp) }
                    val messages = current.messages.subList(0, at) + added + listOfNotNull(gap) + current.messages.subList(at + 1, current.messages.size)
                    current.copy(
                        messages = withoutTranscriptEchoes(withoutDuplicateResets(messages)),
                        gapCursors = read.cursor?.let { current.gapCursors + (gapId to it) } ?: (current.gapCursors - gapId),
                        loadingGap = null,
                    )
                }
            }
        }
    }

    /** 読み切れなかった継ぎ目の行（目印ごとに 1 つ。時刻は直前に読めたメッセージに合わせる）。 */
    private fun historyGap(id: String, after: Long) = ChatMessage(
        id = id,
        role = ChatMessage.Role.SYSTEM,
        parts = emptyList(),
        timestamp = after,
        runId = null,
        isError = false,
        truncated = false,
        notice = SystemNotice.HistoryGap,
    )

    private suspend fun olderPage(cursor: String?, indexBase: Int): OlderPage {
        if (cursor != null) {
            val root = runCatching {
                gateway.request("chat.history", buildJsonObject {
                    put("sessionKey", sessionKey)
                    put("agentId", agentId)
                    put("cursor", cursor)
                    put("limit", OLDER_PAGE_LIMIT)
                }).asObject()
            }.getOrNull()
            if (root != null && root.bool("windowReset") != true) return OlderPage(parseMessages(root, indexBase), root.string("olderCursor"))
        }
        // 目印が使えない: いちばん古いメッセージを指定して前後を読み、それより前だけ使う
        val current = _state.value
        val oldest = current.messages.firstOrNull { !it.id.startsWith(FALLBACK_ID_PREFIX) }
            ?: error("no anchor for older history")
        val root = gateway.request("chat.history", buildJsonObject {
            put("sessionKey", sessionKey)
            put("agentId", agentId)
            put("messageId", oldest.id)
            current.sessionId?.let { put("sessionId", it) }
            put("limit", OLDER_PAGE_LIMIT)
        }).asObject()
        val parsed = parseMessages(root, indexBase)
        val at = parsed.indexOfFirst { it.id == oldest.id }
        return OlderPage(if (at >= 0) parsed.take(at) else emptyList(), root?.string("olderCursor"))
    }

    /** 古い方へ読んだページの数（目印の無い行の仮の ID が、ページどうしで重ならないように）。 */
    private var olderPages = 0

    private fun parseMessages(root: JsonObject?, indexBase: Int): List<ChatMessage> =
        root?.array("messages").orEmpty()
            .mapIndexedNotNull { i, el -> Parse.message(el as? JsonObject ?: return@mapIndexedNotNull null, indexBase + i) }
            .filter { it.parts.isNotEmpty() || it.modelChange != null }

    /**
     * 生成中の文から、もう会話の記録に入った部分を除く。生成中の文は実行全体の文をつないだもの（途中の一言 + 続き）なので、
     * この実行で記録されたエージェントの文を、先頭から順に取り除く（Control UI と同じく二重に出さない）。
     */
    private fun withoutCommitted(text: String, runId: String, messages: List<ChatMessage>): String {
        val byRun = messages.filter { it.role == ChatMessage.Role.ASSISTANT && it.runId == runId }
        // 記録に runId が無いときは、最後の利用者のメッセージより後の文
        val replies = byRun.ifEmpty { messages.takeLastWhile { it.role != ChatMessage.Role.USER }.filter { it.role == ChatMessage.Role.ASSISTANT } }
            .map { it.text.trim() }
            .filter(String::isNotEmpty)
        var rest = text.trimStart()
        for (reply in replies) {
            if (rest.startsWith(reply)) rest = rest.removePrefix(reply).trimStart()
        }
        return if (rest.length == text.trimStart().length) text else rest
    }

    /** 連続する通知をまとめて取り直す。 */
    private fun scheduleRefresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(REFRESH_DEBOUNCE_MS)
            refreshHistory()
        }
    }

    private fun onEvent(event: GatewayEvent) {
        val payload = event.payload.asObject() ?: return
        val key = payload.string("sessionKey") ?: payload.string("key") ?: payload.obj("session")?.string("key")
        if (event.name == "agent") {
            if (key != null && key != sessionKey) return
            if (payload.string("agentId")?.let { it != agentId } == true) return
            if (payload.string("stream") == "compaction") {
                onCompactionEvent(payload, keyed = key != null)
                return
            }
            val usage = parseRunOutputUsage(payload) ?: return
            _state.update { current ->
                if (key == null && usage.runId != current.activeRunId) current
                else current.copy(
                    activeRunId = current.activeRunId ?: usage.runId.takeIf { current.running },
                    usageByRun = current.usageByRun.withUsage(usage),
                )
            }
            return
        }
        if (key != sessionKey) return
        when (event.name) {
            "chat" -> onChatEvent(payload)
            "session.message" -> scheduleRefresh()
            // ほかの画面（Control UI・別の端末）で付けた・外したリアクション
            "session.reaction" -> {
                val messageId = payload.string("messageId") ?: return
                val list = Parse.reactions(kotlinx.serialization.json.JsonArray(payload.array("reactions")))
                _state.update { it.copy(reactions = it.reactions.withReactions(messageId, list)) }
            }
            // ツールの実行の途中経過。今のツール名を出し、確定した行は履歴から取り直す
            "session.tool" -> {
                val data = payload.obj("data")
                val name = listOf("name", "toolName", "tool").firstNotNullOfOrNull { data?.string(it) ?: payload.string(it) }
                val runId = payload.string("runId") ?: data?.string("runId")
                _state.update {
                    if (!it.running || (runId != null &&
                            (runId in it.completedRunIds || (it.activeRunId != null && it.activeRunId != runId)))) return@update it
                    it.copy(
                        running = true,
                        runStartedAt = it.runStartedAt ?: System.currentTimeMillis(),
                        activity = name?.let(RunActivity::Tool) ?: it.activity,
                    )
                }
                scheduleRefresh()
            }
            "sessions.changed" -> scheduleRefresh()
        }
    }

    /**
     * コンテキストの圧縮の始まりと終わり（`stream = compaction`、data.phase = start / end）。
     * 実行中の考え中の表示を「圧縮しています」に替え、終われば戻す。要約は履歴の取り直しで区切りとして入る。
     */
    private fun onCompactionEvent(payload: JsonObject, keyed: Boolean) {
        val runId = payload.string("runId")
        val phase = payload.obj("data")?.string("phase")
        _state.update {
            if (!it.running || (runId != null && runId in it.completedRunIds)) return@update it
            if (!keyed && runId != it.activeRunId) return@update it
            when (phase) {
                "start" -> it.copy(activity = RunActivity.Compacting)
                "end" -> if (it.activity == RunActivity.Compacting) it.copy(activity = null) else it
                else -> it
            }
        }
        if (phase == "end") scheduleRefresh()
    }

    /** chat の流れ（`ref-schema/logs-chat.ts` の ChatEvent）。 */
    private fun onChatEvent(payload: JsonObject) {
        val runId = payload.string("runId") ?: return
        when (payload.string("state")) {
            "status" -> _state.update {
                if (runId in it.completedRunIds) return@update it
                it.copy(
                    running = true,
                    runStartedAt = it.runStartedAt ?: System.currentTimeMillis(),
                    activity = if (it.activity == RunActivity.Compacting) it.activity
                        else payload.string("phase")?.let(RunActivity::Phase) ?: it.activity,
                    activeRunId = runId,
                )
            }
            "delta" -> _state.update { current ->
                if (runId in current.completedRunIds) return@update current
                val snapshot = (payload["message"] as? JsonObject)?.let { Parse.contentParts(it["content"]) }
                    ?.filterIsInstance<MessagePart.Text>()?.joinToString("\n\n") { it.markdown }
                val deltaText = payload.string("deltaText").orEmpty()
                val base = current.live?.takeIf { it.runId == runId }?.text.orEmpty()
                val text = when {
                    snapshot != null -> snapshot
                    payload.bool("replace") == true -> deltaText
                    else -> base + deltaText
                }.let { text -> withoutCommitted(text, runId, current.messages) }
                current.copy(
                    live = LiveRun(runId, text),
                    activeRunId = runId,
                    running = true,
                    runStartedAt = current.runStartedAt ?: System.currentTimeMillis(),
                    activity = null,
                )
            }
            "final", "aborted", "error" -> {
                _state.update {
                    if (runId in it.completedRunIds) return@update it
                    val completed = it.copy(completedRunIds = (it.completedRunIds + runId).takeLast(COMPLETED_RUN_LIMIT))
                    if (it.activeRunId != null && it.activeRunId != runId) return@update completed
                    completed.copy(
                        running = false,
                        runStartedAt = null,
                        activeRunId = null,
                        activity = null,
                        error = if (payload.string("state") == "error") payload.string("errorMessage") else it.error,
                    )
                }
                scope.launch {
                    refreshHistory()
                    _state.update { if (it.live?.runId == runId) it.copy(live = null) else it }
                }
            }
        }
    }

    /**
     * 送信。待たずに次々送れる（steer: 実行中なら今の実行に差し込み、止まっていれば新しく始める）。
     * 実行中に送ったものは「受け付け待ち」に出し、会話に取り込まれるまでキャンセルできる。
     * 止まっているときは利用者のメッセージをすぐ会話に加える（FR-021）。確定は履歴の取り直しで行う。
     */
    suspend fun send(text: String, images: List<OutgoingImage>, idempotencyKey: String) {
        // 検索で飛んだ先を見ているときは、最新の末尾に戻ってから送る（送った文を古い窓に足さない）
        returnToLatest()
        val queuedBehindRun = _state.value.running
        val optimistic = ChatMessage(
            id = "local-$idempotencyKey",
            role = ChatMessage.Role.USER,
            parts = buildList {
                if (text.isNotBlank()) add(MessagePart.Text(text))
                images.filter { it.isImage }.forEach { add(MessagePart.Image(null, it.base64, it.mimeType)) }
            },
            timestamp = System.currentTimeMillis(),
            runId = idempotencyKey,
            isError = false,
            truncated = false,
        )
        _state.update {
            if (queuedBehindRun) it.copy(pending = it.pending + PendingInput(idempotencyKey, text, local = true, hasAttachments = images.isNotEmpty(), parts = optimistic.parts), error = null)
            else it.copy(
                messages = it.messages + optimistic, activeRunId = idempotencyKey, running = true, runStartedAt = System.currentTimeMillis(),
                // CLI の圧縮は進みの通知が来ないので、`/compact` を送った時点で圧縮中にする
                activity = if (isCompactCommand(text)) RunActivity.Compacting else null,
                error = null,
            )
        }
        try {
            gateway.request("chat.send", buildJsonObject {
                put("sessionKey", sessionKey)
                put("agentId", agentId)
                put("message", text)
                put("idempotencyKey", idempotencyKey)
                put("queueMode", "steer")
                if (images.isNotEmpty()) {
                    put("attachments", buildJsonArray {
                        images.forEach { img ->
                            add(buildJsonObject {
                                put("type", if (img.isImage) "image" else "file")
                                put("mimeType", img.mimeType)
                                img.fileName?.let { put("fileName", it) }
                                put("content", img.base64)
                            })
                        }
                    })
                }
            })
            if (queuedBehindRun) scheduleRefresh()
        } catch (e: Exception) {
            _state.update { s ->
                s.copy(
                    messages = s.messages.filterNot { it.id == optimistic.id },
                    pending = s.pending.filterNot { it.runId == idempotencyKey },
                    running = if (queuedBehindRun) s.running else false,
                    error = e.message,
                )
            }
            throw e
        }
    }

    /** 受け付け待ちの送信を取り消す（Control UI と同じく chat.abort に discardPendingInput を付ける）。 */
    suspend fun cancelPending(runId: String): Boolean = try {
            val result = gateway.request("chat.abort", buildJsonObject {
                put("sessionKey", sessionKey)
                put("agentId", agentId)
                put("runId", runId)
                put("discardPendingInput", true)
            }).asObject()
            val withdrawn = result?.bool("aborted") == true && result.array("runIds")?.contains(kotlinx.serialization.json.JsonPrimitive(runId)) == true
            if (withdrawn) _state.update { s -> s.copy(pending = s.pending.filterNot { it.runId == runId }) }
            withdrawn
        } finally {
            refreshHistory()
        }

    /**
     * 中断。今動いている実行だけを止め、待っている送信は残す（止めたあとに順に送られる。Claude Code と同じ）。
     * runId を付けない chat.abort は待っている送信まで取り消すので、実行の ID が分かるときは必ず付ける
     * （docs/concepts/queue.md）。分からないとき（ほかの端末で始まった実行を拾えていない）だけ会話ごと止める。
     */
    suspend fun abort() {
        val runId = _state.value.activeRunId
        gateway.request("chat.abort", buildJsonObject {
            put("sessionKey", sessionKey)
            put("agentId", agentId)
            runId?.let { put("runId", it) }
        })
    }

    /** 省略された長い応答の全文（`chat.message.get`）。 */
    suspend fun fullMessage(messageId: String): ChatMessage? =
        gateway.request("chat.message.get", buildJsonObject {
            put("sessionKey", sessionKey)
            put("agentId", agentId)
            put("messageId", messageId)
        }).asObject()?.obj("message")?.let { Parse.message(it, 0) }

    private fun keyParams() = buildJsonObject {
        put("key", sessionKey)
        put("agentId", agentId)
    }

    private companion object {
        const val HISTORY_LIMIT = 200
        /** 日次リセットの向こう側で、目印から前の記録の終わりまで読み進めるページ数の上限。 */
        /** 目印から前の記録の終わりまで読むページの上限（100 件ずつ。届かなければ継ぎ目の行を置く）。 */
        const val BRIDGE_NEWER_PAGES = 20
        /** 継ぎ目の行の ID の頭（Gateway の ID と重ならない）。 */
        const val HISTORY_GAP_ID_PREFIX = "gap:"
        /** 継ぎ目の続きの印の頭（newerCursor から / メッセージの次から）。 */
        const val CONT_CURSOR = "c:"
        const val CONT_MESSAGE = "m:"
        /** 古い方へ 1 回に読む件数。 */
        const val OLDER_PAGE_LIMIT = 100
        /** 検索で飛ぶとき、窓に切り替える前に古い方へ読み足してみるページ数。 */
        const val JUMP_OLDER_PAGES = 3
        /** 見えない行だけのページを続けて読む上限（目印がある限り続ける決まりだが、際限なく回さない）。 */
        const val OLDER_EMPTY_PAGES = 5
        /** 目印の無い行の仮の ID の位置を、ページごとにずらす幅。 */
        const val OLDER_INDEX_STRIDE = 100_000
        /** 目印の無い行の仮の ID の頭（Parse.message）。 */
        const val FALLBACK_ID_PREFIX = "i"
        const val REFRESH_DEBOUNCE_MS = 250L
        const val COMPLETED_RUN_LIMIT = 32
    }
}

/** 会話を key ごとに 1 つだけ持つ（画面の再生成で作り直さない）。 */
class ChatRepository(
    private val gateway: GatewayClient,
    private val scope: CoroutineScope,
    private val bridgeStore: HistoryBridgeStore = NoHistoryBridges,
) {
    private val sessions = mutableMapOf<String, ChatSession>()

    @Synchronized
    fun session(sessionKey: String, agentId: String): ChatSession =
        sessions.getOrPut(sessionKey) { ChatSession(gateway, scope, sessionKey, agentId, bridgeStore) }.also { if (background) it.pause() }

    private var background = false

    /** アプリの前後の切り替え（spec 006 FR-004）。 */
    @Synchronized
    fun setBackground(background: Boolean) {
        this.background = background
        sessions.values.forEach { if (background) it.pause() else it.resume() }
    }
}

/** `/compact`（指示付きも）を送ったか。 */
internal fun isCompactCommand(text: String): Boolean = text.trim().let { it == "/compact" || it.startsWith("/compact ") }


/**
 * 古い分を読み足した一覧に、取り直した末尾の窓をつなぐ。窓の先頭（目印のある最初の行）が今の一覧にあれば、
 * その手前までの今の一覧 + 窓。無ければ null（つながらないので末尾だけに戻す）。
 */
internal fun mergeTail(current: List<ChatMessage>, tail: List<ChatMessage>): List<ChatMessage>? {
    val first = tail.firstOrNull { !it.id.startsWith("i") } ?: return null
    val at = current.indexOfFirst { it.id == first.id }
    if (at < 0) return null
    val tailIds = tail.mapTo(HashSet()) { it.id }
    return current.subList(0, at).filterNot { it.id in tailIds } + tail
}

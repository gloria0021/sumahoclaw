package jp.miyavi.android.sumahoclaw.core.notify

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.AgentAvatarBitmaps
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKey
import jp.miyavi.android.sumahoclaw.core.data.ApprovalsRepository
import jp.miyavi.android.sumahoclaw.core.data.Parse
import jp.miyavi.android.sumahoclaw.core.data.PendingApproval
import jp.miyavi.android.sumahoclaw.core.data.SessionSummary
import jp.miyavi.android.sumahoclaw.core.data.SessionsRepository
import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.array
import jp.miyavi.android.sumahoclaw.core.gateway.asObject
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.settings.NotificationSettings
import jp.miyavi.android.sumahoclaw.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * 通知のまとめ役（spec 006）。アプリ全体の出来事を見て、応答の完了・承認待ち・自動化の失敗を通知し、常駐を始める・止める。
 * 接続は既存の GatewayClient をそのまま使う（新しい接続を作らない。plan Summary）。
 */
internal class Notifier(
    private val context: Context,
    private val gateway: GatewayClient,
    private val sessions: SessionsRepository,
    private val approvals: ApprovalsRepository,
    private val settings: SettingsStore,
    val foreground: ForegroundState,
    private val scope: CoroutineScope,
    private val avatars: AgentAvatarBitmaps,
    /** 自分用ビルド（即時通知あり）。常時接続の設定を無視し、常駐もしない（FCM で届くため。spec 011。マスター指定 2026-12-06）。 */
    private val pushBuild: Boolean = false,
) {
    private val alwaysOn = settings.notifications.map { it.enabled && it.backgroundConnection && !pushBuild }

    val center = NotificationCenter(context)
    private val notified = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    @Volatile private var config = NotificationSettings()
    /** 会話ごとの「実行中か」（前の状態が無い会話では完了としない）。 */
    private val running = ConcurrentHashMap<String, Boolean>()
    /** ジョブごとの「結果を届けない」か（ジョブの id → 調べた時刻と答え）。届け方はめったに変わらないので少し覚える。 */
    private val silentJobs = ConcurrentHashMap<String, Pair<Long, Boolean>>()
    private val shownApprovals = mutableSetOf<ApprovalKey>()
    /** 通知のボタンで決めて、結果を出している承認（一覧から消えても結果の通知は消さない）。 */
    val decidedApprovals: MutableSet<ApprovalKey> = ConcurrentHashMap.newKeySet()
    private val shownFailures = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var wantService = false
    /** 常駐が要るか（通知と裏での接続がオンで、接続情報がある）。端末の起動で待つのに使う。 */
    private val serviceWanted = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** 一時的に接続を保つ借り（即時通知を受けたとき・通知のボタンで決定を送るとき。spec 011 research R9）。 */
    private val leases = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** 応答の通知の「確かめて・出して・印を付ける」を 1 つずつにする（006 と即時通知が同時に同じ応答を出さない）。 */
    private val replyLock = kotlinx.coroutines.sync.Mutex()

    /** 休んでいた接続を前に戻ってつなぎ直した。このつなぎ直しでは、裏にいたあいだに終わった応答を通知しない（未読の点で分かる）。 */
    @Volatile private var quietCatchUp = false

    /**
     * @param busy 裏でも接続を保つ用事があるか（ダウンロード中など。リンクが接続に紐付く）。
     */
    fun start(busy: Flow<Boolean> = flowOf(false)) {
        scope.launch { settings.notifications.collect { config = it } }
        scope.launch {
            gateway.events.collect { event ->
                when (event.name) {
                    "sessions.changed" -> (event.payload as? JsonObject)?.obj("session")?.let { Parse.session(it) }?.let(::onSession)
                    "cron" -> automationFailure(event.payload as? JsonObject)?.let(::onAutomationFailure)
                }
            }
        }
        // つなぎ直したら、切れていたあいだに終わった応答を補う（FR-005）
        scope.launch {
            var connectedBefore = false
            gateway.state.map { it is ConnectionState.Connected }.distinctUntilChanged().collect { connected ->
                if (connected && connectedBefore) catchUp(notify = !quietCatchUp)
                if (connected) {
                    connectedBefore = true
                    quietCatchUp = false
                }
            }
        }
        // 常時接続がオフのとき: 裏に回ってしばらくしたら接続を休み、前に戻ったらつなぎ直す（電池のため。マスター指定 2026-11-26）。
        // 切り替えた直後に届く応答は通知できるよう少し待つ。承認待ちがある・ダウンロード中は、通知のボタンや続きが効くよう保つ
        scope.launch {
            val keep = combine(
                foreground.inForeground,
                alwaysOn,
                approvals.requests.map { it.isNotEmpty() },
                busy,
                leases.map { it > 0 },
            ) { fg, always, approving, working, leased -> (fg || always || approving || working || leased) to fg }
            // 待つのは前から裏へ移ったときだけ。承認やダウンロードが裏で片付いたときは、すぐ休む（CJ レビュー 2026-11-26）
            // 最後に前から裏へ移った時刻（単調な時計）。途中で別の条件が変わっても、猶予はそこから数える
            var wasForeground = false
            var leftForegroundAt = Long.MIN_VALUE / 2
            combine(keep, gateway.state.map { it == ConnectionState.Paused }) { (k, fg), paused -> Triple(k, fg, paused) }
                .distinctUntilChanged()
                .collectLatest { (k, fg, paused) ->
                    if (wasForeground && !fg) leftForegroundAt = android.os.SystemClock.elapsedRealtime()
                    wasForeground = fg
                    when {
                        k && paused -> {
                            quietCatchUp = true
                            gateway.resumeFromPause()
                        }
                        !k && !paused -> {
                            val remaining = BACKGROUND_GRACE_MS - (android.os.SystemClock.elapsedRealtime() - leftForegroundAt)
                            if (remaining > 0) delay(remaining)
                            gateway.pause()
                        }
                    }
                }
        }
        // 画面で開いた会話の応答の通知は消す
        scope.launch {
            combine(foreground.inForeground, foreground.openSessionKey) { fg, key -> key.takeIf { fg } }.collect { key ->
                key?.let { center.cancel(NotificationCenter.replyId(it)) }
            }
        }
        // 承認待ち: アプリが裏にあるあいだだけ通知する（前ではアプリ全体のシートが出る）
        scope.launch(Dispatchers.Main.immediate) {
            combine(approvals.requests, foreground.inForeground) { list, fg -> list to fg }.collect { (list, fg) -> syncApprovals(list, fg) }
        }
        // 常駐: オンで、接続情報があるあいだ（FR-001・003）
        scope.launch {
            combine(alwaysOn, gateway.state.map { it !is ConnectionState.NotConfigured && it !is ConnectionState.Disconnected }) { on, configured -> on && configured }
                .distinctUntilChanged()
                .collect { want ->
                    wantService = want
                    serviceWanted.value = want
                    if (want) startService() else context.stopService(Intent(context, ConnectionService::class.java))
                }
        }
    }

    /**
     * 接続を借りて [block] を行う（休んでいればつなぎ直す）。[timeoutMs] までにつながらなければ、[block] を行わず null。
     * 借りは [block] が終わるまで保ち、終われば返す（ほかの条件が無ければ 006 の方針どおり接続を休む）。
     */
    suspend fun <T> withConnection(timeoutMs: Long, block: suspend () -> T): T? {
        leases.update { it + 1 }
        try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { gateway.state.first { it is ConnectionState.Connected } } ?: return null
            return block()
        } finally {
            leases.update { it - 1 }
        }
    }

    // ---- 即時通知（spec 011）。種類ごとのオン・オフと開いている会話の判定は 006 と同じ ----

    /**
     * 今の通知の設定。即時通知で裏から起きた直後は、設定を読み込む前の既定値（[config]）が残っているので、保存先から読み直す（spec 011）。
     */
    suspend fun currentConfig(): NotificationSettings = settings.notifications.first().also { config = it }

    /**
     * 本文を解いた応答の通知（spec 011）。同じ応答は 006 と同じ印で重ねて出さない。印は表示し終えてから付ける
     * （先に付けると、FCM で起きたプロセスが表示の前に止められたとき、二度と出ない。CJ レビュー 2026-12-06）。
     */
    suspend fun showPushReply(agentId: String?, sessionKey: String, content: jp.miyavi.android.sumahoclaw.core.push.ReplyContent) {
        val config = currentConfig()
        if (!config.enabled || !wantsReply(sessionKey) || foreground.isViewing(sessionKey)) return
        val id = agentId ?: return showPushPlaceholder(jp.miyavi.android.sumahoclaw.core.push.PushKind.REPLY, sessionKey, null)
        replyLock.withLock {
            if (content.replyId != null && notified.getString(sessionKey, null) == content.replyId) return
            val agentName = content.agentName ?: sessions.agents.value.agents.firstOrNull { it.id == id }?.name ?: context.getString(R.string.notify_agent_fallback)
            val text = if (content.imageOnly) context.getString(R.string.notify_reply_image) else content.text
            center.showReply(id, agentName, sessionKey, content.sessionTitle ?: context.getString(R.string.session_untitled), text, avatarOrNull(id))
            content.replyId?.let { notified.edit().putString(sessionKey, it).commit() }
        }
    }

    /** 本文を解いた承認の通知（ボタン付き。spec 011）。つながない。ボタンを押したときに受け手がつないで送る。 */
    suspend fun showPushApproval(content: jp.miyavi.android.sumahoclaw.core.push.ApprovalContent) {
        val config = currentConfig()
        if (!config.enabled || !config.notifyApprovals || foreground.inForeground.value) return
        val item = content.approval
        if (item.expiresAt <= System.currentTimeMillis()) return
        center.showApproval(item, content.agentName, content.sessionTitle, item.agentId?.let { avatarOrNull(it) })
    }

    suspend fun showPushAutomationFailure(failure: AutomationFailure) {
        currentConfig()
        onAutomationFailure(failure)
    }

    /**
     * この会話の応答を通知するか。普段の会話は「応答の完了」、自動化（ジョブ）の会話は「自動化」で決める（互いに独立。
     * マスター指定 2026-12-09。見回りのたびに鳴っていた。自動化は応答と失敗を 1 つのスイッチにまとめた。マスター指定 2026-12-10）。
     * 自動化の会話は、記録の印（`createdVia: cron`）か会話のキー（`agent:<id>:cron:…`）で見分ける（即時通知はキーしか届かない）
     */
    fun wantsReply(sessionKey: String, automation: Boolean = false): Boolean {
        val job = automation || jp.miyavi.android.sumahoclaw.core.data.isAutomationSessionKey(sessionKey)
        return if (job) config.notifyAutomation else config.notifyReplies
    }

    /** 種類ごとの通知がオンか（受け取ったときに、つなぐ前に確かめる。spec 011）。 */
    suspend fun wants(kind: jp.miyavi.android.sumahoclaw.core.push.PushKind): Boolean {
        val config = currentConfig()
        if (!config.enabled) return false
        return when (kind) {
            // どちらの応答かは会話のキーで [wantsReply] が決める
            jp.miyavi.android.sumahoclaw.core.push.PushKind.REPLY -> config.notifyReplies || config.notifyAutomation
            jp.miyavi.android.sumahoclaw.core.push.PushKind.APPROVAL -> config.notifyApprovals
            jp.miyavi.android.sumahoclaw.core.push.PushKind.AUTOMATION_FAILURE -> config.notifyAutomation
            else -> true
        }
    }

    /** 本文を解けず、Gateway からも取れなかったときの題だけの通知（spec 011 FR-022）。 */
    fun showPushPlaceholder(kind: jp.miyavi.android.sumahoclaw.core.push.PushKind, ref: String, agentId: String?) {
        if (!config.enabled) return
        when (kind) {
            jp.miyavi.android.sumahoclaw.core.push.PushKind.REPLY -> if (wantsReply(ref) && !foreground.isViewing(ref)) center.showPlaceholder(kind, ref, agentId)
            jp.miyavi.android.sumahoclaw.core.push.PushKind.APPROVAL -> if (config.notifyApprovals && !foreground.inForeground.value) center.showPlaceholder(kind, ref, agentId)
            jp.miyavi.android.sumahoclaw.core.push.PushKind.AUTOMATION_FAILURE -> if (config.notifyAutomation && !foreground.inForeground.value) center.showPlaceholder(kind, ref, agentId)
            else -> Unit
        }
    }

    /** 本文を解けなかった応答を、Gateway から取って 006 と同じ道で通知する（つながっているときに呼ぶ）。 */
    suspend fun notifyReplyFromGateway(sessionKey: String, timeoutMs: Long): ReplyResult {
        val rows = runCatching {
            gateway.request("sessions.list", buildJsonObject { put("limit", CATCH_UP_LIMIT) }, timeoutMs).asObject()?.array("sessions").orEmpty()
        }.getOrNull() ?: return ReplyResult.FAILED
        val session = rows.mapNotNull { (it as? JsonObject)?.let(Parse::session) }.firstOrNull { it.key == sessionKey } ?: return ReplyResult.FAILED
        return notifyReply(session, timeoutMs)
    }

    /**
     * 自動化の会話で、そのジョブの届け方が none（結果をどこにも届けない）か。ジョブを読めなければ false（今までどおり通知する）。
     */
    private suspend fun isSilentAutomation(sessionKey: String, timeoutMs: Long): Boolean {
        val jobId = automationJobId(sessionKey) ?: return false
        val now = android.os.SystemClock.elapsedRealtime()
        silentJobs[jobId]?.takeIf { now - it.first < SILENT_JOB_CACHE_MS }?.let { return it.second }
        val job = runCatching {
            gateway.request("cron.get", buildJsonObject { put("id", jobId) }, timeoutMs).asObject()?.let { it.obj("job") ?: it }
        }.getOrNull() ?: return false
        return isSilentDelivery(job).also { silentJobs[jobId] = now to it }
    }

    /** 応答の通知の結果。SUPPRESSED は決まりで出さなかった（開いている・オフ・通知済み）。FAILED は取れなかった。 */
    enum class ReplyResult { SHOWN, SUPPRESSED, FAILED }

    suspend fun showPushTest() {
        sessions.awaitRosterCache()
        val state = sessions.agents.value
        val agent = state.agents.firstOrNull { it.id == state.defaultId } ?: state.agents.firstOrNull()
        center.showTest(agent?.id, agent?.name, agent?.let { avatarOrNull(it.id) }, push = true)
    }

    /** アプリが前に来た・端末が起動した（裏からは常駐を始められないので、ここで始め直す）。 */
    fun ensureService() {
        if (wantService) startService()
    }

    /**
     * 端末の起動（BOOT_COMPLETED）で常駐を始める。起動直後は接続情報の読み出し（暗号化した保存先）と設定の読み込みが
     * 終わっておらず、まだ「要らない」に見える。決まるまで [timeoutMs] だけ待ってから始める（起動の知らせを受けているあいだは
     * 裏からでも connectedDevice の常駐を始められる）。接続情報が無ければ、待ち切って何もしない。
     */
    suspend fun startServiceAfterBoot(timeoutMs: Long) {
        val want = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { serviceWanted.first { it } } ?: false
        if (want) startService()
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, ConnectionService::class.java))
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // 裏からは始められない。次に前に来たときに ensureService で始める
        } catch (_: IllegalStateException) {
        }
    }

    private fun onSession(session: SessionSummary, notify: Boolean = true) {
        val was = running.put(session.key, session.running)
        if (notify && isRunCompleted(was, session.running)) scope.launch { notifyReply(session) }
    }

    private suspend fun catchUp(notify: Boolean) {
        val rows = runCatching {
            gateway.request("sessions.list", buildJsonObject { put("limit", CATCH_UP_LIMIT) }).asObject()?.array("sessions").orEmpty()
        }.getOrNull() ?: return
        rows.mapNotNull { (it as? JsonObject)?.let(Parse::session) }.forEach { onSession(it, notify) }
    }

    private suspend fun notifyReply(session: SessionSummary, timeoutMs: Long = GatewayClient.DEFAULT_REQUEST_TIMEOUT_MS): ReplyResult {
        if (!config.enabled || !wantsReply(session.key, session.isAutomation) || foreground.isViewing(session.key)) return ReplyResult.SUPPRESSED
        // 結果を届けない（届け方 none）ジョブの実行は、会話に出ないのと同じく通知もしない（マスター指摘 2026-12-12）
        if (isSilentAutomation(session.key, timeoutMs)) return ReplyResult.SUPPRESSED
        val agentId = session.agentId ?: return ReplyResult.FAILED
        val messages = runCatching {
            gateway.request("chat.history", buildJsonObject {
                put("sessionKey", session.key)
                put("agentId", agentId)
                put("limit", HISTORY_LIMIT)
            }, timeoutMs).asObject()?.array("messages").orEmpty()
        }.getOrNull()?.mapIndexedNotNull { i, el -> (el as? JsonObject)?.let { Parse.message(it, i) } } ?: return ReplyResult.FAILED
        val reply = replyToNotify(messages) ?: return ReplyResult.FAILED
        // 同じ応答は重ねて出さない（つなぎ直し・プロセスの再起動を越えて。即時通知と同じ印。印は表示し終えてから付ける）
        replyLock.withLock {
            if (notified.getString(session.key, null) == reply.id) return ReplyResult.SUPPRESSED
            if (foreground.isViewing(session.key)) return ReplyResult.SUPPRESSED
            val agentName = sessions.agents.value.agents.firstOrNull { it.id == agentId }?.name ?: context.getString(R.string.notify_agent_fallback)
            center.showReply(
                agentId = agentId,
                agentName = agentName,
                sessionKey = session.key,
                title = session.title ?: context.getString(R.string.session_untitled),
                text = notificationText(reply, context.getString(R.string.notify_reply_image)),
                avatar = avatarOrNull(agentId),
            )
            notified.edit().putString(session.key, reply.id).commit()
        }
        return ReplyResult.SHOWN
    }

    private fun syncApprovals(list: List<PendingApproval>, inForeground: Boolean) {
        val keys = list.map { it.key }.toSet()
        // 一覧から消えた（ほかで決まった・期限切れ）ものは消す。ボタンで決めたものは結果を残す
        (shownApprovals - keys).forEach { key ->
            if (key !in decidedApprovals) center.cancelApproval(key)
            shownApprovals.remove(key)
        }
        if (inForeground || !config.enabled || !config.notifyApprovals) {
            shownApprovals.forEach(center::cancelApproval)
            shownApprovals.clear()
            return
        }
        list.filter { it.key !in shownApprovals }.forEach { item ->
            val agentName = item.agentId?.let { id -> sessions.agents.value.agents.firstOrNull { it.id == id }?.name }
            val sessionTitle = item.sessionKey?.let { sessions.find(it)?.title }
            shownApprovals += item.key
            scope.launch(Dispatchers.Main.immediate) {
                val face = item.agentId?.let { avatar(it) }
                // 顔を読むあいだに解決されていたら出さない
                if (item.key in shownApprovals) center.showApproval(item, agentName, sessionTitle, face)
            }
        }
    }

    /** テスト通知。本物の応答の通知と同じ形で、既定のエージェント（無ければ先頭）の顔と名前で出す。 */
    fun showTest() {
        if (!config.enabled) return
        val state = sessions.agents.value
        val agent = state.agents.firstOrNull { it.id == state.defaultId } ?: state.agents.firstOrNull()
        scope.launch(Dispatchers.Main.immediate) {
            center.showTest(agent?.id, agent?.name, agent?.let { avatar(it.id) })
        }
    }

    /** エージェントの顔を丸く切った画像（通知の大きなアイコン）。読めなければ null（通知は顔なしで出す）。 */
    /** 顔の画像。待ちきれなければ省く（通知を出すのを顔の読み込みで待たせない）。 */
    private suspend fun avatarOrNull(agentId: String): android.graphics.Bitmap? =
        kotlinx.coroutines.withTimeoutOrNull(AVATAR_TIMEOUT_MS) { avatar(agentId) }

    private suspend fun avatar(agentId: String): android.graphics.Bitmap? {
        // 即時通知で裏から起きた直後は、手元の控えの一覧をまだ読んでいない（読み終えるまで待つ。spec 011）
        sessions.awaitRosterCache()
        return avatars.load(sessions.agents.value.agents.firstOrNull { it.id == agentId }, AVATAR_PX, circle = true)
    }

    private fun onAutomationFailure(failure: AutomationFailure) {
        if (!config.enabled || !config.notifyAutomation || foreground.inForeground.value) return
        if (!shownFailures.add("${failure.jobId}:${failure.runAt}")) return
        center.showAutomationFailure(failure)
    }

    private companion object {
        const val PREFS = "notified_replies"
        const val HISTORY_LIMIT = 6
        const val SILENT_JOB_CACHE_MS = 10 * 60_000L
        const val CATCH_UP_LIMIT = 200
        /** 常時接続がオフのとき、裏に回ってから接続を休むまでの待ち時間（マスター指定 2026-11-26）。 */
        const val BACKGROUND_GRACE_MS = 60_000L
        /** 通知の大きなアイコンの大きさ（端末が縮めて使う）。 */
        const val AVATAR_PX = 192
        /** 顔の画像を待つ上限。FCM の受け取りは約 20 秒で打ち切られうるので短く。 */
        const val AVATAR_TIMEOUT_MS = 3_000L
    }
}

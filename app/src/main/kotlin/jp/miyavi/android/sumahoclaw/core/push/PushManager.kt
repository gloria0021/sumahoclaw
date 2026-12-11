package jp.miyavi.android.sumahoclaw.core.push

import android.content.Context
import jp.miyavi.android.sumahoclaw.core.data.ApprovalsRepository
import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.long
import jp.miyavi.android.sumahoclaw.core.gateway.string
import jp.miyavi.android.sumahoclaw.core.notify.AutomationFailure
import jp.miyavi.android.sumahoclaw.core.notify.Notifier
import jp.miyavi.android.sumahoclaw.core.security.SecretStore
import jp.miyavi.android.sumahoclaw.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 自分用ビルドの即時通知（spec 011）。送り手への登録と、FCM で受けた知らせから通知を出す。
 * ストア版では [PushPlatform.available] が false で、何もしない。
 */
internal class PushManager(
    context: Context,
    private val platform: PushPlatform,
    private val gateway: GatewayClient,
    private val secrets: SecretStore,
    private val identities: DeviceIdentityRepository,
    private val settings: SettingsStore,
    private val notifier: Notifier,
    private val approvals: ApprovalsRepository,
    httpClient: OkHttpClient,
    private val scope: CoroutineScope,
    private val label: String,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    // 転送（3xx）は追わない。追うと、https で確かめた送り手から http へ転送されたときに、鍵の入った登録がそのまま流れる（コードレビュー 2026-12-11）
    private val http = httpClient.newBuilder().callTimeout(HTTP_TIMEOUT_S, TimeUnit.SECONDS).readTimeout(HTTP_TIMEOUT_S, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    /** 送り手ごとの登録・解除を 1 本に並べる（同じ送り手への登録と、裏の解除が入れ違わないように）。 */
    private val senderLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private fun senderLock(base: String) = senderLocks.getOrPut(base) { Mutex() }
    private val lock = Mutex()
    private val _status = MutableStateFlow<PushStatus>(if (platform.available) PushStatus.Waiting else PushStatus.Unavailable)
    val status: StateFlow<PushStatus> = _status.asStateFlow()

    val available: Boolean get() = platform.available

    fun start() {
        if (!platform.available) return
        prefs.getLong(KEY_AT, 0L).takeIf { it > 0 }?.let { _status.value = PushStatus.Registered(it) }
        // 「通知設定」がオンで Gateway につながったら登録する。オフにしたら外す（即時通知だけのスイッチは置かない。マスター指定 2026-12-06）
        scope.launch {
            combine(
                settings.notifications.map { it.enabled }.distinctUntilChanged(),
                gateway.state.map { it is ConnectionState.Connected }.distinctUntilChanged(),
            ) { enabled, connected -> enabled to connected }
                .collectLatest { (enabled, connected) ->
                    val wanted = enabled && notifier.center.permitted()
                    when {
                        !wanted -> {
                            // 解除できるまで記録を残し、つながるたびにやり直す（記録だけ消すと、オフなのに起こされ続ける。CJ レビュー 2026-12-06）
                            if (connected && (prefs.contains(KEY_SENDER) || staleSenders().isNotEmpty())) unregister()
                            _status.value = PushStatus.Off
                        }
                        connected -> register(force = false)
                        _status.value !is PushStatus.Registered -> _status.value = PushStatus.Waiting
                    }
                }
        }
    }

    /** FCM の宛先が変わった。つながっていれば登録し直す（なければ次につながったときに）。 */
    fun onNewToken() {
        if (!platform.available) return
        prefs.edit().remove(KEY_TOKEN).apply()
        scope.launch { if (gateway.state.value is ConnectionState.Connected && wanted()) register(force = true) }
    }

    /** 設定の画面で押したとき。「通知設定」がオフ・許可が無いなら登録しない。 */
    suspend fun registerNow() {
        if (wanted()) register(force = true) else _status.value = PushStatus.Off
    }

    /** 登録してよいか（「通知設定」がオンで、通知の許可がある）。どの入口でも登録の前に確かめる。 */
    private suspend fun wanted(): Boolean = settings.notifications.first().enabled && notifier.center.permitted()

    private suspend fun senderUrl(): String? =
        (settings.pushSenderUrl.first()?.takeIf(String::isNotBlank) ?: defaultSenderUrl(secrets.loadConnection()?.url))?.let(::normalizeSenderUrl)

    private suspend fun register(force: Boolean) = lock.withLock {
        val base = senderUrl() ?: return@withLock fail(PushFailure.NO_SENDER_URL)
        if (!senderTransportSafe(base)) return@withLock fail(PushFailure.INSECURE_SENDER)
        // 送り手を替えたら、前の送り手の登録を外す（外さないと前の Gateway の通知で起こされ続ける）。外すのは新しい登録のあと、裏で
        // （前の送り手が止まっていても、新しい登録を待たせない）。外せなければ覚えて、間を空けてやり直す
        registeredSender()?.takeIf { it != base }?.let { previous ->
            prefs.edit().putStringSet(KEY_STALE, (staleSenders() + previous).take(MAX_STALE).toSet()).remove(KEY_SENDER).remove(KEY_TOKEN)
                .remove(KEY_STALE_NEXT).apply()
        }
        // 前に外そうとしていた送り手に戻ったら、外す予定から除く（登録し直した所を裏で外さない）
        if (base in staleSenders()) prefs.edit().putStringSet(KEY_STALE, staleSenders() - base).apply()
        retireStaleSendersLater()
        val token = platform.token() ?: return@withLock fail(PushFailure.NO_TOKEN)
        val now = System.currentTimeMillis()
        // 同じ宛先・同じ送り手に 1 日以内に登録済みなら、送り直さない
        if (!force && prefs.getString(KEY_TOKEN, null) == token && registeredSender() == base &&
            now - prefs.getLong(KEY_AT, 0L) < REREGISTER_MS
        ) {
            _status.value = PushStatus.Registered(prefs.getLong(KEY_AT, now))
            return@withLock
        }
        _status.value = PushStatus.Registering
        val key = secrets.loadPushKey() ?: PushCrypto.newKey().also { secrets.savePushKey(it) }
        when (val result = senderLock(base).withLock { post(base, SenderAction.REGISTER, token, key) }) {
            null -> {
                prefs.edit().putString(KEY_TOKEN, token).putString(KEY_SENDER, base).putLong(KEY_AT, now).apply()
                _status.value = PushStatus.Registered(now)
            }
            else -> fail(result)
        }
    }

    private suspend fun unregister() = lock.withLock {
        retireStaleSendersLater()
        val base = registeredSender() ?: senderUrl() ?: return@withLock
        // 解除できたときだけ記録を消す。断られた（署名の時刻・Gateway の接続の確かめ）・届かなかったときは残し、つながるたびにやり直す
        // （解除は何度送っても同じ結果。CJ 再レビュー 2026-12-06）
        if (senderLock(base).withLock { post(base, SenderAction.UNREGISTER, null, null) } == null) {
            prefs.edit().remove(KEY_SENDER).remove(KEY_TOKEN).remove(KEY_AT).apply()
        }
    }

    /** 外す予定の送り手（前の版で保存した表記も、比べられる形にそろえて読む）。 */
    private fun staleSenders(): Set<String> = prefs.getStringSet(KEY_STALE, null).orEmpty().mapTo(LinkedHashSet(), ::normalizeSenderUrl)

    /** 今の登録先（同じく、そろえて読む）。 */
    private fun registeredSender(): String? = prefs.getString(KEY_SENDER, null)?.let(::normalizeSenderUrl)

    /**
     * 前に登録していた送り手の登録を、裏で外す。外せたものだけ忘れる（鍵は送らないので、道の安全は問わない）。
     * 外せなかったら [STALE_RETRY_MS] は試さない（止まった送り手に、つながるたびに待たされないように。電池と通信）。
     */
    private fun retireStaleSendersLater() {
        val stale = staleSenders()
        if (stale.isEmpty() || System.currentTimeMillis() < prefs.getLong(KEY_STALE_NEXT, 0L)) return
        prefs.edit().putLong(KEY_STALE_NEXT, System.currentTimeMillis() + STALE_RETRY_MS).apply()
        scope.launch {
            val retired = stale.filter { url ->
                senderLock(url).withLock {
                    // 待っているあいだに、その送り手へ登録し直していたら外さない（外す予定から除かれている）
                    if (url !in staleSenders() || url == registeredSender()) false
                    else post(url, SenderAction.UNREGISTER, null, null) == null
                }
            }.toSet()
            if (retired.isEmpty()) return@launch
            val left = staleSenders() - retired
            prefs.edit().putStringSet(KEY_STALE, left).apply { if (left.isEmpty()) remove(KEY_STALE_NEXT) }.apply()
        }
    }

    /** 送り手にテストの通知を頼む。成功したら true。 */
    suspend fun sendTest(): Boolean {
        val base = senderUrl() ?: return false
        return post(base, SenderAction.TEST, null, null) == null
    }

    /** 送り手の状態（秘密を含まない）。届かなければ reachable = false。 */
    suspend fun senderStatus(): SenderStatus {
        val base = senderUrl() ?: return SenderStatus(false, null, null)
        return withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(senderEndpoint(base, "status")).get().build()).execute().use { response ->
                    val body = response.body.string().takeIf { response.isSuccessful }?.let { Json.parseToJsonElement(it).jsonObject }
                    SenderStatus(body != null, body?.string("gateway"), body?.long("lastEventAt"))
                }
            }.getOrElse { SenderStatus(false, null, null) }
        }
    }

    private fun fail(reason: PushFailure) {
        _status.value = PushStatus.Failed(reason)
    }

    /** 署名した要求を送る。成功なら null、だめなら理由。 */
    private suspend fun post(base: String, action: SenderAction, fcmToken: String?, contentKey: String?): PushFailure? {
        // 鍵と宛先は暗号化された道にだけ送る（呼び出し側で確かめていても、ここでも止める）
        if (contentKey != null && !senderTransportSafe(base)) return PushFailure.INSECURE_SENDER
        val identity = identities.loadOrCreate()
        val signedAt = System.currentTimeMillis()
        val body = buildJsonObject {
            put("v", 1)
            put("deviceId", identity.deviceId)
            put("publicKey", identity.publicKeyBase64Url)
            fcmToken?.let { put("fcmToken", it) }
            contentKey?.let { put("contentKey", it) }
            put("label", label)
            put("signedAt", signedAt)
            put("signature", identity.sign(senderSignedText(action, identity.deviceId, fcmToken, contentKey, signedAt)))
        }
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(senderEndpoint(base, action.path)).post(body.toString().toRequestBody(JSON_TYPE)).build()
                http.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> null
                        response.code == 503 -> PushFailure.GATEWAY_UNAVAILABLE
                        response.code == 403 -> PushFailure.FORBIDDEN
                        else -> PushFailure.SENDER_UNREACHABLE
                    }
                }
            } catch (_: IOException) {
                PushFailure.SENDER_UNREACHABLE
            } catch (_: IllegalArgumentException) {
                PushFailure.NO_SENDER_URL
            }
        }
    }

    // ---- 受け取ったとき（research R9・R13） ----

    /** FCM で受けた知らせを処理する。呼び出し側（FCM のサービス）が待てるあいだに終える。 */
    suspend fun handle(data: Map<String, String>) {
        if (!platform.available) return
        val message = parsePushMessage(data) ?: return
        if (message.kind != PushKind.TEST && message.expired(System.currentTimeMillis())) return
        withTimeoutOrNull(HANDLE_TIMEOUT_MS) { dispatch(message) }
    }

    private suspend fun dispatch(message: PushMessage) {
        when (message.kind) {
            PushKind.TEST -> return if (notifier.wants(PushKind.TEST)) notifier.showPushTest() else Unit
            PushKind.APPROVAL_RESOLVED -> {
                message.approvalKey?.let { notifier.center.cancelPushApproval(it, message.ref) }
                return
            }
            else -> Unit
        }
        // 種類ごとの通知がオフなら、つなぎも解きもしない（CJ レビュー 2026-12-06）
        if (!notifier.wants(message.kind)) return
        // つながっていても捨てない。006 の側が同じ出来事を通知したかは、出来事ごとの印（応答の id・通知の id）で見分ける
        // （つながっているかで捨てると、つなぎ直しの静かな追いつきで出さなかった応答が、どちらからも出ない。CJ レビュー 2026-12-06）
        val plain = decrypt(message)
        when (message.kind) {
            PushKind.REPLY -> {
                val sessionKey = message.sessionKey ?: return
                // 自動化の会話で「自動化の応答」がオフなら、解きもつなぎもしない
                if (!notifier.wantsReply(sessionKey)) return
                val content = plain?.let(::parseReplyContent)
                if (content != null) notifier.showPushReply(message.agentId, sessionKey, content)
                else {
                    // Gateway から取る。取れなかった・時間が尽きたら題だけ出す（題だけの分の時間を残す。CJ 再レビュー 2026-12-06）
                    val result = withTimeoutOrNull(FALLBACK_TIMEOUT_MS) {
                        notifier.withConnection(CONNECT_TIMEOUT_MS) { notifier.notifyReplyFromGateway(sessionKey, FALLBACK_REQUEST_TIMEOUT_MS) }
                    }
                    if (result != Notifier.ReplyResult.SHOWN && result != Notifier.ReplyResult.SUPPRESSED) {
                        notifier.showPushPlaceholder(PushKind.REPLY, sessionKey, message.agentId)
                    }
                }
            }
            PushKind.APPROVAL -> {
                val key = message.approvalKey ?: return
                val content = plain?.let { parseApprovalContent(message, it) }
                if (content != null) {
                    // 本文があれば通知だけ出し、つながない。つなぐのはボタンを押したとき（電池。CJ レビュー 2026-12-06）
                    notifier.showPushApproval(content)
                    return
                }
                // 解けなければ、つないで承認の一覧に入れる（入れば 006 の通知が出て、ボタンが効く）
                val listed = notifier.withConnection(CONNECT_TIMEOUT_MS) {
                    withTimeoutOrNull(LIST_TIMEOUT_MS) { approvals.requests.first { list -> list.any { it.key == key } } } != null
                }
                if (listed != true) notifier.showPushPlaceholder(PushKind.APPROVAL, message.ref, message.agentId)
            }
            PushKind.AUTOMATION_FAILURE -> {
                val jobId = message.jobId ?: return
                val content = plain?.let(::parseAutomationContent)
                if (content != null) {
                    // 実行の時刻は送り手が Gateway から受けたもの（006 と同じ印で重ねない）
                    notifier.showPushAutomationFailure(AutomationFailure(jobId, content.name, message.agentId, content.error, content.runAt ?: message.atMs))
                } else {
                    notifier.showPushPlaceholder(PushKind.AUTOMATION_FAILURE, jobId, message.agentId)
                }
            }
            else -> Unit
        }
    }

    private suspend fun decrypt(message: PushMessage): String? {
        if (!message.supported) return null
        val sealed = message.body ?: return null
        val key = secrets.loadPushKey() ?: return null
        return PushCrypto.decrypt(key, PushCrypto.aad(message), sealed)
    }

    private companion object {
        const val PREFS = "push"
        const val KEY_TOKEN = "registeredToken"
        const val KEY_SENDER = "registeredSender"
        const val KEY_AT = "registeredAt"
        /** 前に登録していて、まだ外せていない送り手。 */
        const val KEY_STALE = "staleSenders"
        /** 外せなかった送り手を次に試す時刻。 */
        const val KEY_STALE_NEXT = "staleSendersNextAt"
        const val STALE_RETRY_MS = 6 * 60 * 60 * 1000L
        const val MAX_STALE = 4
        const val REREGISTER_MS = 24 * 60 * 60 * 1000L
        const val HTTP_TIMEOUT_S = 10L
        /** FCM の受け取りは約 20 秒で打ち切られうる。全体を 15 秒で区切る（research R9）。 */
        const val HANDLE_TIMEOUT_MS = 15_000L
        const val CONNECT_TIMEOUT_MS = 5_000L
        /** 本文を解けなかった応答を Gateway から取る上限（全体の 15 秒のうち、題だけの通知の分を残す）。 */
        const val FALLBACK_TIMEOUT_MS = 11_000L
        const val FALLBACK_REQUEST_TIMEOUT_MS = 3_000L
        const val LIST_TIMEOUT_MS = 4_000L
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

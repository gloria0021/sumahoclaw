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
    private val http = httpClient.newBuilder().callTimeout(HTTP_TIMEOUT_S, TimeUnit.SECONDS).readTimeout(HTTP_TIMEOUT_S, TimeUnit.SECONDS).build()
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
                            if (connected && prefs.contains(KEY_TOKEN)) unregister()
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
        scope.launch { if (gateway.state.value is ConnectionState.Connected) register(force = true) }
    }

    /** 設定の画面を開いたとき・押したとき。 */
    suspend fun registerNow() = register(force = true)

    private suspend fun senderUrl(): String? =
        settings.pushSenderUrl.first()?.takeIf(String::isNotBlank) ?: defaultSenderUrl(secrets.loadConnection()?.url)

    private suspend fun register(force: Boolean) = lock.withLock {
        val base = senderUrl() ?: return@withLock fail(PushFailure.NO_SENDER_URL)
        val token = platform.token() ?: return@withLock fail(PushFailure.NO_TOKEN)
        val now = System.currentTimeMillis()
        // 同じ宛先・同じ送り手に 1 日以内に登録済みなら、送り直さない
        if (!force && prefs.getString(KEY_TOKEN, null) == token && prefs.getString(KEY_SENDER, null) == base &&
            now - prefs.getLong(KEY_AT, 0L) < REREGISTER_MS
        ) {
            _status.value = PushStatus.Registered(prefs.getLong(KEY_AT, now))
            return@withLock
        }
        _status.value = PushStatus.Registering
        val key = secrets.loadPushKey() ?: PushCrypto.newKey().also { secrets.savePushKey(it) }
        when (val result = post(base, SenderAction.REGISTER, token, key)) {
            null -> {
                prefs.edit().putString(KEY_TOKEN, token).putString(KEY_SENDER, base).putLong(KEY_AT, now).apply()
                _status.value = PushStatus.Registered(now)
            }
            else -> fail(result)
        }
    }

    private suspend fun unregister() = lock.withLock {
        val base = prefs.getString(KEY_SENDER, null) ?: senderUrl() ?: return@withLock
        post(base, SenderAction.UNREGISTER, null, null)
        prefs.edit().clear().apply()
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
            PushKind.TEST -> return notifier.showPushTest()
            PushKind.APPROVAL_RESOLVED -> {
                message.approvalKey?.let { notifier.center.cancelPushApproval(it, message.ref) }
                return
            }
            else -> Unit
        }
        // つながっていれば、常駐の側（006）が同じ出来事で通知する（二重にしない。FR-023）
        if (gateway.state.value is ConnectionState.Connected) return
        val plain = decrypt(message)
        when (message.kind) {
            PushKind.REPLY -> {
                val sessionKey = message.sessionKey ?: return
                val content = plain?.let(::parseReplyContent)
                if (content != null) notifier.showPushReply(message.agentId, sessionKey, content)
                else if (notifier.withConnection(CONNECT_TIMEOUT_MS) { notifier.notifyReplyFromGateway(sessionKey) } != true) {
                    notifier.showPushPlaceholder(PushKind.REPLY, sessionKey, message.agentId)
                }
            }
            PushKind.APPROVAL -> {
                val key = message.approvalKey ?: return
                val content = plain?.let { parseApprovalContent(message, it) }
                if (content != null) notifier.showPushApproval(content)
                // つないで承認の一覧に入れる。入れば 006 の方針で接続が保たれ、通知のボタンがそのまま効く
                val listed = notifier.withConnection(CONNECT_TIMEOUT_MS) {
                    withTimeoutOrNull(LIST_TIMEOUT_MS) { approvals.requests.first { list -> list.any { it.key == key } } } != null
                }
                if (content == null && listed != true) notifier.showPushPlaceholder(PushKind.APPROVAL, message.ref, message.agentId)
            }
            PushKind.AUTOMATION_FAILURE -> {
                val jobId = message.jobId ?: return
                val content = plain?.let(::parseAutomationContent)
                if (content != null) {
                    notifier.showPushAutomationFailure(AutomationFailure(jobId, content.name, message.agentId, content.error, message.atMs))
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
        const val REREGISTER_MS = 24 * 60 * 60 * 1000L
        const val HTTP_TIMEOUT_S = 10L
        /** FCM の受け取りは約 20 秒で打ち切られうる。全体を 15 秒で区切る（research R9）。 */
        const val HANDLE_TIMEOUT_MS = 15_000L
        const val CONNECT_TIMEOUT_MS = 8_000L
        const val LIST_TIMEOUT_MS = 4_000L
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

package jp.miyavi.android.sumahoclaw.core.push

import java.net.URI
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 端末の FCM の宛先を取る口。ストア版は何もしない実装（spec 011 FR-001・002）。 */
interface PushPlatform {
    /** この版で即時通知を使えるか（自分用ビルドだけ true）。 */
    val available: Boolean
    /** FCM の宛先。取れなければ null。 */
    suspend fun token(): String?
}

object NoPushPlatform : PushPlatform {
    override val available = false
    override suspend fun token(): String? = null
}

/** 送り手への要求（contracts/sender-http.md）。 */
internal enum class SenderAction(val path: String) { REGISTER("register"), UNREGISTER("unregister"), TEST("test") }

/** 署名する文。鍵は中身ではなく SHA-256 を入れる（送り手の signedText と同じ）。 */
internal fun senderSignedText(action: SenderAction, deviceId: String, fcmToken: String?, contentKey: String?, signedAt: Long): String =
    listOf(PushProtocol.NAME, action.path, deviceId, fcmToken.orEmpty(), contentKey?.let(PushCrypto::sha256Hex).orEmpty(), signedAt.toString())
        .joinToString("|")

/**
 * 送り手の既定の URL（research R8）。Gateway と同じ名前の 18791 番の https（Tailscale serve の専用の番号）。
 * 443 番は Gateway 側の serve が使っているので、道を足さずに番号で分ける。`ws://` の Gateway では決めない（送り手に鍵を送るので、
 * 暗号化を確かめられる https だけにする。[senderTransportSafe]）。読めなければ null。
 */
internal fun defaultSenderUrl(gatewayUrl: String?): String? {
    val uri = runCatching { URI(gatewayUrl?.trim() ?: return null) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    // IPv6 は URI.host が角括弧付きで返すことがある。付いていなければ付ける
    val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
    return when (uri.scheme?.lowercase()) {
        "wss", "https" -> "https://$hostPart:$SENDER_DEFAULT_PORT/"
        else -> null
    }
}

/**
 * 送り手へ FCM の宛先と本文の鍵を送ってよい道か。証明書を確かめる https だけ（OkHttp の既定の検証）。
 * http は、名前や住所の形（tailnet らしさ）では暗号化を保証できないので、どこでも送らない（コードレビュー 2026-12-11）。
 */
internal fun senderTransportSafe(base: String): Boolean {
    val uri = runCatching { URI(base.trim()) }.getOrNull() ?: return false
    return uri.scheme?.lowercase() == "https" && uri.host != null
}

private const val SENDER_DEFAULT_PORT = 18791

/**
 * 送り手の URL を比べられる形にする（OkHttp の HttpUrl で、scheme と名前の大文字・既定の番号（https の 443）・末尾の / をそろえる）。
 * 同じ送り手を別の表記で別物と見なすと、登録し直した送り手を裏で外してしまうため。読めなければ前後の空白だけ除く。
 */
internal fun normalizeSenderUrl(base: String): String {
    val url = base.trim().toHttpUrlOrNull() ?: return base.trim()
    val path = url.encodedPath.trimEnd('/') + "/"
    return url.newBuilder().encodedPath(path).query(null).fragment(null).build().toString()
}

/** 送り手の URL に道を足す（末尾の / の有無を問わない）。 */
internal fun senderEndpoint(base: String, path: String): String = base.trimEnd('/') + "/" + path

/** 即時通知の状態（通知の設定の行に出す。spec FR-025）。 */
sealed interface PushStatus {
    /** ストア版（行を出さない）。 */
    data object Unavailable : PushStatus
    /** 「通知設定」がオフ。 */
    data object Off : PushStatus
    /** Gateway につながったら登録する。 */
    data object Waiting : PushStatus
    data object Registering : PushStatus
    data class Registered(val at: Long) : PushStatus
    data class Failed(val reason: PushFailure) : PushStatus
}

enum class PushFailure {
    SENDER_UNREACHABLE, FORBIDDEN, GATEWAY_UNAVAILABLE, NO_TOKEN, NO_SENDER_URL,
    /** 送り手の URL が https ではない。鍵を送らない。 */
    INSECURE_SENDER,
}

/** 送り手の状態（`GET /status`）。 */
data class SenderStatus(val reachable: Boolean, val gateway: String?, val lastEventAt: Long?)

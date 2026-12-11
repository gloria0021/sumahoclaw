package jp.miyavi.android.sumahoclaw.core.push

import java.net.URI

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
 * 送り手の既定の URL（research R8）。Gateway と同じ名前の 18791 番。`wss://` なら https（Tailscale serve の専用の番号）、
 * `ws://` なら http（ただし [senderTransportSafe] を満たす tailnet の宛先だけ）。443 番は Gateway 側の serve が使っているので、
 * 道を足さずに番号で分ける。読めない・安全に送れないときは null。
 */
internal fun defaultSenderUrl(gatewayUrl: String?): String? {
    val uri = runCatching { URI(gatewayUrl?.trim() ?: return null) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    val hostPart = if (host.contains(':')) "[$host]" else host
    return when (uri.scheme?.lowercase()) {
        "wss", "https" -> "https://$hostPart:$SENDER_DEFAULT_PORT/"
        "ws", "http" -> "http://$hostPart:$SENDER_DEFAULT_PORT/"
        else -> null
    }?.takeIf(::senderTransportSafe)
}

/**
 * 送り手へ FCM の宛先と本文の鍵を送ってよい道か。https か、http でも Tailscale の tailnet の中
 * （100.64.0.0/10・fd7a:115c:a1e0::/48・`*.ts.net`。WireGuard で暗号化される）だけ。
 * 暗号化されない LAN の http では、署名があっても鍵を盗み見られるため送らない（コードレビュー 2026-12-11）。
 */
internal fun senderTransportSafe(base: String): Boolean {
    val uri = runCatching { URI(base.trim()) }.getOrNull() ?: return false
    val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
    return when (uri.scheme?.lowercase()) {
        "https" -> true
        "http" -> host.endsWith(".ts.net") || isTailnetAddress(host)
        else -> false
    }
}

private fun isTailnetAddress(host: String): Boolean {
    val v4 = host.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull() ?: return false }
    if (v4 != null) return v4[0] == 100 && v4[1] in 64..127
    return host.startsWith("fd7a:115c:a1e0:")
}

private const val SENDER_DEFAULT_PORT = 18791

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
    /** 送り手の URL が暗号化されない道（tailnet の外の http）。鍵を送らない。 */
    INSECURE_SENDER,
}

/** 送り手の状態（`GET /status`）。 */
data class SenderStatus(val reachable: Boolean, val gateway: String?, val lastEventAt: Long?)

package jp.miyavi.android.sumahoclaw.core.push

import jp.miyavi.android.sumahoclaw.core.data.ApprovalDecision
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKey
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKind
import jp.miyavi.android.sumahoclaw.core.data.PendingApproval
import jp.miyavi.android.sumahoclaw.core.gateway.array
import jp.miyavi.android.sumahoclaw.core.gateway.bool
import jp.miyavi.android.sumahoclaw.core.gateway.long
import jp.miyavi.android.sumahoclaw.core.gateway.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** 送り手から届く出来事の種類（spec 011 contracts/fcm-message.md）。 */
internal enum class PushKind(val wire: String) {
    REPLY("reply"), APPROVAL("approval"), APPROVAL_RESOLVED("approval-resolved"), AUTOMATION_FAILURE("automation-failure"), TEST("test");

    companion object {
        fun of(wire: String?): PushKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** FCM の data を読んだもの。本文（[body]）は暗号化されたまま。 */
internal data class PushMessage(
    val version: String?,
    val kind: PushKind,
    val at: String,
    val agentId: String?,
    val sessionKey: String?,
    val approvalKind: ApprovalKind?,
    val approvalId: String?,
    val jobId: String?,
    val body: String?,
) {
    /** この版の本文を読めるか。知らない版なら題だけの通知にする（黙って捨てない）。 */
    val supported: Boolean get() = version == PushProtocol.MESSAGE_VERSION

    /** 出来事の識別（AAD と collapse_key に使う。送り手の refOf と同じ）。 */
    val ref: String get() = when (kind) {
        PushKind.REPLY -> sessionKey.orEmpty()
        PushKind.APPROVAL, PushKind.APPROVAL_RESOLVED -> "${approvalKind?.let(::approvalWire).orEmpty()}:${approvalId.orEmpty()}"
        PushKind.AUTOMATION_FAILURE -> jobId.orEmpty()
        PushKind.TEST -> ""
    }

    val approvalKey: ApprovalKey? get() = approvalKind?.let { k -> approvalId?.let { ApprovalKey(k, it) } }

    val atMs: Long? get() = at.toLongOrNull()
}

internal object PushProtocol {
    const val NAME = "sumahoclaw-push-v1"
    const val MESSAGE_VERSION = "1"
    /** これより古い知らせは捨てる（圏外のあとに古い通知を出さない）。 */
    const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
}

private fun approvalWire(kind: ApprovalKind): String = when (kind) {
    ApprovalKind.EXEC -> "exec"
    ApprovalKind.PLUGIN -> "plugin"
}

/** FCM の data を読む。種類が分からなければ null（何もしない）。 */
internal fun parsePushMessage(data: Map<String, String>): PushMessage? {
    val kind = PushKind.of(data["kind"]) ?: return null
    return PushMessage(
        version = data["v"],
        kind = kind,
        at = data["at"].orEmpty(),
        agentId = data["agentId"]?.takeIf(String::isNotBlank),
        sessionKey = data["sessionKey"]?.takeIf(String::isNotBlank),
        approvalKind = when (data["approvalKind"]) {
            "exec" -> ApprovalKind.EXEC
            "plugin" -> ApprovalKind.PLUGIN
            else -> null
        },
        approvalId = data["approvalId"]?.takeIf(String::isNotBlank),
        jobId = data["jobId"]?.takeIf(String::isNotBlank),
        body = data["body"]?.takeIf(String::isNotBlank),
    )
}

/** 古すぎる知らせか。時刻が読めないものも古いとみなす。 */
internal fun PushMessage.expired(now: Long): Boolean {
    val at = atMs ?: return true
    return now - at > PushProtocol.MAX_AGE_MS
}

// ---- 解いた本文 ----

internal data class ReplyContent(val agentName: String?, val sessionTitle: String?, val text: String, val replyId: String?, val imageOnly: Boolean)

internal data class AutomationContent(val name: String?, val error: String?, val runAt: Long?)

private val bodyJson = Json { ignoreUnknownKeys = true }

private fun parseObject(plain: String): JsonObject? = runCatching { bodyJson.parseToJsonElement(plain).jsonObject }.getOrNull()

internal fun parseReplyContent(plain: String): ReplyContent? {
    val obj = parseObject(plain) ?: return null
    val text = obj.string("text").orEmpty()
    val image = obj.bool("image") == true
    if (text.isBlank() && !image) return null
    return ReplyContent(obj.string("agentName"), obj.string("sessionTitle"), text, obj.string("replyId"), image && text.isBlank())
}

internal fun parseAutomationContent(plain: String): AutomationContent? {
    val obj = parseObject(plain) ?: return null
    return AutomationContent(obj.string("name"), obj.string("error"), obj.long("runAt"))
}

/** 承認の本文から、006 と同じ承認待ち（[PendingApproval]）を作る。名前と会話名も返す。 */
internal data class ApprovalContent(val approval: PendingApproval, val agentName: String?, val sessionTitle: String?)

internal fun parseApprovalContent(message: PushMessage, plain: String): ApprovalContent? {
    val obj = parseObject(plain) ?: return null
    val key = message.approvalKey ?: return null
    val detail = obj.string("detail")?.takeIf(String::isNotBlank) ?: return null
    val expires = obj.long("expiresAtMs") ?: return null
    val created = obj.long("createdAtMs") ?: message.atMs ?: return null
    val decisions = obj.array("decisions").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.mapNotNull { wire ->
        when (wire) {
            "once" -> ApprovalDecision.ONCE
            "always" -> ApprovalDecision.ALWAYS
            "deny" -> ApprovalDecision.DENY
            else -> null
        }
    }.toSet()
    val approval = PendingApproval(
        key = key,
        detail = detail,
        warning = obj.string("warning")?.takeIf(String::isNotBlank),
        agentId = message.agentId,
        sessionKey = message.sessionKey,
        target = obj.array("target").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
        createdAt = created,
        expiresAt = expires,
        decisions = decisions,
    )
    return ApprovalContent(approval, obj.string("agentName"), obj.string("sessionTitle"))
}

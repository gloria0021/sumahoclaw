package jp.miyavi.android.sumahoclaw.core.notify

import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import jp.miyavi.android.sumahoclaw.core.gateway.bool
import jp.miyavi.android.sumahoclaw.core.gateway.long
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.gateway.string
import kotlinx.serialization.json.JsonObject

/**
 * 自動化の実行の終わり（Gateway の `cron` の出来事 `action: finished`）。送り手は判定せずに全部流し、通知にするかは
 * アプリが決める（マスター指定 2026-12-15）。[delivered] は Gateway が結果を届けたか（報告なし・失敗・届け方 none は false）。
 * Gateway は結果を届け先の会話に書き込んでも、その会話の `sessions.changed` を出さない（2026.12.10 で確認）ので、
 * 会話の変化ではなくこの知らせから見つける。push-sender の automationRun と同じ。
 */
internal data class AutomationRun(val jobId: String, val name: String?, val agentId: String?, val runAt: Long?, val delivered: Boolean)

/** `cron` の出来事が実行の終わりなら、その中身。そうでなければ null。 */
internal fun automationRun(payload: JsonObject?): AutomationRun? {
    payload ?: return null
    if (payload.string("action") != "finished") return null
    val job = payload.obj("job")
    val jobId = (payload.string("jobId") ?: job?.string("id"))?.takeIf(String::isNotBlank) ?: return null
    return AutomationRun(
        jobId = jobId,
        name = job?.string("name"),
        agentId = job?.string("agentId"),
        runAt = payload.long("runAtMs") ?: job?.obj("state")?.long("lastRunAtMs"),
        delivered = payload.bool("delivered") == true || payload.string("deliveryStatus") == "delivered",
    )
}

/** ジョブの結果の届け先の会話（`cron.get` の job。作った会話）。無ければ null。 */
internal fun automationDestination(job: JsonObject?): String? =
    (job?.obj("owner")?.string("sessionKey") ?: job?.string("sessionKey"))?.takeIf(String::isNotBlank)

/** 会話のキー（`agent:<id>:…`）のエージェントの id。 */
internal fun agentIdOfKey(key: String): String? =
    key.split(':').takeIf { it.size >= 2 && it[0] == "agent" }?.get(1)?.takeIf(String::isNotBlank)

/** 届け先の会話に届いた、そのジョブのその回（始まり以降）の結果。無ければ null。 */
internal fun automationResultFor(messages: List<ChatMessage>, jobId: String, runAt: Long?): ChatMessage? =
    messages.lastOrNull { message ->
        message.automationResult && message.automationJobId == jobId && (message.timestamp ?: 0) >= (runAt ?: 0) &&
            message.parts.any { it is MessagePart.Text && it.markdown.isNotBlank() || it is MessagePart.Image }
    }

/**
 * 自動化の実行の終わりを通知にするか。結果が会話に届いたもの（Gateway が届けて、届け先の会話にその回の結果がある）だけ。
 * 会話に出ないもの（報告なし・失敗・届け方 none・外のチャンネルだけ）は通知しない（006 FR-021）。即時通知と常時接続で同じ。
 */
internal fun showsAutomation(delivered: Boolean, sessionKey: String?): Boolean = delivered && sessionKey != null

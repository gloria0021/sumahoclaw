package jp.miyavi.android.sumahoclaw.core.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import jp.miyavi.android.sumahoclaw.SumahoClawApp
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.ApprovalDecision
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKey
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 承認の通知のボタン（spec 006 FR-023）。アプリを開かずに決定を送り、結果を通知に示す。 */
class ApprovalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as SumahoClawApp).container
        val kind = intent.getStringExtra(EXTRA_KIND)?.let { k -> ApprovalKind.entries.firstOrNull { it.name == k } } ?: return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val decision = intent.getStringExtra(EXTRA_DECISION)?.let { d -> ApprovalDecision.entries.firstOrNull { it.name == d } } ?: return
        val key = ApprovalKey(kind, id)
        val notifier = container.notifier
        val pending = goAsync()
        container.appScope.launch(Dispatchers.Main) {
            try {
                // 即時通知（spec 011）で出した承認は、接続を休んでいて一覧に無いことがある。接続を借りてから一覧に届くのを待ち、
                // 借りたまま決定を送る。つなげなかったのと、つないでも一覧に無い（もう片付いた）のは分けて示す（CJ レビュー 2026-12-06）
                val outcome = notifier.withConnection(CONNECT_TIMEOUT_MS) {
                    val item = container.approvals.requests.value.firstOrNull { it.key == key }
                        ?: kotlinx.coroutines.withTimeoutOrNull(LIST_TIMEOUT_MS) {
                            container.approvals.requests.first { list -> list.any { it.key == key } }.first { it.key == key }
                        }
                        ?: return@withConnection Outcome.GONE
                    notifier.decidedApprovals += key
                    if (runCatching { container.approvals.resolve(item, decision) }.isSuccess) Outcome.SENT
                    else Outcome.FAILED.also { notifier.decidedApprovals -= key }
                } ?: Outcome.FAILED
                when (outcome) {
                    Outcome.GONE -> notifier.center.approvalResult(key, R.string.notify_approval_gone, openOnTap = false)
                    Outcome.FAILED -> notifier.center.approvalResult(key, R.string.notify_approval_failed, openOnTap = true)
                    Outcome.SENT -> notifier.center.approvalResult(
                        key,
                        if (decision == ApprovalDecision.DENY) R.string.notify_approval_denied else R.string.notify_approval_allowed,
                        openOnTap = false,
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }

    private enum class Outcome { SENT, FAILED, GONE }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_ID = "id"
        private const val EXTRA_DECISION = "decision"
        private const val CONNECT_TIMEOUT_MS = 8_000L
        private const val LIST_TIMEOUT_MS = 3_000L

        internal fun intent(context: Context, key: ApprovalKey, decision: ApprovalDecision): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                "${key.kind}:${key.id}:${decision.name}".hashCode(),
                Intent(context, ApprovalActionReceiver::class.java)
                    .putExtra(EXTRA_KIND, key.kind.name)
                    .putExtra(EXTRA_ID, key.id)
                    .putExtra(EXTRA_DECISION, decision.name),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}

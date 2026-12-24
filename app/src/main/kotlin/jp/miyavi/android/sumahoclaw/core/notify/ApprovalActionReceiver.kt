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
import jp.miyavi.android.sumahoclaw.core.data.PendingApproval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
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
                // 借りたまま決定を送る。goAsync は OS の期限を延ばさないので、全体を短く区切る（CJ 再レビュー 2026-12-06）
                val outcome = kotlinx.coroutines.withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                    notifier.withConnection(CONNECT_TIMEOUT_MS) {
                        val item = container.approvals.requests.value.firstOrNull { it.key == key }
                            ?: kotlinx.coroutines.withTimeoutOrNull(LIST_TIMEOUT_MS) {
                                // 一覧に現れるか、その種類の一覧を読み終えても無い（= 片付いた）と確かめられるまで待つ
                                combine(container.approvals.requests, container.approvals.loadedKinds) { list, loaded ->
                                    list.firstOrNull { it.key == key } ?: if (kind in loaded) GONE_MARK else null
                                }.first { it != null }
                            }
                        when {
                            item == null -> Outcome.FAILED // 確かめられなかった。アプリで続けられるようにする
                            item === GONE_MARK -> Outcome.GONE
                            else -> send(container, notifier, item as PendingApproval, decision)
                        }
                    }
                } ?: Outcome.FAILED
                when (outcome) {
                    Outcome.GONE -> notifier.center.approvalResult(key, R.string.notify_approval_gone, openOnTap = false)
                    Outcome.FAILED -> notifier.center.approvalResult(key, R.string.notify_approval_failed, openOnTap = true)
                    Outcome.UNCONFIRMED -> notifier.center.approvalResult(key, R.string.notify_approval_unconfirmed, openOnTap = true)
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

    private enum class Outcome { SENT, FAILED, GONE, UNCONFIRMED }

    /** 決定を送る。送ったあと応答を待ち切れなければ、届いたか分からないので「確かめられなかった」にし、自動では送り直さない。 */
    private suspend fun send(container: jp.miyavi.android.sumahoclaw.AppContainer, notifier: Notifier, item: PendingApproval, decision: ApprovalDecision): Outcome {
        notifier.decidedApprovals += item.key
        return try {
            if (container.approvals.resolve(item, decision, timeoutMs = RESOLVE_TIMEOUT_MS)) Outcome.SENT else Outcome.GONE
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            Outcome.UNCONFIRMED
        } catch (e: jp.miyavi.android.sumahoclaw.core.gateway.GatewayRpcException) {
            // 送ったあとに接続が切れたのは、Gateway が受けたか分からない（拒否と分ける。CJ 再々レビュー 2026-12-06）
            if (e.connectionLost) Outcome.UNCONFIRMED
            else Outcome.FAILED.also { notifier.decidedApprovals -= item.key }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            notifier.decidedApprovals -= item.key
            Outcome.FAILED
        }
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_ID = "id"
        private const val EXTRA_DECISION = "decision"
        /** 全体の上限（goAsync の受け手は OS に約 10 秒で打ち切られうる）。 */
        private const val TOTAL_TIMEOUT_MS = 9_500L
        private const val CONNECT_TIMEOUT_MS = 4_000L
        private const val LIST_TIMEOUT_MS = 2_500L
        private const val RESOLVE_TIMEOUT_MS = 3_000L
        /** 一覧を読み終えても無かった印。 */
        private val GONE_MARK = Any()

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

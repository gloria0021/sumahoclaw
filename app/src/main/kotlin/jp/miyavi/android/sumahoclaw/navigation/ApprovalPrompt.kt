package jp.miyavi.android.sumahoclaw.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.ApprovalDecision
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKind
import jp.miyavi.android.sumahoclaw.core.data.ApprovalsRepository
import jp.miyavi.android.sumahoclaw.core.data.SessionsRepository
import jp.miyavi.android.sumahoclaw.core.designsystem.AppBottomSheet
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassSnackbarHost
import jp.miyavi.android.sumahoclaw.core.designsystem.LocalScreenHazeState
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.bodyTextStyle
import jp.miyavi.android.sumahoclaw.core.designsystem.codeTextStyle
import jp.miyavi.android.sumahoclaw.core.designsystem.sheetFieldColor
import jp.miyavi.android.sumahoclaw.feature.chat.AgentAvatar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApprovalPrompt(repository: ApprovalsRepository, sessions: SessionsRepository, hazeState: HazeState, snackbarModifier: Modifier = Modifier) {
    val requests by repository.requests.collectAsStateWithLifecycle()
    // 選んだ決定より先に決まっていたときの知らせ。シートは閉じるので、画面の側に出す
    val snackbar = remember { SnackbarHostState() }
    val promptScope = rememberCoroutineScope()
    val gone = stringResource(R.string.notify_approval_gone)
    CompositionLocalProvider(LocalScreenHazeState provides hazeState) { GlassSnackbarHost(snackbar, snackbarModifier) }
    val approval = requests.firstOrNull() ?: return
    val agents by sessions.agents.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden },
    )
    AppBottomSheet(onDismissRequest = {}, hazeState = hazeState, sheetState = sheetState) {
        key(approval.key) {
            var busy by remember { mutableStateOf(false) }
            var failed by remember { mutableStateOf(false) }
            var confirmAlways by remember { mutableStateOf(false) }
            val cardScope = rememberCoroutineScope()
            // 設定変更は、応答より先に解決の知らせでシートが閉じても、記録された結果を見届ける
            val scope = if (approval.key.kind == ApprovalKind.SYSTEM_AGENT) promptScope else cardScope
            val agent = agents.agents.firstOrNull { it.id == approval.agentId }
            val agentName = agent?.name ?: approval.agentId
            val haptics = jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics.current
            fun decide(decision: ApprovalDecision) {
                if (busy) return
                // 決めた瞬間に指へ返す。送れなかったら失敗の感触を重ねる（AGENTS.md 2.12）
                if (decision == ApprovalDecision.DENY) haptics.deny() else haptics.approve()
                failed = false
                busy = true
                scope.launch {
                    try {
                        if (!repository.resolve(approval, decision)) {
                            haptics.failure()
                            promptScope.launch { snackbar.showSnackbar(gone) }
                        }
                    } catch (_: TimeoutCancellationException) {
                        failed = true
                        haptics.failure()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        failed = true
                        haptics.failure()
                    } finally {
                        busy = false
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.l, vertical = Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                Surface(
                    color = sheetFieldColor(),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                ) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.m, vertical = Spacing.s),
                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                    ) {
                        Text(
                            stringResource(
                                when (approval.key.kind) {
                                    ApprovalKind.EXEC -> R.string.approval_exec_title
                                    ApprovalKind.PLUGIN -> R.string.approval_plugin_title
                                    ApprovalKind.SYSTEM_AGENT -> R.string.approval_system_agent_title
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        agentName?.let {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                                AgentAvatar(agent, label = null)
                                Text(it, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        approval.sessionKey?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (requests.size > 1) Text(stringResource(R.string.approval_count, requests.size), style = MaterialTheme.typography.labelMedium)
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                Text(approval.detail, style = if (approval.key.kind == ApprovalKind.EXEC) codeTextStyle() else bodyTextStyle())
                                approval.target.forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
                                approval.warning?.let { Text(it, style = bodyTextStyle(), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
                if (confirmAlways) Text(stringResource(R.string.approval_always_warning), style = MaterialTheme.typography.bodyMedium)
                if (failed) Text(stringResource(R.string.approval_failed), color = MaterialTheme.colorScheme.error)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
                ) {
                    if (confirmAlways) {
                        TextButton(enabled = !busy, onClick = { confirmAlways = false }) { Text(stringResource(R.string.action_cancel)) }
                        Button(enabled = !busy, onClick = { decide(ApprovalDecision.ALWAYS) }) { Text(stringResource(R.string.approval_always)) }
                    } else {
                        if (ApprovalDecision.DENY in approval.decisions) {
                            TextButton(enabled = !busy, onClick = { decide(ApprovalDecision.DENY) }) { Text(stringResource(R.string.approval_deny)) }
                        }
                        if (ApprovalDecision.ALWAYS in approval.decisions) {
                            TextButton(enabled = !busy, onClick = { confirmAlways = true }) { Text(stringResource(R.string.approval_always)) }
                        }
                        if (ApprovalDecision.ONCE in approval.decisions) {
                            Button(enabled = !busy, onClick = { decide(ApprovalDecision.ONCE) }) { Text(stringResource(R.string.approval_once)) }
                        }
                    }
                }
            }
        }
    }
}

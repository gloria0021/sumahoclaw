package jp.miyavi.android.sumahoclaw.feature.settings

import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import dev.chrisbanes.haze.hazeSource
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.LifecycleResumeEffect
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.push.PushFailure
import jp.miyavi.android.sumahoclaw.core.push.PushStatus
import jp.miyavi.android.sumahoclaw.core.push.SenderStatus
import jp.miyavi.android.sumahoclaw.core.settings.NotificationSettings

/**
 * 通知の節（spec 006 US4・FR-030〜035）。`ListItem` ＋ `Switch` を縦に並べる（AGENTS.md 2.7）。
 * 許可と電池の最適化は、画面に戻るたびに確かめ直す（端末の設定から戻ってきたとき）。
 */
/** 通知の詳しい設定（設定 → 通知。1 段だけ深い画面）。 */
@Composable
internal fun NotificationSettingsScreen(
    settings: NotificationSettings,
    onChange: (NotificationSettings) -> Unit,
    onTest: () -> Unit,
    onBack: () -> Unit,
    push: PushRow? = null,
    onPush: () -> Unit = {},
) {
    val hazeState = dev.chrisbanes.haze.rememberHazeState()
    jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze(hazeState) {
        androidx.compose.material3.Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar(
                    hazeState = hazeState,
                    title = { Text(stringResource(R.string.settings_section_notifications), style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        jp.miyavi.android.sumahoclaw.core.designsystem.FloatingIconButton(
                            hazeState, painterResource(R.drawable.ic_huge_chevron_left), stringResource(R.string.back_cd), onBack,
                            modifier = Modifier.padding(start = jp.miyavi.android.sumahoclaw.core.designsystem.Spacing.s),
                        )
                    },
                    actions = {},
                )
            },
        ) { padding ->
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxSize().hazeSource(hazeState),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + jp.miyavi.android.sumahoclaw.core.designsystem.Spacing.l,
                ),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            ) {
                item(key = "items") {
                    androidx.compose.foundation.layout.Column(
                        Modifier.widthIn(max = jp.miyavi.android.sumahoclaw.core.designsystem.Dimens.maxReadingWidth).fillMaxWidth(),
                    ) { NotificationSection(settings, onChange, onTest, push, onPush) }
                }
            }
        }
    }
}

@Composable
private fun NotificationSection(
    settings: NotificationSettings,
    onChange: (NotificationSettings) -> Unit,
    onTest: () -> Unit,
    push: PushRow?,
    onPush: () -> Unit,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val permitted = remember(refresh) { notificationsPermitted(context) }
    val optimized = remember(refresh) {
        !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }
    val appNotificationSettings = {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
    // 通知の許可は、設定の画面の「通知設定」のスイッチで求める（ここに同じ役目の行を置かない。マスター指定 2026-11-27）
    // 自分用ビルド（即時通知あり）は FCM で届くので、常時接続と電池の最適化の行を出さない（spec 011。マスター指定 2026-12-06）
    val pushBuild = push != null && push.status !is PushStatus.Unavailable
    if (!pushBuild) BackgroundItems(settings, onChange, optimized)
    // 種類は 承認待ち・応答の完了・自動化 の 3 つ（マスター指定 2026-12-09）。自動化は応答と失敗を別々に選ぶ
    SwitchItem(R.drawable.ic_huge_check_circle, R.string.settings_notify_approvals, null, settings.notifyApprovals) { onChange(settings.copy(notifyApprovals = it)) }
    SwitchItem(R.drawable.ic_huge_ai_chat, R.string.settings_notify_replies, null, settings.notifyReplies) { onChange(settings.copy(notifyReplies = it)) }
    AutomationItem(settings, onChange)
    // ロック画面での内容の出し方は端末の設定に任せる（アプリの項目は置かない。マスター指定 2026-11-26）
    StatusItem(R.drawable.ic_huge_settings, R.string.settings_notify_channels, R.string.settings_notify_channels_desc, warn = false, onClick = appNotificationSettings)
    // 「通知設定」がオフなら、テストも送らない（オフなのに通知が出ると、オフが効いていないように見える。マスター指摘 2026-12-06）
    StatusItem(R.drawable.ic_huge_send, R.string.settings_notify_test, null, warn = false, onClick = if (permitted && settings.enabled) onTest else null)
    // 自分用ビルドだけ（spec 011 FR-025）。オン・オフのスイッチは置かず、「通知設定」に連動する（マスター指定 2026-12-06）
    if (push != null && push.status !is PushStatus.Unavailable) PushItem(push, onClick = onPush)
}

/** 常時接続と、その子の電池の最適化の行（ストア版だけ）。 */
@Composable
private fun BackgroundItems(settings: NotificationSettings, onChange: (NotificationSettings) -> Unit, optimized: Boolean) {
    val context = LocalContext.current
    SwitchItem(R.drawable.ic_huge_connection, R.string.settings_notify_background, R.string.settings_notify_background_desc, settings.backgroundConnection) {
        onChange(settings.copy(backgroundConnection = it))
    }
    // 電池の最適化は常時接続の子の行として、すぐ下に常に出す（オフのときに消すと、どこにあるか迷う。マスター指定 2026-11-28）。
    // 最適化が効くのは常時接続のときだけ（オフなら裏では接続を休む）なので、赤い注意はオンのときだけ
    StatusItem(
        R.drawable.ic_huge_alert_circle, R.string.settings_notify_battery,
        if (optimized) R.string.settings_notify_battery_on else R.string.settings_notify_battery_off,
        warn = optimized && settings.backgroundConnection,
        child = true,
        // 権限は残す（Play Protect の警告は出てよい。OSS とストアの公開で透明性を担保する。マスター指定 2026-11-26）
        onClick = if (optimized) ({
            @android.annotation.SuppressLint("BatteryLife")
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            runCatching { context.startActivity(intent) }.onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }) else ({
            // 外したあとは、このアプリの電池の画面（最適化／制限なし）を開く。公開の入口が無いため、開けなければアプリ情報を開く
            val pkg = Uri.parse("package:${context.packageName}")
            runCatching { context.startActivity(Intent(ACTION_APP_BATTERY_DETAIL, pkg)) }
                .onFailure { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }),
    )
}

/** 即時通知の行に出すもの。[testSent] は直前のテストの結果（無ければ null）。 */
internal data class PushRow(val status: PushStatus, val sender: SenderStatus?, val testSent: Boolean?)

@Composable
private fun PushItem(row: PushRow, onClick: () -> Unit) {
    val status = when (val s = row.status) {
        PushStatus.Off -> R.string.settings_push_off
        PushStatus.Waiting -> R.string.settings_push_waiting
        PushStatus.Registering -> R.string.settings_push_registering
        is PushStatus.Registered -> when (row.testSent) {
            true -> R.string.settings_push_test_sent
            false -> R.string.settings_push_test_failed
            null -> R.string.settings_push_registered
        }
        is PushStatus.Failed -> when (s.reason) {
            PushFailure.SENDER_UNREACHABLE -> R.string.settings_push_failed_unreachable
            PushFailure.FORBIDDEN -> R.string.settings_push_failed_forbidden
            PushFailure.GATEWAY_UNAVAILABLE -> R.string.settings_push_failed_gateway
            PushFailure.NO_TOKEN -> R.string.settings_push_failed_token
            PushFailure.NO_SENDER_URL -> R.string.settings_push_failed_url
        }
        PushStatus.Unavailable -> return
    }
    val off = row.status is PushStatus.Off
    val warn = !off && (row.status is PushStatus.Failed || row.testSent == false || row.sender?.reachable == true && row.sender.gateway != "connected")
    // オフのあいだは送り手の様子を出さない（送り手と Gateway の接続のことで、この端末がつながっているように読めるため。マスター指摘 2026-12-06）
    val sender = row.sender?.takeIf { it.reachable && !off }?.let { s ->
        when {
            s.gateway != "connected" -> stringResource(R.string.settings_push_sender_down)
            s.lastEventAt != null -> stringResource(
                R.string.settings_push_sender_connected,
                android.text.format.DateUtils.getRelativeTimeSpanString(s.lastEventAt, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString(),
            )
            else -> stringResource(R.string.settings_push_sender_idle)
        }
    }
    // 押せるのは登録できていないときだけ（登録し直す）。テストは「テスト通知を送る」の行で行う
    val enabled = row.status is PushStatus.Failed || row.status is PushStatus.Waiting
    ListItem(
        leadingContent = {
            Icon(painterResource(R.drawable.ic_huge_flash), contentDescription = null, tint = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        headlineContent = { Text(stringResource(R.string.settings_push_title)) },
        supportingContent = {
            val color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            Text(listOfNotNull(stringResource(status), sender).joinToString("\n"), color = color)
        },
        colors = transparentItem(),
        modifier = if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
    )
}

/**
 * 自動化の通知。応答（ジョブの実行が終わった。既定はオフ）と失敗を、連結したトグルボタンで別々に選ぶ（どちらも・片方・どちらも無し）。
 * 応答は「応答の完了」と独立（マスター指定 2026-12-09）
 */
@Composable
private fun AutomationItem(settings: NotificationSettings, onChange: (NotificationSettings) -> Unit) {
    ListItem(
        leadingContent = { Icon(painterResource(R.drawable.ic_huge_automation), contentDescription = null) },
        headlineContent = { Text(stringResource(R.string.settings_notify_automation)) },
        supportingContent = {
            jp.miyavi.android.sumahoclaw.core.designsystem.ConnectedToggleRow(
                options = listOf(AutomationNotice.REPLY, AutomationNotice.FAILURE),
                checked = { if (it == AutomationNotice.REPLY) settings.notifyAutomationReplies else settings.notifyAutomationFailures },
                onToggle = { option, on ->
                    onChange(if (option == AutomationNotice.REPLY) settings.copy(notifyAutomationReplies = on) else settings.copy(notifyAutomationFailures = on))
                },
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.s),
            ) { stringResource(if (it == AutomationNotice.REPLY) R.string.settings_notify_automation_reply else R.string.settings_notify_automation_failure) }
        },
        colors = transparentItem(),
    )
}

private enum class AutomationNotice { REPLY, FAILURE }

@Composable
private fun SwitchItem(icon: Int, title: Int, description: Int?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val onChange = jp.miyavi.android.sumahoclaw.core.designsystem.withToggleHaptics(onCheckedChange)
    ListItem(
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = description?.let { { Text(stringResource(it)) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = transparentItem(),
        modifier = Modifier.clickable(role = Role.Switch) { onChange(!checked) },
    )
}

@Composable
private fun StatusItem(icon: Int, title: Int, value: Int?, warn: Boolean, onClick: (() -> Unit)?, child: Boolean = false) {
    ListItem(
        leadingContent = {
            Icon(painterResource(icon), contentDescription = null, tint = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = value?.let { { Text(stringResource(it), color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) } },
        colors = transparentItem(),
        modifier = (if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            // 子の行は、親のアイコンの幅だけ右へ下げる（押せる範囲は行いっぱいのまま）
            .then(if (child) Modifier.padding(start = jp.miyavi.android.sumahoclaw.core.designsystem.Dimens.listLeading) else Modifier),
    )
}

/** アプリごとの電池の画面（AOSP の設定アプリの AdvancedPowerUsageDetail。`Settings` には公開されていない）。 */
private const val ACTION_APP_BATTERY_DETAIL = "android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL"

package jp.miyavi.android.sumahoclaw.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.FloatingIconButton
import jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.settings.HapticKind
import jp.miyavi.android.sumahoclaw.core.settings.HapticSettings

/**
 * 触感フィードバックの詳しい設定（設定 → 機能 → 触感フィードバック。1 段だけ深い画面。AGENTS.md 2.12）。
 * 種類ごとのスイッチを縦に並べる。オンにした種類は、その場で 1 回鳴らして感触を確かめられる。
 */
@Composable
internal fun HapticSettingsScreen(
    settings: HapticSettings,
    onKindChange: (HapticKind, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val hazeState = rememberHazeState()
    val haptics = LocalAppHaptics.current
    ProvideScreenHaze(hazeState) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                AppTitleBar(
                    hazeState = hazeState,
                    title = { Text(stringResource(R.string.settings_haptics), style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        FloatingIconButton(
                            hazeState, painterResource(R.drawable.ic_huge_chevron_left), stringResource(R.string.back_cd), onBack,
                            modifier = Modifier.padding(start = Spacing.s),
                        )
                    },
                    actions = {},
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().hazeSource(hazeState),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.l),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "kinds") {
                    Column(Modifier.widthIn(max = Dimens.maxReadingWidth).fillMaxWidth()) {
                        HapticKind.entries.forEach { kind ->
                            val on = kind !in settings.off
                            ListItem(
                                leadingContent = { Icon(painterResource(hapticIcon(kind)), contentDescription = null) },
                                headlineContent = { Text(stringResource(hapticTitle(kind))) },
                                supportingContent = { Text(stringResource(hapticDescription(kind))) },
                                trailingContent = { Switch(checked = on, onCheckedChange = null) },
                                colors = transparentItem(),
                                modifier = Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch) { next ->
                                    // オンにしたら、その種類の感触を鳴らす（スイッチの切り替えの触覚の代わり）
                                    if (next) haptics.preview(kind) else haptics.toggle(false)
                                    onKindChange(kind, next)
                                },
                            )
                        }
                        // 強さは端末の定義に任せる。端末の設定で切っていると、ここでオンにしても鳴らない
                        Text(
                            stringResource(R.string.settings_haptics_system_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m),
                        )
                    }
                }
            }
        }
    }
}

private fun hapticIcon(kind: HapticKind) = when (kind) {
    HapticKind.GESTURE -> R.drawable.ic_huge_menu
    HapticKind.DETENT -> R.drawable.ic_huge_effort
    HapticKind.TOGGLE -> R.drawable.ic_huge_check
    HapticKind.LONG_PRESS -> R.drawable.ic_huge_touch
    HapticKind.APPROVAL -> R.drawable.ic_huge_check_circle
    HapticKind.REPLY_DONE -> R.drawable.ic_huge_ai_chat
    HapticKind.FAILURE -> R.drawable.ic_huge_alert_circle
}

private fun hapticTitle(kind: HapticKind) = when (kind) {
    HapticKind.GESTURE -> R.string.haptics_gesture
    HapticKind.DETENT -> R.string.haptics_detent
    HapticKind.TOGGLE -> R.string.haptics_toggle
    HapticKind.LONG_PRESS -> R.string.haptics_long_press
    HapticKind.APPROVAL -> R.string.haptics_approval
    HapticKind.REPLY_DONE -> R.string.haptics_reply_done
    HapticKind.FAILURE -> R.string.haptics_failure
}

private fun hapticDescription(kind: HapticKind) = when (kind) {
    HapticKind.GESTURE -> R.string.haptics_gesture_desc
    HapticKind.DETENT -> R.string.haptics_detent_desc
    HapticKind.TOGGLE -> R.string.haptics_toggle_desc
    HapticKind.LONG_PRESS -> R.string.haptics_long_press_desc
    HapticKind.APPROVAL -> R.string.haptics_approval_desc
    HapticKind.REPLY_DONE -> R.string.haptics_reply_done_desc
    HapticKind.FAILURE -> R.string.haptics_failure_desc
}

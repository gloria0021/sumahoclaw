package jp.miyavi.android.sumahoclaw.feature.chat.sidebar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import jp.miyavi.android.sumahoclaw.core.data.ProviderUsage
import jp.miyavi.android.sumahoclaw.core.data.UsageWindow
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.feature.chat.composer.ContextLevel
import jp.miyavi.android.sumahoclaw.feature.chat.composer.contextLevel
import jp.miyavi.android.sumahoclaw.feature.chat.composer.pairWindows
import jp.miyavi.android.sumahoclaw.feature.chat.composer.windowLabel
import java.text.NumberFormat

/** サイドパネルの下に出すプロバイダの使用枠（null = まだ読んでいない、空 = 出すものが無い）。 */
internal val LocalPanelUsage = compositionLocalOf<List<ProviderUsage>?> { null }

/** パネルを開いたときに使用枠を読み直す（古くなっていれば。読み直す間隔は ViewModel が決める）。 */
internal val LocalPanelUsageRefresh = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * サイドパネルの下端の、プロバイダの使用枠（マスター指定 2026-12-11）。場所を取らないよう、プロバイダごとに 1 行の細い線で出す:
 * 名前 ｜ 5時間の線と % ｜ 1週間の線と %。組の無いプロバイダ（1日だけなど）は、ある枠を 2 つまで。
 * 線の塗りは primary、上限に近い（80% 以上）と error（セッションのシートの帯と同じ決まり）。
 */
@Composable
internal fun PanelUsageStrip(providers: List<ProviderUsage>, modifier: Modifier = Modifier) {
    val percent = remember { NumberFormat.getPercentInstance() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        providers.forEach { provider ->
            val windows = remember(provider) { stripWindows(provider.windows) }
            if (windows.isNotEmpty()) UsageLine(provider.name, windows, percent)
        }
    }
}

/** 1 行に出す枠（5時間と1週間の組を優先。組が複数あれば、使っている方が多い組）。 */
internal fun stripWindows(windows: List<UsageWindow>): List<UsageWindow> {
    val (pairs, rest) = pairWindows(windows)
    val pair = pairs.maxByOrNull { (a, b) -> maxOf(a.usedFraction, b.usedFraction) }
    return pair?.toList() ?: rest.take(STRIP_WINDOWS)
}

@Composable
private fun UsageLine(name: String, windows: List<UsageWindow>, percent: NumberFormat) {
    val labels = windows.map { windowLabel(it.label) }
    // 読み上げ: 「ChatGPT」に続けて枠ごとに「5時間 · 42% 使用済み」
    val parts = windows.indices.map { androidx.compose.ui.res.stringResource(jp.miyavi.android.sumahoclaw.R.string.chat_usage_window, labels[it], percent.format(windows[it].usedFraction)) }
    val description = remember(name, parts) { (listOf(name) + parts).joinToString(" ") }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = Dimens.panelUsageName),
        )
        windows.forEachIndexed { i, window ->
            UsageSegment(labels[i], window.usedFraction, percent.format(window.usedFraction), Modifier.weight(1f))
        }
    }
}

/** 枠の名前・細い線・%。線の伸びはばねで動かす（値が変わったときだけ）。 */
@Composable
private fun UsageSegment(label: String, fraction: Float, percentText: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val warn = contextLevel(fraction) == ContextLevel.HIGH
    val fill = if (warn) colors.error else colors.primary
    val track = colors.outlineVariant
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "panelUsageLine")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
        Box(
            Modifier
                .weight(1f)
                .height(Dimens.panelUsageLine)
                .drawBehind {
                    val radius = CornerRadius(size.height / 2, size.height / 2)
                    drawRoundRect(track, cornerRadius = radius)
                    // 伸びは描くときに読む（毎フレームの再構成をしない）
                    val width = size.width * shown
                    if (width > 0f) drawRoundRect(fill, size = Size(width.coerceAtLeast(size.height), size.height), cornerRadius = radius)
                },
        )
        Text(percentText, style = MaterialTheme.typography.labelSmall, color = if (warn) colors.error else colors.onSurfaceVariant, maxLines = 1)
    }
}

private const val STRIP_WINDOWS = 2

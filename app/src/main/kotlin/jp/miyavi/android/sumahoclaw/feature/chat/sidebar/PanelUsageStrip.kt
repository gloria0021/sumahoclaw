package jp.miyavi.android.sumahoclaw.feature.chat.sidebar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.ProviderBrand
import jp.miyavi.android.sumahoclaw.core.data.providerBrand
import jp.miyavi.android.sumahoclaw.feature.chat.composer.icon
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
 * プロバイダのアイコン ｜ 5時間の線 ｜ 1週間の線。% は線の右端に重ねて置き（線が数字の後ろを通る）、枠の名前は出さない
 * （左が 5時間・右が 1週間。名前は読み上げだけ。マスター指摘 2026-12-11: ラベルが多すぎた）。
 * 組の無いプロバイダ（1日だけなど）は、ある枠を 2 つまで。線の塗りは primary、上限に近い（80% 以上）と error。
 */
@Composable
internal fun PanelUsageStrip(providers: List<ProviderUsage>, modifier: Modifier = Modifier) {
    val percent = remember { NumberFormat.getPercentInstance() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        providers.forEach { provider ->
            val windows = remember(provider) { stripWindows(provider.windows) }
            if (windows.isNotEmpty()) UsageLine(provider, windows, percent)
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
private fun UsageLine(provider: ProviderUsage, windows: List<UsageWindow>, percent: NumberFormat) {
    val brand = remember(provider) { providerBrand(provider.ids, provider.name) }
    val name = if (brand == ProviderBrand.OPENAI) "ChatGPT" else provider.name
    val labels = windows.map { windowLabel(it.label) }
    // 読み上げ: 「ChatGPT」に続けて枠ごとに「5時間 · 42% 使用済み」
    val parts = windows.indices.map { stringResource(R.string.chat_usage_window, labels[it], percent.format(windows[it].usedFraction)) }
    val description = remember(name, parts) { (listOf(name) + parts).joinToString(" ") }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = brand?.icon()
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(Dimens.panelUsageIcon))
        } else {
            // アイコンの無いプロバイダは頭文字
            Text(name.take(1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = Dimens.panelUsageIcon))
        }
        windows.forEach { window ->
            UsageSegment(window.usedFraction, percent.format(window.usedFraction), Modifier.weight(1f))
        }
    }
}

/**
 * 細い線と、その右端に重ねた %。数字の後ろは面の色で抜き、線が数字をくぐって見えるようにする。
 * 線の伸びはばねで動かし、描くときに読む（毎フレームの再構成をしない）。
 */
@Composable
private fun UsageSegment(fraction: Float, percentText: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val warn = contextLevel(fraction) == ContextLevel.HIGH
    val fill = if (warn) colors.error else colors.primary
    val track = colors.outlineVariant
    val lineHeight = Dimens.panelUsageLine
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "panelUsageLine")
    Box(
        modifier.drawBehind {
            val h = lineHeight.toPx()
            val top = (size.height - h) / 2
            val radius = CornerRadius(h / 2, h / 2)
            drawRoundRect(track, topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = radius)
            val width = size.width * shown
            if (width > 0f) drawRoundRect(fill, topLeft = Offset(0f, top), size = Size(width.coerceAtLeast(h), h), cornerRadius = radius)
        },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            percentText,
            style = MaterialTheme.typography.labelSmall,
            color = if (warn) colors.error else colors.onSurfaceVariant,
            maxLines = 1,
            // 数字の後ろだけ線を抜く（パネルの面の色）
            modifier = Modifier.background(colors.surfaceContainerLow).padding(start = Spacing.xs),
        )
    }
}

private const val STRIP_WINDOWS = 2

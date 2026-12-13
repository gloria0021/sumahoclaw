package jp.miyavi.android.sumahoclaw.feature.chat.sidebar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.withStyle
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
import jp.miyavi.android.sumahoclaw.feature.chat.composer.rememberUsageClock
import jp.miyavi.android.sumahoclaw.feature.chat.composer.staleUsageAlpha
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.graphicsLayer
import jp.miyavi.android.sumahoclaw.feature.chat.composer.windowLabel
import java.text.NumberFormat

/** サイドパネルの下に出すプロバイダの使用枠（null = まだ読んでいない、空 = 出すものが無い）。 */
internal val LocalPanelUsage = compositionLocalOf<List<ProviderUsage>?> { null }

/** パネルを開いたときに使用枠を読み直す（古くなっていれば。読み直す間隔は ViewModel が決める）。 */
internal val LocalPanelUsageRefresh = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * サイドパネルの下端の、プロバイダの使用枠（マスター指定 2026-12-11）。場所を取らないよう、プロバイダごとに 1 行の細い線で出す:
 * プロバイダのアイコン ｜ 5時間と1週間を重ねた 1 本の線（[UsageBar]）。枠の名前は出さない（名前は読み上げだけ。
 * マスター指摘 2026-12-11: ラベルが多すぎた）。
 * 組の無いプロバイダ（1日だけなど）は、ある枠を 2 つまで。線の塗りは primary、上限に近い（80% 以上）と error。
 */
@Composable
internal fun PanelUsageStrip(providers: List<ProviderUsage>, modifier: Modifier = Modifier) {
    val percent = remember { NumberFormat.getPercentInstance() }
    val integer = remember { NumberFormat.getIntegerInstance() }
    // 1 行に 2 つのプロバイダを並べる（マスター指定 2026-12-11）。奇数なら最後の行の右は空けて、幅をそろえる
    val shown = remember(providers) { providers.map { it to stripWindows(it.windows) }.filter { it.second.isNotEmpty() } }
    val clock = rememberUsageClock(providers)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        shown.chunked(STRIP_PROVIDERS_PER_ROW).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                row.forEach { (provider, windows) ->
                    key(provider.name, provider.ids) {
                        UsageLine(provider, windows, provider.isStale(clock), percent, integer, Modifier.weight(1f))
                    }
                }
                repeat(STRIP_PROVIDERS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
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
private fun UsageLine(provider: ProviderUsage, windows: List<UsageWindow>, stale: Boolean, percent: NumberFormat, integer: NumberFormat, modifier: Modifier = Modifier) {
    val brand = remember(provider) { providerBrand(provider.ids, provider.name) }
    val name = if (brand == ProviderBrand.OPENAI) "ChatGPT" else provider.name
    val labels = windows.map { windowLabel(it.label) }
    // 読み上げ: 「ChatGPT」に続けて枠ごとに「5時間 · 42% 使用済み」。古い値はそのことも伝える
    val parts = windows.indices.map { stringResource(R.string.chat_usage_window, labels[it], percent.format(windows[it].usedFraction)) }
    val staleNote = if (stale) stringResource(R.string.chat_usage_stale) else null
    val description = remember(name, parts, staleNote) { (listOf(name) + parts + listOfNotNull(staleNote)).joinToString(" ") }
    // 2 時間以上前の値（取れなかったときに残した前回の値）は薄く出す（マスター指定 2026-12-12）
    val alpha = staleUsageAlpha(stale)
    Row(
        modifier
            .graphicsLayer { this.alpha = alpha.value }
            .clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = brand?.icon()
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(Dimens.panelUsageIcon))
        } else {
            // アイコンの無いプロバイダは頭文字
            Text(name.take(1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = Dimens.panelUsageIcon))
        }
        UsageBar(
            front = windows[0].usedFraction,
            back = windows.getOrNull(1)?.usedFraction,
            numbers = remember(windows) { windows.map { integer.format(Math.round(it.usedFraction * 100)) } },
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 2 本の細い線を上下に並べる（マスター指定 2026-12-11）: 上に 5時間（[front]。テーマの色）、下に 1週間（[back]。同じテーマ色を
 * 地へ寄せた明るい色）。% は線のすぐ右に「5時間 / 1週間」。線の長さは数字を除いた幅で 100%。
 * 上限に近い（80% 以上）枠はその層を error 寄りにする。線の伸びはばねで動かし、描くときに読む（毎フレームの再構成をしない）。
 */
@Composable
private fun UsageBar(front: Float, back: Float?, numbers: List<String>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val frontWarn = contextLevel(front) == ContextLevel.HIGH
    val backWarn = back != null && contextLevel(back) == ContextLevel.HIGH
    val frontColor = if (frontWarn) colors.error else colors.primary
    val backColor = lerp(if (backWarn) colors.error else colors.primary, colors.surfaceContainerLow, BACK_LAYER_MIX)
    val track = colors.outlineVariant
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val frontShown by animateFloatAsState(front.coerceIn(0f, 1f), spec, label = "panelUsageFront")
    val backShown by animateFloatAsState((back ?: 0f).coerceIn(0f, 1f), spec, label = "panelUsageBack")
    // 線は数字の左の幅だけで 0〜100% を表す（数字の後ろまで含めて測ると、隠れた分だけ多く塗って見えた。マスター指摘 2026-12-11）
    // 2 本の線はそれぞれ 4dp で、くっつけて数字の行の真ん中に置く（マスター指定 2026-12-11）
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        // 上に 5時間、下に 1週間の 2 本の細い線（重ねると数字より細く見えたので上下に並べた。マスター指定 2026-12-11）。
        // 2 本はくっつけて 1 つのかたまりにし、外側の角を丸める。塗りの先端だけを丸め、地との間は空けない（マスター指定 2026-12-13。
        // 標準の進みの形（隙間と止まりの点）は、線が切れてどこまでが値か分かりにくかった）
        Column(
            Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.extraSmall),
        ) {
            UsageLineTrack({ frontShown }, frontColor, track, Modifier.height(Dimens.panelUsageLine))
            if (back != null) UsageLineTrack({ backShown }, backColor, track, Modifier.height(Dimens.panelUsageLine))
        }
        // 数字は線と同じ色で対応させ、% は最後に 1 つだけ（マスター指定 2026-12-11。「47% / 58%」は冗長だった）。「47/58%」の / と % は地味な色。
        // 1週間の数字は線と同じ明るい色から始め、地との文字のコントラストが WCAG AA に届くまで濃くする
        val frontText = frontColor
        val backText = remember(backColor, colors.surfaceContainerLow) { readableOn(backColor, if (backWarn) colors.error else colors.primary, colors.surfaceContainerLow) }
        val muted = colors.onSurfaceVariant
        val styled = remember(numbers, frontText, backText, muted) {
            androidx.compose.ui.text.buildAnnotatedString {
                withStyle(androidx.compose.ui.text.SpanStyle(color = frontText)) { append(numbers[0]) }
                numbers.getOrNull(1)?.let { second ->
                    // 区切りの「/」は % と同じ色で、前後に空白を入れない（マスター指定 2026-12-11）
                    withStyle(androidx.compose.ui.text.SpanStyle(color = muted)) { append("/") }
                    withStyle(androidx.compose.ui.text.SpanStyle(color = backText)) { append(second) }
                }
                withStyle(androidx.compose.ui.text.SpanStyle(color = muted)) { append("%") }
            }
        }
        Text(styled, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** 1 本の細い線（地の上に使った割合だけ塗り、塗りの先端を丸める）。[fraction] は描くときに読む（伸びるあいだ再構成しない）。 */
@Composable
private fun UsageLineTrack(fraction: () -> Float, color: androidx.compose.ui.graphics.Color, track: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    // 外側の角は 2 本を包む面（親の clip）で丸める。塗りは左端を外へはみ出させ、右の先端だけが丸く見えるようにする
    Box(
        modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(track)
                val width = size.width * fraction()
                if (width > 0f) {
                    val radius = CornerRadius(size.height / 2)
                    drawRoundRect(color, topLeft = Offset(-radius.x, 0f), size = Size(width + radius.x, size.height), cornerRadius = radius)
                }
            },
    )
}

/**
 * [light]（線と同じ明るい色）を、地 [background] の上で文字として読める濃さ（コントラスト比 4.5 以上。WCAG AA）になるまで
 * [strong]（元のテーマの色）へ寄せる。
 */
internal fun readableOn(light: androidx.compose.ui.graphics.Color, strong: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color {
    fun contrast(a: androidx.compose.ui.graphics.Color): Float {
        val la = a.luminance() + 0.05f
        val lb = background.luminance() + 0.05f
        return maxOf(la, lb) / minOf(la, lb)
    }
    var t = 0f
    var color = light
    while (contrast(color) < READABLE_CONTRAST && t < 1f) {
        t = (t + READABLE_STEP).coerceAtMost(1f)
        color = lerp(light, strong, t)
    }
    return color
}

private const val READABLE_CONTRAST = 4.5f
private const val READABLE_STEP = 0.1f

/** 1週間の層を、テーマの色から地の色へ寄せる割合（5時間の層より明るく見せる）。 */
private const val BACK_LAYER_MIX = 0.55f

private const val STRIP_WINDOWS = 2
private const val STRIP_PROVIDERS_PER_ROW = 2

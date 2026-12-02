package jp.miyavi.android.sumahoclaw.feature.chat.composer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import jp.miyavi.android.sumahoclaw.core.data.SettingChoice
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.EffortHeat
import jp.miyavi.android.sumahoclaw.core.designsystem.effortHeatColor

/**
 * 入力欄のピルに出すエフォート。[filled] は塗る区切りの数（off は 0、いちばん低い段階で 1）、
 * [segments] は区切りの数（off を除いた段階の数）、[heat] は色。
 */
@Immutable
internal data class EffortLevel(val filled: Int, val segments: Int, val label: String, val heat: EffortHeat) {
    companion object {
        /** 段階の一覧と今の段階から作る。一覧に無ければ null。 */
        fun of(levels: List<SettingChoice>, id: String?): EffortLevel? {
            val current = levels.firstOrNull { it.id == id } ?: return null
            val steps = levels.filterNot { it.id in OFF_LEVELS }
            if (steps.isEmpty()) return null
            val heat = when (current.id) {
                in HOT_LEVELS -> EffortHeat.HOT
                in WARM_LEVELS -> EffortHeat.WARM
                else -> EffortHeat.NORMAL
            }
            return EffortLevel(steps.indexOf(current) + 1, steps.size, current.label, heat)
        }

        private val OFF_LEVELS = setOf("off", "none")
        private val WARM_LEVELS = setOf("high")
        private val HOT_LEVELS = setOf("xhigh", "max")
    }
}

/**
 * エフォートのゲージ（車のメーターのような、下が平らな半円。マスター指定 2026-12-02）。
 * 区切りの付いた輪は読み込み中の表示に見えたので、つながった 1 本の弧にする。下地の弧の上に、今の段階まで塗る
 * （いちばん低い段階で 1 / 段階の数、off は塗らない。段階の数はシートのスライダーで見せる）。
 * 塗りの色は重さで変える（high は橙、xhigh 以上は赤を primary に混ぜたニュアンスカラー）。
 * 箱は半円の大きさぴったりにして、ピルの中で上下の余白がそろうようにする。
 * 段階を変えたら弧が伸び縮みし（spatial のばね）、色は effects で移る。最初の表示では動かさない。読み上げはピルにまとめる。
 */
@Composable
internal fun EffortGauge(level: EffortLevel, modifier: Modifier = Modifier) {
    val motion = MaterialTheme.motionScheme
    val target = level.filled.toFloat() / level.segments.coerceAtLeast(1)
    val progress = remember { Animatable(target) }
    LaunchedEffect(target) { progress.animateTo(target, motion.defaultSpatialSpec()) }
    val filled by animateColorAsState(effortHeatColor(level.heat), motion.defaultEffectsSpec(), label = "effortGaugeColor")
    val track = MaterialTheme.colorScheme.outlineVariant
    // 高さは半径＋線の太さ（上の線の半分と、丸い線端が平らな辺の下へ出る半分）
    val height = (Dimens.effortGauge - Dimens.effortGaugeStroke) / 2 + Dimens.effortGaugeStroke
    Canvas(modifier.size(Dimens.effortGauge, height)) {
        val stroke = Dimens.effortGaugeStroke.toPx()
        val radius = (size.width - stroke) / 2f
        val topLeft = Offset(stroke / 2f, stroke / 2f)
        val arcSize = Size(radius * 2f, radius * 2f)
        val style = Stroke(stroke, cap = StrokeCap.Round)
        drawArc(track, GAUGE_START, GAUGE_SWEEP, useCenter = false, topLeft = topLeft, size = arcSize, style = style)
        val sweep = GAUGE_SWEEP * progress.value.coerceIn(0f, 1f)
        if (sweep > 0f) drawArc(filled, GAUGE_START, sweep, useCenter = false, topLeft = topLeft, size = arcSize, style = style)
    }
}

/** 弧の始まり（左端）と広がり（上の半円）。 */
private const val GAUGE_START = 180f
private const val GAUGE_SWEEP = 180f

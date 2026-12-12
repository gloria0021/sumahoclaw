package jp.miyavi.android.sumahoclaw.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.materialkolor.PaletteStyle
import com.materialkolor.hct.Hct
import com.materialkolor.material3.dynamicColorScheme
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 端末の「色のコントラスト」（標準・中・高）で、会話の背景が応答の吹き出しに近づかないこと（マスター指摘 2026-12-12:
 * 中・高にすると背景が吹き出しと同じ濃さに近づいて見づらくなった）。
 * 端末の Dynamic Color はコントラストを上げると primaryContainer が濃くなり、それへ寄せていた背景まで暗くなっていた。
 */
@RunWith(RobolectricTestRunner::class)
class ContrastLevelTest {
    private val seeds = listOf(Color(0xFF6A6A24), Color(0xFF3B6EA5), Color(0xFFB3261E), Color(0xFF7D5260))
    private val levels = listOf(0.0, 0.5, 1.0)

    private fun tone(color: Color) = Hct.fromInt(color.toArgb()).tone

    @Test fun backgroundToneDoesNotFollowContrastLevel() {
        for (dark in listOf(false, true)) for (seed in seeds) {
            val tones = levels.map { level ->
                tone(tintedScheme(dynamicColorScheme(seed, dark, contrastLevel = level, style = PaletteStyle.TonalSpot), dark, followsSystemContrast = true).surface)
            }
            // 背景の明るさはコントラストの段階でほとんど変わらない（Tone の差 2 以内）
            assertTrue("seed=$seed dark=$dark tones=$tones", tones.max() - tones.min() <= 2.0)
        }
    }

    @Test fun bubbleStaysApartFromBackgroundAtEveryLevel() {
        for (dark in listOf(false, true)) for (seed in seeds) for (level in levels) {
            val scheme = tintedScheme(dynamicColorScheme(seed, dark, contrastLevel = level, style = PaletteStyle.TonalSpot), dark, followsSystemContrast = true)
            val gap = kotlin.math.abs(tone(scheme.surface) - tone(scheme.surfaceContainerHigh))
            val standard = tintedScheme(dynamicColorScheme(seed, dark, contrastLevel = 0.0, style = PaletteStyle.TonalSpot), dark, followsSystemContrast = true)
            val standardGap = kotlin.math.abs(tone(standard.surface) - tone(standard.surfaceContainerHigh))
            // コントラストを上げても、背景と吹き出しの差は標準より縮まない
            assertTrue("seed=$seed dark=$dark level=$level gap=$gap standard=$standardGap", gap >= standardGap - 0.5)
            // 本文の文字は背景の上で AA 以上
            assertTrue(ColorUtils.calculateContrast(scheme.onSurface.toArgb(), scheme.surface.toArgb()) >= 4.5)
        }
    }
}

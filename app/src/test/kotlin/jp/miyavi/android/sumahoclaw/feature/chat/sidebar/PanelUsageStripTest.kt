package jp.miyavi.android.sumahoclaw.feature.chat.sidebar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import jp.miyavi.android.sumahoclaw.core.data.UsageWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** サイドパネルの下の使用枠（マスター指定 2026-12-11）。 */
class PanelUsageStripTest {
    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return maxOf(la, lb) / minOf(la, lb)
    }

    @Test fun weekNumber_isDarkenedUntilReadable() {
        val background = Color(0xFFF6F2EF)
        val strong = Color(0xFFB3261E)
        val light = Color(0xFFE8B4AE)
        val text = readableOn(light, strong, background)
        assertTrue(contrast(text, background) >= 4.5f)
        // もとから読める色はそのまま
        assertEquals(strong, readableOn(strong, strong, background))
    }

    @Test fun pickPairWithMostUse() {
        val windows = listOf(
            UsageWindow("5h", 0.1f, null, "Gemini"), UsageWindow("week", 0.2f, null, "Gemini"),
            UsageWindow("5h", 0.7f, null, "Claude"), UsageWindow("week", 0.3f, null, "Claude"),
        )
        assertEquals(listOf(0.7f, 0.3f), stripWindows(windows).map { it.usedFraction })
        assertEquals(listOf(0.4f), stripWindows(listOf(UsageWindow("day", 0.4f, null))).map { it.usedFraction })
    }
}

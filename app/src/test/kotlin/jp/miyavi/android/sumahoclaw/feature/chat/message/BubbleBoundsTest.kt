package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.ui.geometry.Offset
import jp.miyavi.android.sumahoclaw.core.data.LinkBubblePlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleBoundsTest {
    // 幅 400・高さ 1000、バブル 48、端から 16、タイトルバーの下 100、入力欄の上 900、上下の間 8、的はバーの下 16
    private val bounds = BubbleBounds(width = 400f, height = 1000f, bubble = 48f, margin = 16f, top = 100f, bottom = 900f, gap = 8f, targetGap = 16f)

    @Test fun firstPlace_isRightEdgeJustAboveComposer() {
        assertEquals(Offset(336f, 844f), bounds.offsetOf(LinkBubblePlace(end = true, fraction = 1f)))
        assertEquals(Offset(16f, 108f), bounds.offsetOf(LinkBubblePlace(end = false, fraction = 0f)))
    }

    @Test fun release_snapsToNearerEdgeAndKeepsHeight() {
        val left = bounds.placeOf(Offset(100f, 476f))
        assertFalse(left.end)
        assertEquals(0.5f, left.fraction, 0.001f)
        val right = bounds.placeOf(Offset(250f, 2000f))
        assertTrue(right.end)
        assertEquals(1f, right.fraction, 0.001f)
    }

    @Test fun dragIsKeptBetweenBars() {
        assertEquals(Offset(0f, 100f), bounds.clampDrag(Offset(-50f, -50f)))
        assertEquals(Offset(352f, 852f), bounds.clampDrag(Offset(999f, 999f)))
    }

    @Test fun target_isTopCenterBelowTitleBar() {
        assertEquals(Offset(176f, 116f), bounds.targetOffset())
        assertTrue(bounds.isOverTarget(Offset(190f, 130f)))
        assertFalse(bounds.isOverTarget(Offset(176f, 300f)))
    }
}

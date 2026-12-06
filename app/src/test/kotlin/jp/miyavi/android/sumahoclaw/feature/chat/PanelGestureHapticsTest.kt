package jp.miyavi.android.sumahoclaw.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 幅 100 の引き出し（閉じ = -100、開き = 0、真ん中 = -50）。 */
class PanelGestureHapticsTest {
    private val g = PanelGestureHaptics()
    private var plays = 0

    private fun drag(offset: Float) = frame(offset, animating = false, targetOpen = false)
    private fun animate(offset: Float, targetOpen: Boolean) = frame(offset, animating = true, targetOpen = targetOpen)
    private fun frame(offset: Float, animating: Boolean, targetOpen: Boolean) {
        if (g.onFrame(offset, offset > -50f, animating, targetOpen)) plays++
    }

    @Test fun slowDragPlaysOnceAtTheMiddle() {
        drag(-100f); drag(-80f); drag(-40f); drag(-20f)
        animate(-10f, targetOpen = true); drag(0f)
        assertEquals(1, plays)
    }

    @Test fun quickFlickPlaysOnRelease() {
        drag(-100f); drag(-90f); drag(-80f)
        animate(-60f, targetOpen = true); animate(-30f, targetOpen = true); animate(0f, targetOpen = true); drag(0f)
        assertEquals(1, plays)
    }

    @Test fun releaseBeforeTheMiddleWithoutFlickDoesNotPlay() {
        drag(-100f); drag(-80f)
        animate(-90f, targetOpen = false); drag(-100f)
        assertEquals(0, plays)
    }

    @Test fun buttonOpenAndTapCloseDoNotPlay() {
        drag(-100f)
        animate(-60f, targetOpen = true); animate(-20f, targetOpen = true); drag(0f)
        animate(-40f, targetOpen = false); animate(-90f, targetOpen = false); drag(-100f)
        assertEquals(0, plays)
    }

    @Test fun dragPastMiddleThenFlickBackPlaysTwice() {
        drag(-100f); drag(-60f); drag(-40f)
        animate(-60f, targetOpen = false); drag(-100f)
        assertEquals(2, plays)
    }
}

package jp.miyavi.android.sumahoclaw.feature.chat

import jp.miyavi.android.sumahoclaw.core.settings.HapticKind
import jp.miyavi.android.sumahoclaw.core.settings.HapticSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyWaiterTest {
    @Test fun finishesOnceForTheSentSession() {
        val waiter = ReplyWaiter()
        waiter.sent("a")
        waiter.opened("a")
        assertTrue(waiter.finished("a"))
        assertFalse(waiter.finished("a"))
    }

    @Test fun touchingCancels() {
        val waiter = ReplyWaiter()
        waiter.sent("a")
        waiter.touched()
        assertFalse(waiter.finished("a"))
    }

    @Test fun notSentDoesNotFinish() {
        assertFalse(ReplyWaiter().finished("a"))
    }

    @Test fun switchingSessionCancels() {
        val waiter = ReplyWaiter()
        waiter.sent("a")
        waiter.opened("b")
        assertFalse(waiter.finished("b"))
        assertFalse(waiter.finished("a"))
    }

    @Test fun newChatAdoptsTheFirstOpenedSession() {
        val waiter = ReplyWaiter()
        waiter.sent(null)
        waiter.opened("new")
        assertTrue(waiter.finished("new"))
    }

    @Test fun hapticSettingsDefaultToAllOnAndRespectMasterSwitch() {
        assertTrue(HapticKind.entries.all { HapticSettings().allows(it) })
        assertFalse(HapticSettings(enabled = false).allows(HapticKind.GESTURE))
        assertFalse(HapticSettings(off = setOf(HapticKind.REPLY_DONE)).allows(HapticKind.REPLY_DONE))
        assertTrue(HapticSettings(off = setOf(HapticKind.REPLY_DONE)).allows(HapticKind.FAILURE))
    }
}

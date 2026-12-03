package jp.miyavi.android.sumahoclaw.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 帯の出し入れ（spec 010 US1・US2、data-model の BrowserRequest）。 */
class TerminalBrowserStateTest {
    private var saved = listOf<String>()
    private val state = TerminalBrowserState(loadDismissed = { saved }, saveDismissed = { saved = it })

    @Test fun cliOpenShowsAndPromptCloses() {
        state.onEvents(listOf(ScanEvent.CliOpen("https://e.com")))
        assertEquals(BrowserRequest("https://e.com", null, BrowserRequest.Source.CLI_OPEN), state.request.value)
        state.onEvents(listOf(ScanEvent.Prompt))
        assertNull(state.request.value)
    }

    @Test fun loginCodeGetsUrlLaterWithoutReplacing() {
        state.onEvents(listOf(ScanEvent.LoginCode("AB12-CD34", null)))
        state.onEvents(listOf(ScanEvent.LoginCode("AB12-CD34", "https://github.com/login/device")))
        assertEquals(BrowserRequest("https://github.com/login/device", "AB12-CD34", BrowserRequest.Source.LOGIN_CODE), state.request.value)
        // 帯が出ているあいだに CLI が開こうとしたら差し替える
        state.onEvents(listOf(ScanEvent.CliOpen("https://github.com/login/device")))
        assertEquals(BrowserRequest.Source.CLI_OPEN, state.request.value?.source)
    }

    @Test fun dismissedRequestDoesNotComeBackWhenReplayed() {
        val replay = listOf(ScanEvent.LoginCode("AB12-CD34", "https://g.com"))
        state.onEvents(replay)
        state.dismiss()
        assertNull(state.request.value)
        assertEquals(1, saved.size)
        state.clear()
        state.onEvents(replay)
        assertNull(state.request.value)
        state.onEvents(listOf(ScanEvent.CliOpen("https://other.example")))
        assertEquals("https://other.example", state.request.value?.url)
    }

    @Test fun dismissedKeysAreCapped() {
        repeat(20) { i ->
            state.onEvents(listOf(ScanEvent.CliOpen("https://e.com/$i")))
            state.dismiss()
        }
        assertEquals(16, saved.size)
        assertEquals(BrowserRequest("https://e.com/19", null, BrowserRequest.Source.CLI_OPEN).key, saved.last())
    }

    @Test fun openFailedMarksCurrentOrShowsTapRequest() {
        state.openFailed("https://tap.example")
        assertEquals(BrowserRequest("https://tap.example", null, BrowserRequest.Source.TAP, openFailed = true), state.request.value)
        state.dismiss()
        assertTrue(saved.isEmpty())
        state.onEvents(listOf(ScanEvent.CliOpen("https://e.com")))
        state.openFailed("https://e.com")
        assertTrue(state.request.value!!.openFailed)
    }

    @Test fun linksAreDedupedAndCapped() {
        repeat(300) { state.onEvents(listOf(ScanEvent.LinkText("t$it", "https://e.com/$it"))) }
        state.onEvents(listOf(ScanEvent.LinkText("t299", "https://e.com/299")))
        assertEquals(MAX_TERMINAL_LINKS, state.links.size)
        assertEquals(TerminalLink("t299", "https://e.com/299"), state.links.last())
        state.clear()
        assertTrue(state.links.isEmpty())
    }
}

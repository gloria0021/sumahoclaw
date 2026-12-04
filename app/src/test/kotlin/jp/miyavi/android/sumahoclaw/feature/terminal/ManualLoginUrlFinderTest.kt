package jp.miyavi.android.sumahoclaw.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** スマホでも終われるログインの URL を帯に出す（自動で戻る URL より優先する）。 */
class ManualLoginUrlFinderTest {
    private val codeUrl = "https://claude.ai/oauth/authorize?code=true&client_id=x&redirect_uri=https%3A%2F%2Fplatform.claude.com%2Foauth%2Fcode%2Fcallback&code_challenge=y&state=z"
    private val localUrl = "https://claude.com/cai/oauth/authorize?code=true&client_id=x&redirect_uri=http%3A%2F%2Flocalhost%3A54545%2Fcallback&code_challenge=y&state=z"

    private fun scan(text: String): List<ScanEvent> = TerminalOutputScanner().scan(text).events

    @Test fun claudeManualUrl_isFound_loopbackIsNot() {
        val events = scan("Opening browser to sign in…\r\n$localUrl\r\nIf the browser didn't open, visit:\r\n$codeUrl\r\nPaste code here if prompted > ")
        assertEquals(listOf(ScanEvent.LoginUrl(codeUrl)), events)
    }

    @Test fun opaqueUrl_afterHint() {
        val opaque = "https://claude.ai/oauth/authorize?" + "x".repeat(43)
        assertEquals(listOf(ScanEvent.LoginUrl(opaque)), scan("If the browser didn't open, visit:\r\n$opaque\r\n"))
        // 案内の無い短い形は採らない
        assertEquals(emptyList<ScanEvent>(), scan("$opaque\r\n"))
    }

    @Test fun wrappedUrl_isJoined() {
        val events = scan("If the browser didn't open, visit:\r\n${codeUrl.take(50)}\r\n${codeUrl.drop(50)}\r\nPaste code here if prompted > ")
        assertEquals(ScanEvent.LoginUrl(codeUrl), events.last())
    }

    @Test fun bandKeepsCodeUrl_overLoopbackCliOpen() {
        var saved = listOf<String>()
        val state = TerminalBrowserState(loadDismissed = { saved }, saveDismissed = { saved = it })
        // CLI が自動で戻る URL を開こうとした → 帯に出る。そのあと手で開く用の URL が出たら差し替える
        state.onEvents(listOf(ScanEvent.CliOpen(localUrl)))
        state.onEvents(listOf(ScanEvent.LoginUrl(codeUrl)))
        assertEquals(BrowserRequest(codeUrl, null, BrowserRequest.Source.LOGIN_URL), state.request.value)
        // 順番が逆でも、コードを出す URL を残す
        state.onEvents(listOf(ScanEvent.CliOpen(localUrl)))
        assertEquals(codeUrl, state.request.value?.url)
        state.onEvents(listOf(ScanEvent.Prompt))
        assertNull(state.request.value)
    }
}

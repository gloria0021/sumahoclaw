package jp.miyavi.android.sumahoclaw.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `claude auth login` の出力の読み取りと、ログインの URL の見分け方（OpenClawTweak の試験と同じ例）。 */
class ClaudeLoginOutputTest {
    private val codeUrl = "https://claude.ai/oauth/authorize?code=true&client_id=x&redirect_uri=https%3A%2F%2Fplatform.claude.com%2Foauth%2Fcode%2Fcallback&code_challenge=y&state=z"
    private val localUrl = "https://claude.com/cai/oauth/authorize?code=true&client_id=x&redirect_uri=http%3A%2F%2Flocalhost%3A54545%2Fcallback&code_challenge=y&state=z"

    @Test fun picksCodeUrl_notLoopback() {
        val out = "Opening browser to sign in…\r\n$localUrl\r\nIf the browser didn't open, visit:\r\n\u001b[1m$codeUrl\u001b[0m\r\nPaste code here if prompted > "
        val clean = ClaudeLoginOutput.strip(out)
        assertTrue(ClaudeLoginOutput.waitingForCode(clean))
        assertEquals(codeUrl, ClaudeLoginOutput.loginUrl(clean))
    }

    @Test fun opaqueUrl_onlyInManualSlot() {
        val opaque = "https://claude.ai/oauth/authorize?" + "x".repeat(43)
        assertEquals(opaque, ClaudeLoginOutput.loginUrl("If the browser didn't open, visit:\r\n$opaque\r\nPaste code here if prompted > "))
        assertNull(ClaudeLoginOutput.loginUrl("$opaque\r\nPaste code here if prompted > "))
    }

    @Test fun rejectsOtherHostsAndMissingParams() {
        assertNull(ClaudeLoginOutput.loginUrl("https://evil.example/oauth/authorize?code=true&client_id=x&redirect_uri=https%3A%2F%2Fplatform.claude.com%2Foauth%2Fcode%2Fcallback&code_challenge=y&state=z\n"))
        assertNull(ClaudeLoginOutput.loginUrl(codeUrl.replace("&state=z", "") + "\n"))
        assertNull(ClaudeLoginOutput.loginUrl("$localUrl\n"))
    }

    @Test fun codeFormat() {
        assertEquals("abc-DEF_123#st.ate", ClaudeLoginOutput.normalizeCode("  abc-DEF_123#st.ate \n"))
        assertNull(ClaudeLoginOutput.normalizeCode("abc def"))
        assertNull(ClaudeLoginOutput.normalizeCode("abc\rclaude"))
        assertNull(ClaudeLoginOutput.normalizeCode(""))
    }

    @Test fun success_needsTextAndExitZero() {
        assertTrue(ClaudeLoginOutput.succeeded("code\r\nLogin successful.\r\n", 0))
        assertFalse(ClaudeLoginOutput.succeeded("code\r\nLogin successful.\r\n", 1))
        assertFalse(ClaudeLoginOutput.succeeded("OAuth error: invalid code\r\n", 0))
    }

    @Test fun redirectKinds() {
        assertTrue(OAuthLoginUrl.isLoopbackRedirect(localUrl))
        assertFalse(OAuthLoginUrl.isRemoteRedirect(localUrl))
        assertTrue(OAuthLoginUrl.isRemoteRedirect(codeUrl))
        assertFalse(OAuthLoginUrl.isLoopbackRedirect(codeUrl))
        assertTrue(OAuthLoginUrl.isLoopbackRedirect("https://a.example/authorize?redirect_uri=http%3A%2F%2F127.0.0.1%3A8976%2F"))
        assertFalse(OAuthLoginUrl.isRemoteRedirect("https://github.com/login/device"))
    }
}

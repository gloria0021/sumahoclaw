package jp.miyavi.android.sumahoclaw.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

/** ログインのコード（spec 010 research R6）。文言は gh・codex の手元の版の出力から写した。 */
class LoginCodeFinderTest {
    private fun lines(text: String): List<ScanEvent.LoginCode> {
        val finder = LoginCodeFinder()
        return text.lines().mapNotNull(finder::onLine)
    }

    @Test fun gh_codeThenUrl() {
        val out = """
            ! First copy your one-time code: 1A2B-3C4D
            Press Enter to open https://github.com/login/device in your browser...
        """.trimIndent()
        assertEquals(
            listOf(ScanEvent.LoginCode("1A2B-3C4D", null), ScanEvent.LoginCode("1A2B-3C4D", "https://github.com/login/device")),
            lines(out),
        )
    }

    @Test fun codex_urlThenCodeOnNextLine() {
        val out = """
            Follow these steps to sign in with ChatGPT using device code authorization:
            1. Open this link in your browser and sign in to your account
               https://auth.openai.com/codex/device
            2. Enter this one-time code (expires in 15 minutes)
               ABCD-EFGH2
        """.trimIndent()
        assertEquals(listOf(ScanEvent.LoginCode("ABCD-EFGH2", "https://auth.openai.com/codex/device")), lines(out))
    }

    @Test fun ignoresCodeShapesWithoutKeyword() {
        assertEquals(emptyList<ScanEvent.LoginCode>(), lines("commit 1A2B-3C4D\nuuid 123e4567-e89b-12d3-a456-426614174000\nhttps://example.com"))
    }

    @Test fun ignoresKeywordWithoutCode() {
        assertEquals(emptyList<ScanEvent.LoginCode>(), lines("Enter the code shown in your browser:\n\n> "))
    }

    @Test fun keywordOnlyReachesTwoMoreLines() {
        assertEquals(emptyList<ScanEvent.LoginCode>(), lines("your one-time code:\na\nb\nc\nAAAA-BBBB"))
    }

    @Test fun trimUrlEnd() {
        assertEquals("https://e.com/a", "https://e.com/a.".trimUrlEnd())
        assertEquals("https://en.wikipedia.org/wiki/A_(b)", "https://en.wikipedia.org/wiki/A_(b)".trimUrlEnd())
        assertEquals("https://e.com/x", "https://e.com/x),".trimUrlEnd())
    }
}

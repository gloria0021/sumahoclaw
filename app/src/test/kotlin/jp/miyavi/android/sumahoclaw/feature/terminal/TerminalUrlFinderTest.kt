package jp.miyavi.android.sumahoclaw.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 押した位置の URL（spec 010 research R3・R4）。 */
class TerminalUrlFinderTest {
    private val line = "open https://accounts.google.com/o/oauth2/auth?client_id=1&scope=a+b (then paste)."

    @Test fun findsUrlCoveringOffset() {
        val start = line.indexOf("https")
        val url = "https://accounts.google.com/o/oauth2/auth?client_id=1&scope=a+b"
        assertEquals(url, terminalUrlAt(line, start, emptyList()))
        assertEquals(url, terminalUrlAt(line, start + url.length - 1, emptyList()))
        assertNull(terminalUrlAt(line, start + url.length, emptyList()))
        assertNull(terminalUrlAt(line, 0, emptyList()))
    }

    @Test fun trailingPunctuationIsNotPartOfUrl() {
        val text = "see https://e.com/x."
        assertNull(terminalUrlAt(text, text.length - 1, emptyList()))
        assertEquals("https://e.com/x", terminalUrlAt(text, text.length - 2, emptyList()))
    }

    @Test fun hyperlinkTextWinsAndNewestFirst() {
        val text = "→ Click here to authenticate"
        val links = listOf(TerminalLink("Click here to authenticate", "https://old.example"), TerminalLink("Click here to authenticate", "https://new.example"))
        assertEquals("https://new.example", terminalUrlAt(text, text.indexOf("here"), links))
        assertNull(terminalUrlAt(text, 0, links))
    }

    @Test fun nothingOnWhitespaceOrOutOfRange() {
        assertNull(terminalUrlAt("a https://e.com", 1, emptyList()))
        assertNull(terminalUrlAt("a", 5, emptyList()))
    }
}

package jp.miyavi.android.sumahoclaw.feature.terminal

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 出力の読み取りの段（spec 010 research R5）。 */
class TerminalOutputScannerTest {
    private val nonce = "0123456789abcdef0123456789abcdef"
    private fun open(url: String, n: String = nonce, end: String = "\u0007") =
        "\u001b]7770;sumahoclaw;$n;open;${Base64.getEncoder().encodeToString(url.toByteArray())}$end"
    private val prompt = "\u001b]7770;sumahoclaw;$nonce;prompt\u0007"

    private fun scanAll(scanner: TerminalOutputScanner, chunks: List<String>): ScanResult {
        val results = chunks.map(scanner::scan)
        return ScanResult(results.joinToString("") { it.text }, results.flatMap { it.events })
    }

    @Test fun passesEverythingExceptAppMarkers() {
        val other = "\u001b[31mred\u001b[0m \u001b]0;title\u0007 \u001b(B x\u001b]8;;https://e.com\u001b\\link\u001b]8;;\u001b\\\r\n"
        val input = "a" + open("https://example.com") + other + prompt + "$ "
        val result = TerminalOutputScanner(nonce).scan(input)
        assertEquals("a" + other + "$ ", result.text)
        assertEquals(
            listOf(ScanEvent.CliOpen("https://example.com"), ScanEvent.LinkText("link", "https://e.com"), ScanEvent.Prompt),
            result.events,
        )
    }

    @Test fun sameResultWhenSplitIntoSingleChars() {
        val input = "x\u001b[1m" + open("https://example.com/a", end = "\u001b\\") + "y\u001b]8;;https://e.com\u0007Click here\u001b]8;;\u0007\n" + prompt
        val whole = TerminalOutputScanner(nonce).scan(input)
        val split = scanAll(TerminalOutputScanner(nonce), input.map(Char::toString))
        assertEquals(whole, split)
        assertEquals("x\u001b[1my\u001b]8;;https://e.com\u0007Click here\u001b]8;;\u0007\n", whole.text)
    }

    @Test fun wrongNonceOrNoNonceIsPassedThrough() {
        val foreign = open("https://example.com", n = "ffffffffffffffffffffffffffffffff")
        assertEquals(ScanResult(foreign, emptyList()), TerminalOutputScanner(nonce).scan(foreign))
        assertEquals(ScanResult(prompt, emptyList()), TerminalOutputScanner(null).scan(prompt))
    }

    @Test fun overlongOscIsPassedThroughUnread() {
        val long = "\u001b]7770;" + "x".repeat(9_000) + "\u0007tail"
        val result = TerminalOutputScanner(nonce).scan(long)
        assertEquals(long, result.text)
        assertTrue(result.events.isEmpty())
    }

    @Test fun nonWebHyperlinksAreNotRemembered() {
        val input = "\u001b]8;;file:///home/a.txt\u0007a.txt\u001b]8;;\u0007\n"
        assertTrue(TerminalOutputScanner(nonce).scan(input).events.isEmpty())
    }

    @Test fun findsLoginCodeAndResetsOnPrompt() {
        val scanner = TerminalOutputScanner(nonce)
        val gh = "! First copy your one-time code: \u001b[1mAB12-CD34\u001b[0m\r\nPress Enter to open https://github.com/login/device in your browser...\r\n"
        assertEquals(
            listOf(ScanEvent.LoginCode("AB12-CD34", null), ScanEvent.LoginCode("AB12-CD34", "https://github.com/login/device")),
            scanner.scan(gh).events,
        )
        assertEquals(listOf(ScanEvent.Prompt), scanner.scan(prompt).events)
        // 新しいコマンドでは同じコードでも見つけ直す
        assertEquals(ScanEvent.LoginCode("AB12-CD34", null), scanner.scan(gh).events.first())
    }

    @Test fun carriageReturnOverwritesLine() {
        val scanner = TerminalOutputScanner(nonce)
        val events = scanner.scan("progress 10%\rprogress 100%\r\none-time code: WXYZ-1234\n").events
        assertEquals(listOf(ScanEvent.LoginCode("WXYZ-1234", null)), events)
    }
}

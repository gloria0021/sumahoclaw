package jp.miyavi.android.sumahoclaw.core.data

import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.TimeUnit
import jp.miyavi.android.sumahoclaw.feature.terminal.ScanEvent
import jp.miyavi.android.sumahoclaw.feature.terminal.TerminalOutputScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 準備のコマンドとアプリの印（spec 010 contracts/terminal-markers.md）。 */
class TerminalBrowserHookTest {
    private val nonce = "0123456789abcdef0123456789abcdef"
    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())

    @Test fun nonce_is32HexChars() {
        val a = TerminalBrowserHook.newNonce()
        assertTrue(a.matches(Regex("[0-9a-f]{32}")))
        assertTrue(a != TerminalBrowserHook.newNonce())
    }

    @Test fun parse_openAndPrompt() {
        assertEquals(AppMarker.Open("https://example.com/a?b=1&c=2"),
            TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;open;${b64("https://example.com/a?b=1&c=2")}", nonce))
        assertEquals(AppMarker.Prompt, TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;prompt", nonce))
    }

    @Test fun parse_rejectsWrongNonceShapeAndUrl() {
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;ffff;prompt", nonce))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;prompt", null))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;prompt;x", nonce))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;open;***", nonce))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;open;${b64("file:///etc/passwd")}", nonce))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;open;${b64("javascript:alert(1)")}", nonce))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;open;${b64("https://a b")}", nonce))
        assertNull(TerminalBrowserHook.parseMarker("7770;sumahoclaw;$nonce;open;${b64("https://e.com/" + "x".repeat(2_100))}", nonce))
        assertNull(TerminalBrowserHook.parseMarker("0;title", nonce))
    }

    @Test fun hookCommand_isOneLineWithoutControlChars() {
        val line = TerminalBrowserHook.hookCommand(nonce)
        assertTrue(line.endsWith("\r"))
        assertTrue(line.startsWith(" "))
        assertTrue(line.dropLast(1).none { it < ' ' })
    }

    private fun run(shell: List<String>, input: String): String {
        val home = Files.createTempDirectory("hookhome").toFile()
        try {
            val process = ProcessBuilder(shell).redirectErrorStream(true).apply {
                environment()["HOME"] = home.path
                environment()["TMPDIR"] = home.path
                environment().remove("BROWSER")
                environment().remove("PROMPT_COMMAND")
            }.start()
            process.outputStream.use { it.write(input.toByteArray()) }
            val out = process.inputStream.bufferedReader().readText()
            check(process.waitFor(20, TimeUnit.SECONDS)) { "timeout" }
            return out
        } finally {
            home.deleteRecursively()
        }
    }

    private fun events(output: String): List<ScanEvent> = TerminalOutputScanner(nonce).scan(output).events

    @Test fun realShell_bashReportsOpenAndPrompt() {
        assumeTrue(File("/bin/bash").canExecute())
        val url = "https://example.com/login?a=1&b=it's"
        val out = run(
            listOf("/bin/bash", "--norc", "--noprofile", "-i"),
            TerminalBrowserHook.hookCommand(nonce).replace('\r', '\n') +
                "\"\$BROWSER\" \"$url\"\n" + "exit\n",
        )
        val events = events(out)
        assertTrue(out, ScanEvent.CliOpen(url) in events)
        assertTrue(out, ScanEvent.Prompt in events)
    }

    @Test fun realShell_keepsExistingPromptCommand() {
        assumeTrue(File("/bin/bash").canExecute())
        val out = run(
            listOf("/bin/bash", "--norc", "--noprofile", "-i"),
            "PROMPT_COMMAND='echo before-prompt'\n" + TerminalBrowserHook.hookCommand(nonce).replace('\r', '\n') + "true\nexit\n",
        )
        assertTrue(out, out.contains("before-prompt"))
        assertTrue(out, ScanEvent.Prompt in events(out))
    }

    @Test fun realShell_posixShReportsOpen() {
        assumeTrue(File("/bin/sh").canExecute())
        val out = run(listOf("/bin/sh"), TerminalBrowserHook.hookCommand(nonce).replace('\r', '\n') + "\"\$BROWSER\" https://example.com/x\n")
        assertEquals(out, listOf(ScanEvent.CliOpen("https://example.com/x")), events(out))
    }

    @Test fun realShell_pythonWebbrowserUsesHook() {
        assumeTrue(File("/bin/bash").canExecute() && runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val out = run(
            listOf("/bin/bash", "--norc", "--noprofile"),
            TerminalBrowserHook.hookCommand(nonce).replace('\r', '\n') +
                "unset DISPLAY WAYLAND_DISPLAY; python3 -m webbrowser https://example.com/py\n",
        )
        assertTrue(out, ScanEvent.CliOpen("https://example.com/py") in events(out))
    }
}

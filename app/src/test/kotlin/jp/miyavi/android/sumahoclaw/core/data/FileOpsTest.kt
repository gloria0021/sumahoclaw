package jp.miyavi.android.sumahoclaw.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileOpsTest {
    @Test
    fun validateName_rejectsUnsafeNames() {
        assertEquals(NameError.EMPTY, validateName(" "))
        assertEquals(NameError.SLASH, validateName("a/b"))
        assertEquals(NameError.SLASH, validateName("../x"))
        assertEquals(NameError.DOT, validateName(".."))
        assertEquals(NameError.CONTROL, validateName("a\nb"))
        assertEquals(NameError.TOO_LONG, validateName("あ".repeat(86)))
        assertEquals(NameError.EXISTS, validateName("a.txt", listOf("a.txt")))
        assertNull(validateName(".env"))
        assertNull(validateName("it's.md"))
    }

    @Test
    fun secretNames() {
        assertTrue(isSecretName(".env"))
        assertTrue(isSecretName("app/.env.local"))
        assertTrue(isSecretName("server.PEM"))
        assertTrue(isSecretName("client_secret.json"))
        assertFalse(isSecretName("README.md"))
        assertFalse(isSecretName("environment.kt"))
    }

    @Test
    fun parse_ignoresEchoedCommand_andReadsCode() {
        val nonce = "abc123"
        val echoed = fileOpCommand(FileOp.Delete("x", false), "/w", nonce)
        assertNull(parseFileOpOutput(echoed, nonce))
        assertEquals(FileOpResult.Done, parseFileOpOutput(echoed + "\u001eabc123:0\u001e\r\n", nonce))
        assertEquals(FileOpResult.AlreadyExists, parseFileOpOutput("\u001eabc123:2\u001e", nonce))
        assertEquals(FileOpResult.OutsideRoot, parseFileOpOutput("\u001eabc123:3\u001e", nonce))
        assertEquals(FileOpResult.NotFound, parseFileOpOutput("\u001eabc123:5\u001e", nonce))
        assertEquals(
            FileOpResult.Failed("rm: cannot remove 'a': Permission denied"),
            parseFileOpOutput("\u001b[31mrm: cannot remove 'a': Permission denied\u001b[0m\r\n\u001eabc123:1\u001e", nonce),
        )
        // 別の nonce の印は無視する
        assertNull(parseFileOpOutput("\u001eother:0\u001e", nonce))
    }

    /** 組み立てた入力を本物の sh に流して、作業フォルダの中だけで動くことを確かめる（sh の無い環境では飛ばす）。 */
    @Test
    fun command_runsInRealShell() {
        assumeTrue(File("/bin/sh").canExecute())
        val base = Files.createTempDirectory("fileops").toFile()
        val root = File(base, "root").apply { mkdirs() }
        File(base, "outside").mkdirs()
        Files.createSymbolicLink(File(root, "link").toPath(), File(base, "outside").toPath())
        fun run(op: FileOp): FileOpResult? {
            val input = fileOpCommand(op, root.path, "n0nce").replace("\r", "\n").replace("stty -echo; ", "")
            val process = ProcessBuilder("/bin/sh").redirectErrorStream(true).start()
            process.outputStream.use { it.write(input.toByteArray()) }
            val out = process.inputStream.bufferedReader().readText()
            process.waitFor()
            return parseFileOpOutput(out, "n0nce")
        }
        try {
            assertEquals(FileOpResult.Done, run(FileOp.CreateFile("", "it's.txt")))
            assertTrue(File(root, "it's.txt").exists())
            assertEquals(FileOpResult.AlreadyExists, run(FileOp.CreateFile("", "it's.txt")))
            assertEquals(FileOpResult.OutsideRoot, run(FileOp.CreateFile("link", "x")))
            assertEquals(FileOpResult.Done, run(FileOp.CreateFolder("", "d")))
            assertEquals(FileOpResult.Done, run(FileOp.Rename("it's.txt", "b.txt")))
            assertTrue(File(root, "b.txt").exists())
            assertEquals(FileOpResult.OutsideRoot, run(FileOp.Delete(".", true)))
            assertEquals(FileOpResult.Done, run(FileOp.Delete("d", true)))
            assertEquals(FileOpResult.NotFound, run(FileOp.Delete("nope", false)))
            assertEquals(FileOpResult.Done, run(FileOp.Delete("link", false)))
            assertTrue(File(base, "outside").exists())
            // アップロード: 一時置き場から置く。同じ名前は上書きを選んだときだけ、フォルダは置き換えない
            fun staged(text: String) = listOf(File.createTempFile("upload", ".bin", base).apply { writeText(text) }.path)
            assertEquals(FileOpResult.Done, run(FileOp.Place("", "up load.txt", staged("one"), overwrite = false)))
            assertEquals("one", File(root, "up load.txt").readText())
            assertEquals(FileOpResult.AlreadyExists, run(FileOp.Place("", "up load.txt", staged("two"), overwrite = false)))
            assertEquals(FileOpResult.Done, run(FileOp.Place("", "up load.txt", staged("two"), overwrite = true)))
            assertEquals("two", File(root, "up load.txt").readText())
            // 分けて送った断片は順につなげて 1 つにし、断片は消す（マスター指定 2026-12-15。200 MB まで）
            val parts = listOf("第一", "-2-", "三").map { File.createTempFile("part", ".bin", base).apply { writeText(it) } }
            assertEquals(FileOpResult.Done, run(FileOp.Place("", "joined.bin", parts.map { it.path }, overwrite = false)))
            assertEquals("第一-2-三", File(root, "joined.bin").readText())
            assertTrue(parts.none(File::exists))
            // 断片が 1 つでも欠けていれば置かない
            val partial = listOf(File.createTempFile("part", ".bin", base).apply { writeText("a") }.path, File(base, "gone").path)
            assertEquals(FileOpResult.NotFound, run(FileOp.Place("", "half.bin", partial, overwrite = false)))
            assertTrue(!File(root, "half.bin").exists())
            // 送り終えなかった断片を消す
            assertEquals(FileOpResult.Done, run(FileOp.Discard(partial)))
            assertTrue(!File(partial.first()).exists())
            assertEquals(FileOpResult.Done, run(FileOp.CreateFolder("", "dir")))
            assertEquals(FileOpResult.AlreadyExists, run(FileOp.Place("", "dir", staged("x"), overwrite = true)))
            Files.createSymbolicLink(File(root, "link2").toPath(), File(base, "outside").toPath())
            assertEquals(FileOpResult.OutsideRoot, run(FileOp.Place("link2", "x", staged("x"), overwrite = false)))
            assertEquals(FileOpResult.NotFound, run(FileOp.Place("", "y", listOf(File(base, "missing").path), overwrite = false)))
            // 同じ名前のリンクがあれば、上書きを選んでもリンクの先に書かない
            Files.createSymbolicLink(File(root, "trap.txt").toPath(), File(base, "outside/victim.txt").toPath())
            assertEquals(FileOpResult.AlreadyExists, run(FileOp.Place("", "trap.txt", staged("x"), overwrite = true)))
            assertTrue(!File(base, "outside/victim.txt").exists())
            // 置く先がフォルダ（へのリンク）でも、その中には置かない
            File(root, "adir").mkdirs()
            Files.createSymbolicLink(File(root, "dirlink").toPath(), File(base, "outside").toPath())
            assertEquals(FileOpResult.AlreadyExists, run(FileOp.Place("", "dirlink", staged("x"), overwrite = false)))
            assertTrue(File(base, "outside").list()!!.none { it.startsWith(".sumahoclaw-upload") || it.startsWith("upload") })
            assertTrue(root.listFiles()!!.none { it.name.startsWith(".sumahoclaw-upload") })
        } finally {
            base.deleteRecursively()
        }
    }

    @Test fun uploadChunks_splitsAt12MB() {
        assertEquals(1, uploadChunks(0))
        assertEquals(1, uploadChunks(UPLOAD_CHUNK_BYTES.toLong()))
        assertEquals(2, uploadChunks(UPLOAD_CHUNK_BYTES + 1L))
        assertEquals(17, uploadChunks(MAX_UPLOAD_BYTES.toLong()))
    }
}

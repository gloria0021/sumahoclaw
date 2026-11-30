package jp.miyavi.android.sumahoclaw.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GitHistoryTest {

    private fun commit(hash: String, vararg parents: String) = GitCommit(hash, parents.toList(), emptyList(), "a", 0, hash)

    @Test
    fun layout_linearHistoryStaysOnMainColumn() {
        val rows = layoutGraph(listOf(commit("c", "b"), commit("b", "a"), commit("a")))
        assertEquals(listOf(0, 0, 0), rows.map { it.column })
        assertTrue(rows.all { it.main && it.width == 1 })
        assertEquals(emptyList<GraphEdge>(), rows[0].top)
        assertEquals(listOf(GraphEdge(0, 0, true)), rows[0].bottom)
        assertEquals(emptyList<GraphEdge>(), rows[2].bottom)
    }

    @Test
    fun layout_mergeOpensSideLaneAndJoinsBack() {
        // m = merge(b, f)、f は分岐した側、b と f の親は a
        val rows = layoutGraph(listOf(commit("m", "b", "f"), commit("f", "a"), commit("b", "a"), commit("a")))
        assertTrue(rows[0].merge)
        assertEquals(listOf(GraphEdge(0, 0, true), GraphEdge(0, 1, false)), rows[0].bottom)
        assertEquals(1, rows[1].column)
        assertFalse(rows[1].main)
        assertEquals(listOf(GraphEdge(0, 0, true), GraphEdge(1, 1, false)), rows[1].top)
        assertEquals(0, rows[2].column)
        // a は 2 つの列から待たれ、点へ寄る
        assertEquals(listOf(GraphEdge(0, 0, true), GraphEdge(1, 0, false)), rows[3].top)
        assertEquals(2, rows[3].width)
    }

    @Test
    fun decorations() {
        assertEquals(
            listOf(
                GitRef("main", GitRefKind.CURRENT),
                GitRef("origin/main", GitRefKind.REMOTE),
                GitRef("v1.0", GitRefKind.TAG),
                GitRef("feature/x", GitRefKind.BRANCH),
            ),
            parseDecorations("HEAD -> refs/heads/main, refs/remotes/origin/main, refs/remotes/origin/HEAD, tag: refs/tags/v1.0, refs/heads/feature/x"),
        )
        assertEquals(listOf(GitRef("HEAD", GitRefKind.DETACHED_HEAD)), parseDecorations("HEAD"))
        assertEquals(emptyList<GitRef>(), parseDecorations(""))
    }

    @Test
    fun parse_waitsForEndMarkerAndIgnoresEchoedInput() {
        val echoed = gitLogCommand("/tmp/x", 0, 10, "n0nce")
        assertNull(parseGitLogOutput(echoed, "n0nce", 10))
        assertEquals(GitResult.NotGit, parseGitLogOutput(echoed + "\u001en0nce:b\u001e\r\n\u001en0nce:3\u001e\r\n", "n0nce", 10))
        assertEquals(GitResult.Empty, parseGitLogOutput("\u001en0nce:b\u001e\u001en0nce:5\u001e", "n0nce", 10))
    }

    @Test
    fun script_readsRealRepository() {
        assumeTrue(File("/bin/sh").canExecute() && runCatching { ProcessBuilder("git", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val base = Files.createTempDirectory("githistory").toFile()
        val root = File(base, "repo ' x").apply { mkdirs() }
        fun git(vararg args: String) {
            val p = ProcessBuilder(listOf("git", "-c", "user.name=テスト", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + args)
                .directory(root).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            check(p.waitFor() == 0) { out }
        }
        fun run(input: String): String {
            val process = ProcessBuilder("/bin/sh").redirectErrorStream(true).start()
            process.outputStream.use { it.write(input.replace("\r", "\n").replace("stty -echo; ", "").toByteArray()) }
            val out = process.inputStream.bufferedReader().readText()
            process.waitFor()
            return out
        }
        try {
            assertEquals(GitResult.NotGit, parseGitLogOutput(run(gitLogCommand(root.path, 0, 10, "n")), "n", 10))
            git("init", "-q", "-b", "main")
            assertEquals(GitResult.Empty, parseGitLogOutput(run(gitLogCommand(root.path, 0, 10, "n")), "n", 10))
            File(root, "a.txt").writeText("one\n")
            git("add", "."); git("commit", "-q", "-m", "最初")
            git("checkout", "-q", "-b", "feature/x")
            File(root, "b.txt").writeText("two\n")
            File(root, "bin.dat").writeBytes(byteArrayOf(0, 1, 2, 0))
            git("add", "."); git("commit", "-q", "-m", "横の作業\n\n本文の行")
            git("checkout", "-q", "main")
            File(root, "a.txt").writeText("one\nmore\n")
            git("commit", "-q", "-am", "本流")
            git("merge", "-q", "--no-ff", "-m", "Merge feature/x", "feature/x")
            git("tag", "v1")
            git("mv", "a.txt", "renamed.txt"); git("commit", "-q", "-m", "rename")

            val page = (parseGitLogOutput(run(gitLogCommand(root.path, 0, 3, "n")), "n", 3) as GitResult.Ok).value
            // --topo-order はマージの横の側を先に出す（git log --graph と同じ）
            assertEquals(listOf("rename", "Merge feature/x", "横の作業"), page.commits.map { it.subject })
            assertTrue(page.hasMore)
            assertEquals(listOf(GitRef("main", GitRefKind.CURRENT)), page.commits[0].refs)
            assertEquals(listOf(GitRef("v1", GitRefKind.TAG)), page.commits[1].refs)
            assertEquals(2, page.commits[1].parents.size)
            assertEquals("テスト", page.commits[0].author)
            val rest = (parseGitLogOutput(run(gitLogCommand(root.path, 3, 3, "n")), "n", 3) as GitResult.Ok).value
            assertEquals(listOf("本流", "最初"), rest.commits.map { it.subject })
            assertFalse(rest.hasMore)
            assertEquals(listOf(GitRef("feature/x", GitRefKind.BRANCH)), page.commits[2].refs)
            // 続けて並べると、横の作業は列 1、本流は列 0
            assertEquals(listOf(0, 0, 1, 0, 0), layoutGraph(page.commits + rest.commits).map { it.column })

            val rename = (parseGitShowOutput(run(gitShowCommand(root.path, page.commits[0].hash, "n")), "n") as GitResult.Ok).value
            assertEquals("renamed", rename.files.single().status)
            assertEquals("a.txt", rename.files.single().oldPath)
            assertEquals("renamed.txt", rename.files.single().path)

            // マージは一番目の親との差分（横の作業の分）
            val merge = (parseGitShowOutput(run(gitShowCommand(root.path, page.commits[1].hash, "n")), "n") as GitResult.Ok).value
            assertEquals(listOf("b.txt", "bin.dat"), merge.files.map { it.path })
            assertEquals("added", merge.files[0].status)
            assertTrue(merge.files[0].patch!!.contains("+two"))
            assertTrue(merge.files[1].binary)
            assertNull(merge.files[1].patch)

            val side = (parseGitShowOutput(run(gitShowCommand(root.path, page.commits[2].hash, "n")), "n") as GitResult.Ok).value
            assertEquals("横の作業\n\n本文の行", side.message)
            assertEquals(1, side.additions)

            assertEquals(GitResult.Empty, parseGitShowOutput(run(gitShowCommand(root.path, "0123456789abcdef", "n")), "n"))
            // 差分を切ったときは、途中までのファイルの中身を出さない
            val cut = (parseGitShowOutput(run(gitShowCommand(root.path, page.commits[1].hash, "n", maxPatchBytes = 40)), "n", maxPatchBytes = 40) as GitResult.Ok).value
            assertTrue(cut.truncated)
            assertNull(cut.files[0].patch)
        } finally {
            base.deleteRecursively()
        }
    }
}

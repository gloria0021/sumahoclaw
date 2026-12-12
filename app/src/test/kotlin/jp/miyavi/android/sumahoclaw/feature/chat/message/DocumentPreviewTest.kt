package jp.miyavi.android.sumahoclaw.feature.chat.message

import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import jp.miyavi.android.sumahoclaw.core.data.cacheKeyDigest
import jp.miyavi.android.sumahoclaw.core.data.DocumentFailures
import jp.miyavi.android.sumahoclaw.core.data.writeDocument
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentPreviewTest {
    private fun file(name: String, mime: String? = null, size: Long? = 1_000) = MessagePart.File("/tmp/$name", name, mime, size)

    // 会話の中で縮小を出すのは PDF と HTML だけ。5 MB を超えると分かっているものは今の行のまま（マスター指定 2026-12-12）
    @Test fun previewsPdfAndHtmlUpToFiveMegabytes() {
        assertEquals(DocumentKind.PDF, documentKindOf(file("report.PDF")))
        assertEquals(DocumentKind.PDF, documentKindOf(file("report", "application/pdf")))
        assertEquals(DocumentKind.HTML, documentKindOf(file("ivry-callconnect-2026-12-12.html")))
        assertEquals(DocumentKind.HTML, documentKindOf(file("page.htm")))
        assertEquals(DocumentKind.HTML, documentKindOf(file("page", "text/html; charset=utf-8")))
        assertEquals(DocumentKind.PDF, documentKindOf(file("big.pdf", size = null)))
        assertEquals(DocumentKind.PDF, documentKindOf(file("edge.pdf", size = DOCUMENT_PREVIEW_MAX_BYTES)))
        assertNull(documentKindOf(file("big.pdf", size = DOCUMENT_PREVIEW_MAX_BYTES + 1)))
        assertNull(documentKindOf(file("notes.md")))
        assertNull(documentKindOf(file("app.apk")))
    }

    @Test fun cacheNameHidesThePathAndSeparatesKeys() {
        val name = cacheKeyDigest("wss://host|agent:cj:main|msg1|/home/mi/report.pdf")
        assertEquals(64, name.length)
        assertEquals(false, "report" in name)
        assertNotEquals(name, cacheKeyDigest("wss://host|agent:cj:main|msg2|/home/mi/report.pdf"))
    }

    @Test fun zoomExpandsTheScrollableHeightOfEveryPage() {
        assertEquals(800, scaledPageHeight(800, 1f))
        assertEquals(1600, scaledPageHeight(800, 2f))
        assertEquals(3200, scaledPageHeight(800, 4f))
    }

    @Test fun previewFailuresAreScopedAndRetryOnlyTransientErrors() {
        var time = 0L
        val failures = DocumentFailures { time }
        failures.failed("oversized", permanent = true)
        failures.failed("blank")
        assertFalse(failures.blocked("other"))
        time = 59_999
        assertTrue(failures.blocked("blank"))
        time++
        assertFalse(failures.blocked("blank"))
        assertTrue(failures.blocked("oversized"))
    }

    @Test fun cacheWriteAndRenameFailuresLeaveNoPartialFile() {
        val dir = java.nio.file.Files.createTempDirectory("preview-test").toFile()
        try {
            val target = dir.resolve("document")
            val bytes = byteArrayOf(1, 2, 3)
            assertTrue(target.mkdir()) // 移動先がディレクトリで rename できない
            assertFalse(writeDocument(target, bytes))
            assertFalse(dir.resolve("document.part").exists())
            assertTrue(target.delete())
            assertTrue(writeDocument(target, bytes))
            assertTrue(bytes.contentEquals(target.readBytes()))
            assertFalse(writeDocument(target.resolve("not-a-directory"), bytes))
        } finally {
            dir.deleteRecursively()
        }
    }
}

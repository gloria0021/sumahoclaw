package jp.miyavi.android.sumahoclaw.feature.chat.message

import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import jp.miyavi.android.sumahoclaw.core.data.documentCacheName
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
        val name = documentCacheName("wss://host|agent:cj:main|msg1|/home/mi/report.pdf")
        assertEquals(64, name.length)
        assertEquals(false, "report" in name)
        assertNotEquals(name, documentCacheName("wss://host|agent:cj:main|msg2|/home/mi/report.pdf"))
    }
}

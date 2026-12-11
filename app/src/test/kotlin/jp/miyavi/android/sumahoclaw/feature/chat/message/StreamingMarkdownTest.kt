package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingMarkdownTest {
    private val styles = InlineStyles(code = SpanStyle(fontFamily = FontFamily.Monospace), link = SpanStyle(fontWeight = FontWeight.Light))

    private fun cut(text: String) = markdownBlockBoundaries(text).map { text.substring(0, it) }

    @Test
    fun paragraphWaitsForBlankLine() {
        assertEquals(emptyList<String>(), cut("一行目\n二行目\n"))
        assertEquals(listOf("一行目\n二行目\n\n"), cut("一行目\n二行目\n\n三"))
    }

    @Test
    fun headingAndListItemsConfirmAtLineEnd() {
        assertEquals(listOf("# 見出し\n", "# 見出し\n- a\n", "# 見出し\n- a\n- b\n"), cut("# 見出し\n- a\n- b\n- c"))
    }

    @Test
    fun codeFenceConfirmsOnlyWhenClosed() {
        val open = "前\n\n```kotlin\nval a = 1\n\n- x\n"
        assertEquals(listOf("前\n\n"), cut(open).distinct())
        val closed = "$open```\n後"
        assertEquals("$open```\n", cut(closed).last())
    }

    @Test
    fun codeFenceCutsTheParagraphBeforeIt() {
        assertEquals(listOf("説明\n"), cut("説明\n```\ncode"))
    }

    @Test
    fun tableRowsConfirmAfterDelimiter() {
        val text = "| a | b |\n|---|---|\n| 1 | 2 |\n| 3"
        assertEquals(listOf("| a | b |\n|---|---|\n", "| a | b |\n|---|---|\n| 1 | 2 |\n"), cut(text))
    }

    @Test
    fun lastBoundaryRespectsShownLimit() {
        val b = intArrayOf(5, 10, 20)
        assertEquals(0, lastBoundaryAtOrBefore(b, 4f))
        assertEquals(10, lastBoundaryAtOrBefore(b, 19.5f))
        assertEquals(20, lastBoundaryAtOrBefore(b, 99f))
    }

    @Test
    fun closedInlineMarksAreStyledAndRemoved() {
        val s = streamingInline("これは **太字** と `code` と [リンク](https://example.com) と **未完", styles)
        assertEquals("これは 太字 と code と リンク と **未完", s.text)
        assertTrue(s.spanStyles.any { it.item.fontWeight == FontWeight.Bold && s.text.substring(it.start, it.end) == "太字" })
        assertTrue(s.spanStyles.any { it.item == styles.code && s.text.substring(it.start, it.end) == "code" })
        assertTrue(s.spanStyles.any { it.item == styles.link && s.text.substring(it.start, it.end) == "リンク" })
    }

    @Test
    fun snakeCaseIsNotItalic() {
        assertEquals("snake_case_name と 斜体", streamingInline("snake_case_name と _斜体_", styles).text)
    }

    @Test
    fun bulletKeepsLength() {
        val s = streamingInline("- 項目", styles)
        assertEquals("• 項目", s.text)
    }

    @Test
    fun openFenceShowsCodeBody() {
        val s = streamingInline("```kotlin\nval **a** = 1", styles)
        assertEquals("val **a** = 1", s.text)
    }

    @Test
    fun longParagraphWithoutNewlinesStaysLinear() {
        // 改行の無い長い段落と、閉じない記号が多い行。行末を 1 文字ごとに探すと 2 乗になって目に見えて遅い
        val plain = "あいうえおかきくけこ".repeat(5_000)
        val stars = "a * b ".repeat(8_000)
        val started = System.nanoTime()
        repeat(5) {
            assertEquals(plain, streamingInline(plain, styles).text)
            assertEquals(stars, streamingInline(stars, styles).text)
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $ms ms", ms < 2_000)
    }

    @Test
    fun marksAfterPlainRunsAreStillStyled() {
        val s = streamingInline("前置きの文章が続いて **太字** のあとも続く\n次の行 `x`", styles)
        assertEquals("前置きの文章が続いて 太字 のあとも続く\n次の行 x", s.text)
    }
}

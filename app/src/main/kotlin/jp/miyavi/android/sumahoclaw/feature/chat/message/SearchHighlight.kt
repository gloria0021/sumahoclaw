package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.compose.components.markdownComponents

/**
 * 会話の検索で当たったメッセージの行にだけ渡す検索の語（それ以外の行は null）。
 * 一致した語に色を付ける（AGENTS.md 2.2: 背景 tertiaryContainer / 文字 onTertiaryContainer）。
 */
val LocalSearchHighlight = compositionLocalOf<String?> { null }

/** 検索の語を空白で分けた語のそれぞれの位置（大文字・小文字は区別しない）。重なりは前のものを優先。 */
internal fun searchHighlightRanges(text: String, query: String): List<IntRange> {
    val terms = query.split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }
    val ranges = mutableListOf<IntRange>()
    for (term in terms) {
        var index = text.indexOf(term, 0, ignoreCase = true)
        while (index >= 0 && ranges.size < MAX_HIGHLIGHTS) {
            val range = index until index + term.length
            if (ranges.none { it.first <= range.last && range.first <= it.last }) ranges += range
            index = text.indexOf(term, index + term.length, ignoreCase = true)
        }
    }
    return ranges.sortedBy { it.first }
}

/** 一致に色を付けた文字列。 */
@Composable
internal fun rememberSearchDecorator(query: String?): ((AnnotatedString) -> AnnotatedString)? {
    val scheme = MaterialTheme.colorScheme
    return remember(query, scheme) {
        if (query.isNullOrBlank()) return@remember null
        val style = SpanStyle(background = scheme.tertiaryContainer, color = scheme.onTertiaryContainer)
        val decorate: (AnnotatedString) -> AnnotatedString = { built ->
            val ranges = searchHighlightRanges(built.text, query)
            if (ranges.isEmpty()) built
            else AnnotatedString.Builder(built).apply { ranges.forEach { addStyle(style, it.first, it.last + 1) } }.toAnnotatedString()
        }
        decorate
    }
}

/** 段落の一致に色を付ける Markdown の部品（当たった行だけで使う）。 */
@Composable
internal fun rememberHighlightComponents(query: String?): MarkdownComponents {
    val decorate = rememberSearchDecorator(query)
    return remember(decorate) {
        if (decorate == null) linkAwareComponents()
        else markdownComponents(
            paragraph = { LinkAwareText(it, it.node, it.typography.paragraph, decorate) },
            table = { WrappingMarkdownTable(it) },
        )
    }
}

private const val MAX_HIGHLIGHTS = 200

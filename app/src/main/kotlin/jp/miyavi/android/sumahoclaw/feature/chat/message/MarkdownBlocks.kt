package jp.miyavi.android.sumahoclaw.feature.chat.message

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.annotator.annotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownComponents
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.LocalMarkdownPadding
import com.mikepenz.markdown.compose.LocalMarkdownTypography
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.CurrentComponentsBridge
import com.mikepenz.markdown.compose.components.MarkdownComponent
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.codeTextStyle
import jp.miyavi.android.sumahoclaw.core.designsystem.sheetActionColor
import jp.miyavi.android.sumahoclaw.feature.files.CodeHighlighter
import jp.miyavi.android.sumahoclaw.feature.files.CodeLanguage
import jp.miyavi.android.sumahoclaw.feature.files.TokenSpan
import jp.miyavi.android.sumahoclaw.feature.files.highlighted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

/**
 * 会話とファイルのプレビューの Markdown の部品（ChatGPT の見せ方に寄せる。マスター指定 2026-12-07）。
 * - コードブロック: 明るい面の角丸のブロック。上に言語名とコピー、中は色分けした等幅（横にスクロール）
 * - 文章のブロック（言語が `document` など）: 同じ面に「文章作成」とコピー・共有、中は Markdown として描く
 * - 表: 背景を敷かず、見出しの行は太字、行のあいだに区切り線。列の幅は中身に合わせ、`---:` の寄せに従う
 * - 引用: 左に丸い端の縦の線
 * - チェックリスト: 丸い印（済みは塗りとチェック、文字に取り消し線）
 * 段落と見出しは呼ぶ側で差し替えられる（リンクの長押し・検索の色付け）。
 */
fun richMarkdownComponents(
    paragraph: MarkdownComponent = { LinkAwareText(it, it.node, it.typography.paragraph) },
    heading1: MarkdownComponent = CurrentComponentsBridge.heading1,
    heading2: MarkdownComponent = CurrentComponentsBridge.heading2,
    heading3: MarkdownComponent = CurrentComponentsBridge.heading3,
    heading4: MarkdownComponent = CurrentComponentsBridge.heading4,
    heading5: MarkdownComponent = CurrentComponentsBridge.heading5,
    heading6: MarkdownComponent = CurrentComponentsBridge.heading6,
): MarkdownComponents = markdownComponents(
    paragraph = paragraph,
    heading1 = heading1,
    heading2 = heading2,
    heading3 = heading3,
    heading4 = heading4,
    heading5 = heading5,
    heading6 = heading6,
    // 最後のブロックの下の余白は詰める（吹き出しの下の余白を、最後が段落でも箇条書きでもそろえる。マスター指定 2026-12-07）
    codeFence = { TrimIfLast(it, Spacing.xs) { MarkdownCodeFence(it.content, it.node, it.typography.code) { code, language, _ -> FencedBlock(code, language) } } },
    codeBlock = { TrimIfLast(it, Spacing.xs) { MarkdownCodeBlock(it.content, it.node, it.typography.code) { code, _, _ -> CodeBlock(code, null) } } },
    blockQuote = { QuoteBlock(it.content, it.node) },
    table = { MarkdownTableBlock(it) },
    // 番号付きのリストの中のチェックだけがここに来る（箇条書きのチェックリストは unorderedList で描く）
    checkbox = { Box(Modifier.padding(end = Spacing.s)) { TaskIndicator(it.node.isChecked(it.content)) } },
    unorderedList = { TrimIfLast(it, listTrailing()) { if (it.node.isTaskList()) TaskList(it) else CurrentComponentsBridge.unorderedList(it) } },
    orderedList = { TrimIfLast(it, listTrailing()) { CurrentComponentsBridge.orderedList(it) } },
)

/** 箇条書きが下に持つ余白（リスト全体の下と、最後の項目の下）。 */
@Composable
private fun listTrailing(): Dp = LocalMarkdownPadding.current.let { it.list + it.listItemBottom }

/**
 * 文書の最後のブロックなら、下の余白を [trailing] だけ詰めて置く（描く中身は変えず、高さだけを縮める）。
 * ブロックが自分で持つ下の余白が吹き出しの内側の余白に足され、最後が箇条書きのとき下だけ空いて見えた（マスター指定 2026-12-07）。
 */
@Composable
private fun TrimIfLast(model: MarkdownComponentModel, trailing: Dp, content: @Composable () -> Unit) {
    if (!model.node.isLastBlock()) {
        content()
        return
    }
    Box(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height - trailing.roundToPx()).coerceAtLeast(0)) { placeable.place(0, 0) }
        },
    ) { content() }
}

/** 文書の直下の、最後のブロックか（末尾の改行・空白は数えない）。 */
private fun org.intellij.markdown.ast.ASTNode.isLastBlock(): Boolean {
    val parent = parent ?: return false
    if (parent.type != org.intellij.markdown.MarkdownElementTypes.MARKDOWN_FILE) return false
    return parent.children.lastOrNull {
        it.type != org.intellij.markdown.MarkdownTokenTypes.EOL && it.type != org.intellij.markdown.MarkdownTokenTypes.WHITE_SPACE
    } === this
}

/** ブロックの「コピー」。会話の画面が渡す（コピーしたことを Snackbar で知らせる）。無ければクリップボードに入れるだけ。 */
val LocalMarkdownCopy = compositionLocalOf<((String) -> Unit)?> { null }

// ---- コードブロックと文章のブロック ----

/** 言語の名前がこれなら、コードではなく文章のブロックとして描く（小文字で比べる）。 */
private val DOCUMENT_LANGUAGES = setOf("document", "doc", "writing", "draft", "文章", "文書")

@Composable
private fun FencedBlock(code: String, language: String?) {
    val name = language?.trim()?.lowercase()
    if (name != null && name in DOCUMENT_LANGUAGES) DocumentBlock(code) else CodeBlock(code, language?.trim())
}

/** 字句の区間の控え（スクロールで出入りするたびに分け直さない）。キーは言語とコード。 */
private val CodeSpanCache = LruCache<String, List<TokenSpan>>(CODE_SPAN_CACHE_SIZE)
private const val CODE_SPAN_CACHE_SIZE = 64

@Composable
private fun CodeBlock(code: String, language: String?) {
    val codeLanguage = remember(language) { fenceLanguage(language) }
    val label = codeLanguage?.let { stringResource(it.label) }
        ?: language?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.chat_code_block)
    // 色分けはメインスレッドの外で一度だけ（AGENTS.md 1）。分け終わるまでは素の文字
    val cacheKey = codeLanguage?.let { "${it.name}\u0000$code" }
    var spans by remember(cacheKey) { mutableStateOf(cacheKey?.let { CodeSpanCache.get(it) }) }
    if (cacheKey != null && codeLanguage != null && spans == null) {
        LaunchedEffect(cacheKey) {
            spans = withContext(Dispatchers.Default) { CodeHighlighter.spans(codeLanguage, code) }
                .also { CodeSpanCache.put(cacheKey, it) }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val text = remember(code, spans, scheme) { spans?.let { highlighted(code, it, scheme) } ?: AnnotatedString(code) }
    BlockSurface {
        BlockHeader(label = label, icon = null) { CopyButton(code) }
        Text(
            text,
            style = codeTextStyle(),
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.l),
        )
    }
}

/** フェンスの言語名から色分けの言語を決める（無ければ色分けしない）。 */
private fun fenceLanguage(language: String?): CodeLanguage? {
    val name = language?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    val extension = FENCE_ALIASES[name] ?: name
    return CodeHighlighter.languageFor("code.$extension")
}

private val FENCE_ALIASES = mapOf(
    "kotlin" to "kt", "javascript" to "js", "typescript" to "ts", "python" to "py", "python3" to "py",
    "ruby" to "rb", "rust" to "rs", "golang" to "go", "csharp" to "cs", "c#" to "cs", "c++" to "cpp",
    "shell" to "sh", "console" to "sh", "shellsession" to "sh", "terminal" to "sh", "powershell" to "sh",
    "objective-c" to "c", "objc" to "c", "markdown" to "md", "groovy" to "gradle",
)

/** 文章のブロック。中身を Markdown として描き、コピーと共有を付ける。 */
@Composable
private fun DocumentBlock(body: String) {
    val context = LocalContext.current
    BlockSurface {
        BlockHeader(label = stringResource(R.string.chat_document_block), icon = R.drawable.ic_huge_text) {
            CopyButton(body)
            val share = stringResource(R.string.action_share)
            IconButton(onClick = { shareText(context, body) }) {
                Icon(painterResource(R.drawable.ic_huge_share), contentDescription = share, modifier = Modifier.size(Dimens.smallIcon))
            }
        }
        // 外の Markdown と同じ色・文字・部品で描く
        val state = rememberMarkdownState(body, retainState = true)
        Markdown(
            markdownState = state,
            colors = LocalMarkdownColors.current,
            typography = LocalMarkdownTypography.current,
            padding = LocalMarkdownPadding.current,
            dimens = LocalMarkdownDimens.current,
            annotator = com.mikepenz.markdown.compose.LocalMarkdownAnnotator.current,
            components = LocalMarkdownComponents.current,
            modifier = Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.l),
        )
    }
}

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** コード・文章のブロックの面。吹き出しより明るい不透明な面の角丸（ライトは白、ダークは一段明るい面。影なし。AGENTS.md 2.5）。 */
@Composable
private fun BlockSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = sheetActionColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
    ) {
        Column(content = content)
    }
}

/** ブロックの上の行。左に（アイコンと）名前、右に操作。 */
@Composable
private fun BlockHeader(label: String, icon: Int?, actions: @Composable RowScope.() -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(Dimens.smallIcon))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides color) {
            Row(content = actions)
        }
    }
}

@Composable
private fun CopyButton(text: String) {
    val copy = LocalMarkdownCopy.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    IconButton(onClick = {
        if (copy != null) copy(text) else scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text))) }
    }) {
        Icon(painterResource(R.drawable.ic_huge_copy), contentDescription = stringResource(R.string.action_copy), modifier = Modifier.size(Dimens.smallIcon))
    }
}

// ---- 引用 ----

/** 引用。左に丸い端の縦の線（`outlineVariant`）、中はふだんの文字のまま。入れ子の引用は内側に重ねる。 */
@Composable
private fun QuoteBlock(content: String, node: ASTNode) {
    val components = LocalMarkdownComponents.current
    val color = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs)
            .drawBehind {
                val width = Dimens.quoteBar.toPx()
                drawLine(
                    color = color,
                    start = Offset(width / 2, width / 2),
                    end = Offset(width / 2, size.height - width / 2),
                    strokeWidth = width,
                    cap = StrokeCap.Round,
                )
            }
            .padding(start = Dimens.quoteBar + Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        node.children.forEach { child ->
            key(child.startOffset) {
                when (child.type) {
                    MarkdownElementTypes.BLOCK_QUOTE -> QuoteBlock(content, child)
                    MarkdownTokenTypes.EOL -> Unit
                    else -> MarkdownElement(child, components, content, includeSpacer = false)
                }
            }
        }
    }
}

// ---- チェックリスト ----

private fun ASTNode.isTaskList(): Boolean =
    children.any { item -> item.type == MarkdownElementTypes.LIST_ITEM && item.children.any { it.type == GFMTokenTypes.CHECK_BOX } }

private fun ASTNode.isChecked(content: String): Boolean = getTextInNode(content).contains("[x]", ignoreCase = true)

/** 済みの項目の文字（取り消し線と、補足の色）。ほかはもとの文字のまま。 */
private class DoneTypography(base: MarkdownTypography, color: Color) : MarkdownTypography by base {
    override val paragraph: TextStyle = base.paragraph.copy(color = color, textDecoration = TextDecoration.LineThrough)
    override val text: TextStyle = base.text.copy(color = color, textDecoration = TextDecoration.LineThrough)
}

/** 箇条書きのチェックリスト。印は 1 行目の高さの真ん中に置き、済みの項目は取り消し線で描く。 */
@Composable
private fun TaskList(model: MarkdownComponentModel) {
    val padding = LocalMarkdownPadding.current
    val components = LocalMarkdownComponents.current
    val typography = LocalMarkdownTypography.current
    val doneColor = MaterialTheme.colorScheme.onSurfaceVariant
    val done = remember(typography, doneColor) { DoneTypography(typography, doneColor) }
    val lineHeight = with(LocalDensity.current) {
        typography.paragraph.lineHeight.takeIf { it.isSp }?.toDp() ?: Dimens.taskCheck
    }
    Column(Modifier.fillMaxWidth().padding(top = padding.list, bottom = padding.list)) {
        model.node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }.forEach { item ->
            key(item.startOffset) {
                val box = item.children.firstOrNull { it.type == GFMTokenTypes.CHECK_BOX }
                val checked = box?.isChecked(model.content) == true
                Row(
                    Modifier.fillMaxWidth().padding(top = padding.listItemTop, bottom = padding.listItemBottom),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    Box(Modifier.height(lineHeight), contentAlignment = Alignment.Center) {
                        if (box != null) {
                            TaskIndicator(checked)
                        } else {
                            // チェックの無い項目が混ざったときは、印の幅に点を置く
                            Box(Modifier.size(Dimens.taskCheck), contentAlignment = Alignment.Center) {
                                Text("•", style = typography.bullet)
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalMarkdownTypography provides if (checked) done else typography) {
                            item.children.forEach { child ->
                                if (child.type != MarkdownTokenTypes.LIST_BULLET && child.type != GFMTokenTypes.CHECK_BOX) {
                                    MarkdownElement(child, components, model.content, includeSpacer = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** チェックの印。済みは `onSurface` で塗った丸に白抜きのチェック、未完は `outline` の輪。読み上げはチェックの状態で伝える。 */
@Composable
private fun TaskIndicator(checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(Dimens.taskCheck)
            .clip(CircleShape)
            .then(
                if (checked) Modifier.background(colors.onSurface)
                else Modifier.border(Dimens.taskCheckBorder, colors.outline, CircleShape),
            )
            .semantics { toggleableState = ToggleableState(checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(painterResource(R.drawable.ic_huge_check), contentDescription = null, tint = colors.surface, modifier = Modifier.size(Dimens.taskCheckIcon))
    }
}

// ---- 表 ----

private class ParsedTable(val rows: List<List<ASTNode>>, val aligns: List<TextAlign>) {
    val columns: Int get() = aligns.size
}

private fun parseTable(node: ASTNode, content: String): ParsedTable {
    val rows = node.children
        .filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
        .map { row -> row.children.filter { it.type == GFMTokenTypes.CELL } }
    val columns = rows.firstOrNull()?.size ?: 0
    // 区切りの行（|:---|---:|:---:|）から列ごとの寄せを読む
    val separator = node.children.firstOrNull { it.type == GFMTokenTypes.TABLE_SEPARATOR }?.getTextInNode(content)?.toString().orEmpty()
    val specs = separator.split('|').map { it.trim() }.filter { it.isNotEmpty() }
    val aligns = List(columns) { index ->
        val spec = specs.getOrNull(index).orEmpty()
        when {
            spec.startsWith(':') && spec.endsWith(':') -> TextAlign.Center
            spec.endsWith(':') -> TextAlign.End
            else -> TextAlign.Start
        }
    }
    return ParsedTable(rows, aligns)
}

/**
 * Markdown の表。背景を敷かず、見出しの行は太字、行のあいだに `outlineVariant` の区切り線。
 * 列の幅は中身に合わせ（上限 [Dimens.tableColumnMaxWidth]）、余れば広げ、足りなければ縮めて折り返す。
 * それでも [Dimens.tableColumnMinWidth] を割るときは、表だけを横にスクロールする（会話そのものは横に動かさない）。
 */
@Composable
internal fun MarkdownTableBlock(model: MarkdownComponentModel) {
    val table = remember(model.node, model.content) { parseTable(model.node, model.content) }
    if (table.columns == 0) return
    val settings = annotatorSettings()
    val style = model.typography.table
    val headerStyle = remember(style) { style.copy(fontWeight = FontWeight.Bold) }
    val texts = remember(table, model.content, settings) {
        table.rows.map { cells ->
            cells.map { cell ->
                val built = buildAnnotatedString { buildMarkdownAnnotatedString(model.content, cell, settings) }
                val start = built.text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                val end = built.text.indexOfLast { !it.isWhitespace() } + 1
                if (end > start) built.subSequence(start, end) else AnnotatedString("")
            }
        }
    }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
        val available = constraints.maxWidth
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            TableLayout(rows = texts.size, columns = table.columns, available = available) {
                texts.forEachIndexed { row, cells ->
                    for (column in 0 until table.columns) {
                        Text(
                            cells.getOrNull(column) ?: AnnotatedString(""),
                            style = if (row == 0) headerStyle else style,
                            textAlign = table.aligns[column],
                            modifier = Modifier.padding(
                                start = if (column == 0) 0.dp else Spacing.s,
                                end = if (column == table.columns - 1) 0.dp else Spacing.s,
                                top = Spacing.m,
                                bottom = Spacing.m,
                            ),
                        )
                    }
                }
                repeat(texts.size - 1) { HorizontalDivider(color = dividerColor) }
            }
        }
    }
}

/** 表の配置。中身は行ごとのセル（rows × columns）のあとに、行のあいだの区切り線（rows − 1）。 */
@Composable
private fun TableLayout(rows: Int, columns: Int, available: Int, content: @Composable () -> Unit) {
    Layout(content) { measurables, _ ->
        val cells = measurables.take(rows * columns)
        val dividers = measurables.drop(rows * columns)
        val maxColumn = Dimens.tableColumnMaxWidth.roundToPx()
        val minColumn = Dimens.tableColumnMinWidth.roundToPx()
        val natural = IntArray(columns) { column ->
            (0 until rows).maxOf { row -> cells[row * columns + column].maxIntrinsicWidth(Constraints.Infinity) }.coerceAtMost(maxColumn)
        }
        // 縮めても割らない幅: 中身の幅か最低幅の細い方。ただし英単語の途中では切らない（いちばん長い語の幅は残す）
        val floor = IntArray(columns) { column ->
            val word = (0 until rows).maxOf { row -> cells[row * columns + column].minIntrinsicWidth(Constraints.Infinity) }
            maxOf(minOf(natural[column], minColumn), minOf(word, natural[column]))
        }
        val total = natural.sum().coerceAtLeast(1)
        val widths = if (total <= available) {
            // 余りは中身の幅の割合で配る（横いっぱいに広げる）
            val extra = available - total
            IntArray(columns) { natural[it] + extra * natural[it] / total }
        } else {
            // 広い列から削る（短い列は折り返さずに残す）。どの列も cap を超えないように cap を下げていき、合計を収める
            var low = 0
            var high = natural.max()
            while (low < high) {
                val cap = (low + high + 1) / 2
                val sum = (0 until columns).sumOf { maxOf(minOf(natural[it], cap), floor[it]) }
                if (sum <= available) low = cap else high = cap - 1
            }
            IntArray(columns) { maxOf(minOf(natural[it], low), floor[it]) }
        }
        val width = widths.sum()
        val placeables = cells.mapIndexed { index, cell -> cell.measure(Constraints.fixedWidth(widths[index % columns])) }
        val rowHeights = IntArray(rows) { row -> (0 until columns).maxOf { placeables[row * columns + it].height } }
        val lines = dividers.map { it.measure(Constraints.fixedWidth(width)) }
        val height = rowHeights.sum() + lines.sumOf { it.height }
        layout(width, height) {
            var y = 0
            for (row in 0 until rows) {
                var x = 0
                for (column in 0 until columns) {
                    placeables[row * columns + column].place(x, y)
                    x += widths[column]
                }
                y += rowHeights[row]
                lines.getOrNull(row)?.let { line ->
                    line.place(0, y)
                    y += line.height
                }
            }
        }
    }
}

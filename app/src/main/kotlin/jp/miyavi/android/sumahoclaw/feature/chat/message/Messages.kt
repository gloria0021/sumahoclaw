package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.shadow
import jp.miyavi.android.sumahoclaw.core.designsystem.accentContainer
import jp.miyavi.android.sumahoclaw.core.data.rememberInboundImage
import jp.miyavi.android.sumahoclaw.core.data.isInboundMediaUrl
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import com.mikepenz.markdown.model.parseMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.ChatMessage
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import jp.miyavi.android.sumahoclaw.core.data.ModelChange
import jp.miyavi.android.sumahoclaw.core.data.ResetKind
import jp.miyavi.android.sumahoclaw.core.data.SystemNotice
import jp.miyavi.android.sumahoclaw.core.data.shortModelName
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.appMarkdownPadding
import jp.miyavi.android.sumahoclaw.core.designsystem.appMarkdownTypography
import jp.miyavi.android.sumahoclaw.core.designsystem.bodyContainerColor
import jp.miyavi.android.sumahoclaw.core.designsystem.bodyTextStyle
import jp.miyavi.android.sumahoclaw.core.designsystem.codeTextStyle
import jp.miyavi.android.sumahoclaw.core.designsystem.expandEnter
import jp.miyavi.android.sumahoclaw.core.designsystem.shrinkExit

/** 利用者のメッセージ。右寄せの角丸の面（本文の下地の色。影なし。AGENTS.md 2.5）。 */
@Composable
fun UserMessage(
    message: ChatMessage,
    timeLabel: String?,
    onOpenImage: (ImageGallery) -> Unit,
    onOpenVideo: (String) -> Unit,
    modifier: Modifier = Modifier,
    onCopy: ((String) -> Unit)? = null,
    /** 文を入力欄へ写す（送り直し・手直し用）。送れないときは null。 */
    onReuse: ((String) -> Unit)? = null,
    /** 見せる本文（返信なら先頭の引用を外したもの）。null なら記録のまま。 */
    bodyText: String? = null,
    /** 吹き出しの上端に重なるもの（返信先の元の発言）の高さ。そのぶん本文を下げる。 */
    topInset: Dp = 0.dp,
) {
    androidx.compose.runtime.CompositionLocalProvider(jp.miyavi.android.sumahoclaw.core.data.LocalMessageScope provides message.id) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        val images = remember(message.parts) { message.parts.filterIsInstance<MessagePart.Image>() }
        // 画像は 1 行にまとめる（複数なら横にスクロール。マスター指定 2026-11-24）。画像と本文のあいだは 12dp
        if (images.isNotEmpty()) MessageImages(images, onOpenImage, alignEnd = true, modifier = Modifier.padding(bottom = Spacing.m))
        // 画像でない添付ファイルも、本文の上に出す（Web 版と同じ。マスター指定 2026-11-26）
        val files = remember(message.parts) { message.parts.filterIsInstance<MessagePart.File>() }
        files.forEach { FileAttachment(it, message.id, Modifier.padding(bottom = Spacing.s)) }
        message.parts.filterIsInstance<MessagePart.Video>().forEach { MessageVideo(it.url, onOpenVideo) }
        val text = bodyText ?: message.text
        // 頭のスラッシュコマンドは、名前を面に入れて出す（コピー・入力欄へ写すのは元の文のまま。マスター指定 2026-12-13）
        val commandNames = LocalCommandNames.current
        val command = remember(text, commandNames) { commandHead(text, commandNames) }
        if (text.isNotBlank()) {
            // 利用者のメッセージの面はテーマの濃い色（OpenClaw なら赤み）。背景のオフホワイトと見分けやすくする
            val accent = accentContainer()
            // 右寄せで、幅は中身に合わせる。左は画面の端から 42dp 空ける（[Dimens.userBubbleStartInset]。マスター指定 2026-12-07。以前は本文の幅の 8 割までで、左が空きすぎた）
            Box(Modifier.fillMaxWidth().padding(start = Dimens.userBubbleStartInset), contentAlignment = Alignment.CenterEnd) {
                Surface(
                    color = accent.container,
                    contentColor = accent.content,
                    shape = MessageBubbleShape,
                ) {
                    // Markdown の部品は横幅いっぱいに広がるので、利用者の文は素の文字で描く
                    SelectionContainer {
                        // リンクはファビコン＋ページのタイトル＋下の点線で出す（マスター指定 2026-11-26）
                        val decorate = rememberSearchDecorator(LocalSearchHighlight.current)
                        if (decorate != null) {
                            // 検索で当たった行は、一致に色を付けた素の文字で（リンクの飾りより一致を見せる）
                            Text(decorate(AnnotatedString(text)), style = bodyTextStyle(), modifier = Modifier.padding(horizontal = Spacing.l).padding(top = Spacing.s + topInset, bottom = Spacing.s))
                        } else if (command != null) {
                            // 面が行の中に入るぶん上下が詰まって見えるので、コマンドのある吹き出しだけ上下を Spacing.m に広げる
                            LinkText(
                                command.args, style = bodyTextStyle(), command = command.name,
                                modifier = Modifier.padding(horizontal = Spacing.l).padding(top = Spacing.m + topInset, bottom = Spacing.m),
                            )
                        } else {
                            LinkText(text, style = bodyTextStyle(), modifier = Modifier.padding(horizontal = Spacing.l).padding(top = Spacing.s + topInset, bottom = Spacing.s))
                        }
                    }
                }
            }
        }
        // 下に時刻と操作（再利用・コピー）。並びはエージェントの応答の下と同じ（マスター指定 2026-11-24）
        val metadataColor = MaterialTheme.colorScheme.onSurfaceVariant
        val actionable = text.isNotBlank()
        if (timeLabel != null || actionable) Row(verticalAlignment = Alignment.CenterVertically) {
            if (timeLabel != null) {
                Text(
                    timeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = metadataColor,
                    modifier = Modifier.padding(top = if (actionable) 0.dp else Spacing.xs, end = if (actionable) Spacing.xs else 0.dp),
                )
            }
            if (actionable) {
                onReuse?.let { reuse ->
                    IconButton(onClick = { reuse(text) }) {
                        Icon(painterResource(R.drawable.ic_huge_edit), contentDescription = stringResource(R.string.chat_reuse_cd), tint = metadataColor, modifier = Modifier.offset(x = Spacing.xs).size(Dimens.smallIcon))
                    }
                }
                onCopy?.let { copy ->
                    IconButton(onClick = { copy(text) }) {
                        Icon(painterResource(R.drawable.ic_huge_copy), contentDescription = stringResource(R.string.action_copy), tint = metadataColor, modifier = Modifier.offset(x = if (onReuse != null) -Spacing.xs else 0.dp).size(Dimens.smallIcon))
                    }
                }
            }
        }
    }
    }
}

/** エージェントの応答。角丸の吹き出しに Markdown を載せ、下の 1 行に 時刻・回答時間・ツールの開閉・コピー。 */
@Composable
fun AssistantMessage(
    message: ChatMessage,
    /** 本文の解析結果（Text の部分と同じ順）。無ければその場で解析する。 */
    markdown: List<com.mikepenz.markdown.model.State> = emptyList(),
    /** この応答の前に続いたツールの実行（応答の見出しの行にまとめて出す）。 */
    precedingTools: List<MessagePart.ToolCall> = emptyList(),
    timeLabel: String?,
    elapsedMs: Long?,
    onCopy: (String) -> Unit,
    onOpenImage: (ImageGallery) -> Unit,
    onOpenVideo: (String) -> Unit,
    onShowFull: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** 同じ実行の応答が前後に続くときのつながり（マスター指定 2026-12-08）。 */
    chain: jp.miyavi.android.sumahoclaw.feature.chat.ReplyChain = jp.miyavi.android.sumahoclaw.feature.chat.ReplyChain.NONE,
    /** 吹き出しの上端に重なるもの（ほかの会話から届いた吹き出し）の高さ。そのぶん本文を下げて隠れないようにする。 */
    topInset: Dp = 0.dp,
    /** 吹き出しの面。自動化の結果は届いたメッセージと同じ明るい面（`forwardedBubbleColor()`）。無ければ応答の面。 */
    bubbleColor: androidx.compose.ui.graphics.Color? = null,
    /** この発言に返信する（コピーの右のボタン。マスター指定 2026-12-11）。[String] はつながった応答なら全文。返信できなければ null。 */
    onReply: ((String) -> Unit)? = null,
) {
    // 続いた応答では、あいだのツールの実行をまとめて最後の吹き出しの下の 1 行に出す
    // （吹き出しのあいだに挟むとつながって見えなかった。マスター指定 2026-12-08）
    val tools = remember(precedingTools, message.parts, chain) {
        if (chain.linked) chain.tools else precedingTools + message.parts.filterIsInstance<MessagePart.ToolCall>()
    }
    var toolsOpen by rememberSaveable(message.id) { mutableStateOf(false) }
    androidx.compose.runtime.CompositionLocalProvider(jp.miyavi.android.sumahoclaw.core.data.LocalMessageScope provides message.id) {
    ReplyLayout(modifier) {
        var textIndex = 0
        // 続いて並ぶ画像は 1 行にまとめる（複数なら横にスクロール）。全画面ではメッセージの画像すべてを横にめくれる
        val allImages = remember(message.parts) { message.parts.filterIsInstance<MessagePart.Image>() }
        val blocks = remember(message.parts) { groupImageRuns(message.parts) }
        // ツールの実行だけのメッセージでは、空の吹き出しを出さない
        val hasBody = remember(blocks) { blocks.any { !(it is PartBlock.Single && it.part is MessagePart.ToolCall) } }
        // 文字を選んだメニューの「リアクション」と、下の 1 行が無い吹き出しの右下の絵文字（つながった途中の応答に付けるため）
        if (hasBody || message.truncated && onShowFull != null) BubbleReactions(message.id, badge = chain.after) { ReplyBubble(continued = chain.before, continues = chain.after, topInset = topInset, color = bubbleColor) {
        blocks.forEach { block ->
            when (block) {
                is PartBlock.Images -> MessageImages(block.images, { gallery ->
                    // 押した画像の、メッセージ全体の中での位置から開く
                    val image = gallery.images[gallery.initialIndex]
                    onOpenImage(ImageGallery(allImages, allImages.indexOf(image).coerceAtLeast(0), gallery.scope))
                }, alignEnd = false)
                is PartBlock.Single -> when (val part = block.part) {
                    is MessagePart.Text -> MarkdownText(part.markdown, markdown.getOrNull(textIndex++))
                    is MessagePart.Video -> MessageVideo(part.url, onOpenVideo)
                    is MessagePart.File -> FileAttachment(part, message.id)
                    is MessagePart.AttachmentError -> AttachmentErrorRow(part)
                    is MessagePart.Image, is MessagePart.ToolCall -> Unit
                }
            }
        }
        if (message.truncated && onShowFull != null) {
            Text(
                stringResource(R.string.chat_show_full),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.heightIn(min = Dimens.compactTouchTarget).clickable(onClick = onShowFull).padding(vertical = Spacing.xs),
            )
        }
        } }
        // 吹き出しの下の 1 行に 時刻・回答時間・ツールの開閉・コピーをまとめる（マスター指定 2026-12-07）。
        // 文字を大きくして入りきらないときだけ折り返す
        val text = message.text
        val copyText = chain.copyText ?: text
        val footerTools = !chain.after && tools.isNotEmpty()
        if (!chain.after && (timeLabel != null || elapsedMs != null || footerTools || text.isNotBlank())) {
            val metadataColor = MaterialTheme.colorScheme.onSurfaceVariant
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (timeLabel != null) {
                    Text(
                        timeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = metadataColor,
                        maxLines = 1,
                    )
                }
                elapsedMs?.let { ElapsedLabel(it, automation = message.automationResult) }
                if (footerTools) ToolToggle(tools, toolsOpen, compact = true) { toolsOpen = !toolsOpen }
                if (text.isNotBlank()) {
                    // コピー・返信・リアクションは 1 つの塊にし、押せる範囲（48dp）を重ねて見た目の間を詰める（マスター指定 2026-12-11。
                    // 行の間隔のままでは離れすぎた）。塊ごと左へ寄せ、時刻などとの間は今までどおり
                    Row(
                        Modifier.offset(x = -Spacing.s),
                        horizontalArrangement = Arrangement.spacedBy(-Dimens.footerActionOverlap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { onCopy(copyText) }) {
                            Icon(painterResource(R.drawable.ic_huge_copy), contentDescription = stringResource(R.string.action_copy), tint = metadataColor, modifier = Modifier.size(Dimens.smallIcon))
                        }
                        // 返信（入力欄の上の端に返信先の帯を出す。マスター指定 2026-12-11）
                        onReply?.let { reply ->
                            IconButton(onClick = { reply(copyText) }) {
                                Icon(painterResource(R.drawable.ic_huge_reply), contentDescription = stringResource(R.string.chat_reply_cd), tint = metadataColor, modifier = Modifier.size(Dimens.smallIcon))
                            }
                        }
                        // リアクション（マスター指定 2026-12-08。Control UI のリアクションに倣う）。
                        // コピー・返信とは役割が違うので少し離す（マスター指定 2026-12-11）
                        MessageReactionControls(message.id, metadataColor, Modifier.padding(start = Spacing.s))
                    }
                }
            }
        }
        // 開いたツールの実行は、その行の下に出す
        if (footerTools) ToolDetails(tools, toolsOpen)
    }
    }
}

/**
 * ここから別のモデルが答えることを示す区切り。線のあいだに「前 → 後」のモデル名。
 * 短い名前が同じになるとき（プロバイダだけの切り替え）は、プロバイダ付きの名前を出す。
 */
@Composable
fun ModelChangeDivider(change: ModelChange, modifier: Modifier = Modifier) {
    val (from, to) = remember(change) {
        val from = shortModelName(change.from)
        val to = shortModelName(change.to)
        if (from == to) change.from to change.to else from to to
    }
    val description = stringResource(R.string.chat_model_changed_cd, from, to)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_huge_model), contentDescription = null, tint = color, modifier = Modifier.size(Spacing.l))
        Text(
            stringResource(R.string.chat_model_changed, from, to),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            textAlign = TextAlign.Center,
        )
        HorizontalDivider(Modifier.weight(1f))
    }
}

/**
 * システムのお知らせの区切り（コンテキストの圧縮など）。線のあいだにアイコンと一言、押すと中身（要約など）を開く。
 * 利用者の吹き出しに見せない（Control UI の区切り・お知らせと同じ扱い）。
 */
@Composable
fun SystemNoticeDivider(
    notice: SystemNotice,
    body: String,
    parsed: com.mikepenz.markdown.model.State?,
    modifier: Modifier = Modifier,
    /** 押せるお知らせ（日次リセットの継ぎ目: 続きを読む）。 */
    onClick: (() -> Unit)? = null,
    /** 押したあと読み込み中（印の代わりに小さな輪を出す）。 */
    loading: Boolean = false,
) {
    if (notice is SystemNotice.SkillsLearned) {
        SkillLearnedNotice(notice, modifier)
        return
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = when (notice) {
        is SystemNotice.Compaction -> {
            val before = notice.tokensBefore
            val after = notice.tokensAfter
            if (before != null && after != null) {
                stringResource(R.string.chat_notice_compaction_tokens, formatReportedOutputTokens(before), formatReportedOutputTokens(after))
            } else stringResource(R.string.chat_notice_compaction)
        }
        SystemNotice.InjectedContext -> stringResource(R.string.chat_notice_injected_context)
        SystemNotice.TaskNotification -> stringResource(R.string.chat_notice_task)
        is SystemNotice.Reset -> stringResource(
            when (notice.kind) {
                ResetKind.SOFT -> R.string.chat_notice_reset_soft
                ResetKind.NEW -> R.string.chat_notice_new_session
                ResetKind.RESET, ResetKind.UNKNOWN -> R.string.chat_notice_reset
            },
        )
        SystemNotice.HistoryGap -> stringResource(R.string.chat_notice_history_gap)
        is SystemNotice.SkillsLearned -> return
        // ほかの会話から届いたものは吹き出しで出す（ForwardedMessage.kt）
        is SystemNotice.Forwarded -> return
    }
    val icon = when (notice) {
        is SystemNotice.Compaction -> R.drawable.ic_huge_layers
        SystemNotice.InjectedContext -> R.drawable.ic_huge_info
        SystemNotice.TaskNotification -> R.drawable.ic_huge_notification
        is SystemNotice.Reset -> R.drawable.ic_huge_restart
        SystemNotice.HistoryGap -> R.drawable.ic_huge_info
        is SystemNotice.SkillsLearned -> R.drawable.ic_huge_bulb
        is SystemNotice.Forwarded -> return
    }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    // リセットの中身は送ったコマンドか「Reset」だけなので、開けるようにしない
    val hasBody = body.isNotBlank() && notice !is SystemNotice.Reset
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.compactTouchTarget)
                .then(
                    if (onClick != null) Modifier.clip(MaterialTheme.shapes.medium).clickable(
                        enabled = !loading,
                        onClickLabel = stringResource(R.string.chat_notice_history_gap_load),
                        onClick = onClick,
                    ) else if (hasBody) Modifier.clip(MaterialTheme.shapes.medium).clickable(
                        onClickLabel = stringResource(if (expanded) R.string.chat_notice_hide else R.string.chat_notice_show),
                    ) { expanded = !expanded } else Modifier,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            HorizontalDivider(Modifier.weight(1f))
            if (loading) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(Spacing.l), color = color, strokeWidth = Dimens.hairline)
            } else {
                Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(Spacing.l))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = color, textAlign = TextAlign.Center)
            if (hasBody) {
                Icon(
                    painterResource(if (expanded) R.drawable.ic_huge_arrow_up else R.drawable.ic_huge_arrow_down),
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(Spacing.l),
                )
            }
            HorizontalDivider(Modifier.weight(1f))
        }
        if (hasBody) {
            AnimatedVisibility(visible = expanded, enter = expandEnter(), exit = shrinkExit()) {
                Column(Modifier.padding(top = Spacing.s)) { MarkdownText(body, parsed) }
            }
        }
    }
}

/** 推論・ツール実行・本文生成を同じ応答ヘッダーで表示する。 */
@Composable
fun LiveAssistantMessage(
    text: String,
    running: Boolean,
    startedAt: Long?,
    reportedOutputTokens: Long?,
    modifier: Modifier = Modifier,
    /** コンテキストを圧縮しているあいだは、ネタの言い回しの代わりにそう出す。 */
    compacting: Boolean = false,
    /** この実行で続いているツールの実行。考え中の下の段にアイコンと件数で出し、押すとその下に開く（マスター指定 2026-12-07）。 */
    tools: List<MessagePart.ToolCall> = emptyList(),
    /** 同じ実行の応答の続き（吹き出しの右上を小さい角にする。マスター指定 2026-12-08）。 */
    continued: Boolean = false,
) {
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    // 考え中は 2 段（マスター指定 2026-12-07）。言い回しは吹き出しの上、経過時間 ｜ ツールの開閉 ｜ トークン数は吹き出しの下の 1 行と同じ所。
    // 応答が届くと言い回しの段が吹き出しに置き換わり、下の段は応答の下の 1 行として同じ所に残る
    ReplyLayout(
        modifier,
        header = if (!running) null else {
            { ThinkingPhrase(startedAt, label = if (compacting) stringResource(R.string.chat_compacting) else null) }
        },
    ) {
        // 届いた文字は 1 文字ずつフェードで出す。開いた時点で届いていた分は動かさず、そのあとに届いた文字だけを出す（最初の塗りも含めて）。
        // 本文が空に戻ったら（次の区切りの本文）、また頭から出す
        val reveal = rememberStreamingReveal(text.length)
        val blank = text.isBlank()
        // 確定したブロックまでは Markdown として描き、書きかけの所だけを文字で出す（行の中の閉じた装飾は付ける）。
        // 解析はブロックが確定したときだけ、メインスレッドの外で行う（マスター指定 2026-12-08。StreamingMarkdown.kt）
        var committed by remember { mutableStateOf(CommittedMarkdown.EMPTY) }
        val styles = streamingInlineStyles()
        val boundaries = remember(text) { markdownBlockBoundaries(text) }
        val latestText by rememberUpdatedState(text)
        val latestBoundaries by rememberUpdatedState(boundaries)
        val latestStyles by rememberUpdatedState(styles)
        LaunchedEffect(blank) {
            if (blank) { reveal.floatValue = 0f; committed = CommittedMarkdown.EMPTY }
        }
        // 届いた文字が前と食い違ったら（差し替え）、確定を捨てて、すべて出し直す
        val diverged = committed.end > 0 && (text.length < committed.end || !text.startsWith(committed.prefix))
        LaunchedEffect(diverged) {
            if (diverged) { committed = CommittedMarkdown.EMPTY; reveal.floatValue = latestText.length + STREAM_FADE_CHARS }
        }
        LaunchedEffect(Unit) {
            // 出し終えた所までにある、いちばん後ろの区切りへ進める（出ている途中の文字を Markdown に差し替えない）
            snapshotFlow { lastBoundaryAtOrBefore(latestBoundaries, committed.end + reveal.floatValue - STREAM_FADE_CHARS) }
                .distinctUntilChanged()
                .collectLatest { target ->
                    val from = committed
                    if (target <= from.end || target > latestText.length) return@collectLatest
                    val prefix = latestText.substring(0, target)
                    if (!prefix.startsWith(from.prefix)) return@collectLatest
                    val parsed = withContext(Dispatchers.Default) { parseMarkdown(prefix) }
                    // 書きかけの側で出していた文字数（閉じた装飾の記号は消して数える）だけ、出し終えた位置を戻す
                    val shown = streamingInline(prefix.substring(from.end), latestStyles).length
                    Snapshot.withMutableSnapshot {
                        reveal.floatValue = (reveal.floatValue - shown).coerceAtLeast(0f)
                        committed = CommittedMarkdown(target, prefix, parsed)
                    }
                }
        }
        if (!blank) ReplyBubble(continued = continued) {
            committed.parsed?.let { MarkdownText(committed.prefix, it) }
            val tail = remember(text, committed.end) { if (committed.end <= text.length) text.substring(committed.end) else text }
            if (tail.isNotBlank()) {
                val styled = remember(tail, styles) { streamingInline(tail, styles) }
                StreamingText(styled, style = bodyTextStyle(), revealed = reveal)
            }
        }
        val toolToggle: @Composable () -> Unit = { if (tools.isNotEmpty()) ToolToggle(tools, toolsOpen, compact = true) { toolsOpen = !toolsOpen } }
        if (running) ThinkingMeta(startedAt, reportedOutputTokens = reportedOutputTokens, tools = toolToggle)
        else toolToggle()
        // 開いたツールの実行は、その行の下に出す
        if (tools.isNotEmpty()) ToolDetails(tools, toolsOpen)
    }
}

/**
 * エージェントの応答の外枠。1 行目に見出し（回答時間・ツールの開閉・考え中）、その下に中身（吹き出し・操作行）。
 * 顔は会話の中に出さず、右上のピルに出す（マスター指定 2026-12-07）。
 */
@Composable
private fun ReplyLayout(
    modifier: Modifier,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        if (header != null) Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs / 2)) { header() }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) { content() }
    }
}

/**
 * 応答の本文の吹き出し。[assistantBubbleColor]（`surfaceContainerHigh`）の面（影なし）。
 * 左に寄せ、右に [ASSISTANT_BUBBLE_END_INSET] だけ余分に空ける（`Spacing.xl`。マスター指定 2026-12-07。0・8dp・16dp を試して戻した）。角は [assistantBubbleShape]。
 */
@Composable
private fun ReplyBubble(
    continued: Boolean = false,
    continues: Boolean = false,
    topInset: Dp = 0.dp,
    color: androidx.compose.ui.graphics.Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = color ?: jp.miyavi.android.sumahoclaw.core.designsystem.assistantBubbleColor(),
        shape = assistantBubbleShape(continued, continues),
        modifier = Modifier.fillMaxWidth().padding(end = ASSISTANT_BUBBLE_END_INSET),
    ) {
        Column(
            // 内側は四辺とも 16dp（マスター指定 2026-12-07。最後のかたまりが自分で持つ下の余白は詰めてある）
            Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.l, top = Spacing.l + topInset),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) { content() }
    }
}

/** 応答の吹き出しの右の余分な空き（会話の左右の余白に足す）。 */
private val ASSISTANT_BUBBLE_END_INSET = Spacing.xl

/**
 * 応答の吹き出しの角。つながらなければ右上だけ [Dimens.assistantBubbleTopEndCorner]（40dp）、ほかの 3 つは `shapes.large`（16dp）
 * （マスター指定 2026-12-07。ほかの 3 つを 12dp・20dp にした形と、4 つそろえた形を経て）。
 */
@Composable
private fun assistantBubbleShape(continued: Boolean, continues: Boolean): androidx.compose.ui.graphics.Shape {
    val shapes = MaterialTheme.shapes
    return remember(shapes, continued, continues) {
        // 同じ実行でつながる吹き出しは、つながる側の角（前の下 2 つ・次の上 2 つ）を `shapes.medium`（12dp）まで尖らせてつながりを見せる
        // （マスター指定 2026-12-08。4dp・8dp は角が立ちすぎて 12dp に。前は続く側の右上を左上と同じ 16dp にしていた）
        val joint = shapes.medium.topStart
        val top = if (continued) joint else shapes.large.topStart
        val bottom = if (continues) joint else shapes.large.bottomStart
        shapes.large.copy(
            topStart = top,
            topEnd = if (continued) joint else androidx.compose.foundation.shape.CornerSize(Dimens.assistantBubbleTopEndCorner),
            bottomEnd = bottom,
            bottomStart = bottom,
        )
    }
}

/** 利用者の吹き出しの角（4 つとも `shapes.largeIncreased` = 20dp）。 */
internal val MessageBubbleShape: androidx.compose.ui.graphics.Shape
    @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
    @Composable get() = MaterialTheme.shapes.largeIncreased

/**
 * 回答にかかった時間。タイマーのアイコンと時間だけ（読み上げは「回答まで約…」）。
 * 自動化の実行結果では、自動化のアイコンと、実行の始まりから届くまでを「ジョブ実行 32秒」の形で出す（マスター指定 2026-12-09）。
 */
@Composable
private fun ElapsedLabel(elapsedMs: Long, automation: Boolean = false) {
    val seconds = (elapsedMs / 1_000).coerceAtLeast(1)
    val duration = if (seconds < 60) {
        stringResource(R.string.chat_elapsed_seconds, seconds)
    } else {
        stringResource(R.string.chat_elapsed_minutes_seconds, seconds / 60, seconds % 60)
    }
    val label = if (automation) stringResource(R.string.chat_elapsed_automation, duration) else duration
    val description = if (automation) label else stringResource(R.string.chat_elapsed, duration)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ジョブの実行は、サイドパネルの自動化と同じアイコン（マスター指定 2026-12-09）
        Icon(painterResource(if (automation) R.drawable.ic_huge_automation else R.drawable.ic_huge_timer), contentDescription = null, tint = color, modifier = Modifier.size(Dimens.smallIcon))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/** 連続したツール実行をひとつの行にまとめる。 */
@Composable
fun ToolGroup(parts: List<MessagePart.ToolCall>, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        ToolToggle(parts, expanded) { expanded = !expanded }
        ToolDetails(parts, expanded)
    }
}

/** ツールの実行の件数と開閉の矢印（押すと開閉）。 */
@Composable
fun ToolToggle(
    parts: List<MessagePart.ToolCall>,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    /** 応答の下の 1 行に収める形。アイコンと件数だけ（読み上げは「ツールの実行 n 件」）。 */
    compact: Boolean = false,
    onToggle: () -> Unit,
) {
    val full = pluralStringResource(R.plurals.chat_tools_count, parts.size, parts.size)
    Row(
        modifier.clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onToggle)
            .heightIn(min = Dimens.compactTouchTarget)
            .then(if (compact) Modifier.semantics(mergeDescendants = true) { contentDescription = full } else Modifier),
        horizontalArrangement = Arrangement.spacedBy(if (compact) Spacing.xs else Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (parts.any { it.isError }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        val iconSize = if (compact) Dimens.smallIcon else Spacing.l
        Icon(painterResource(R.drawable.ic_huge_tool), null, Modifier.size(iconSize), tint = tint)
        // 件数だけを差分の数と同じ桁の回転で数え上げる（実行中に増えていく）。前後の文言は訳文の数字の位置で分ける
        val label = if (compact) listOf("", "") else full.split(parts.size.toString(), limit = 2)
        jp.miyavi.android.sumahoclaw.core.designsystem.RollingCounter(
            parts.size, if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, tint,
            modifier = if (compact) Modifier.clearAndSetSemantics { } else Modifier,
            prefix = label.first(), suffix = label.getOrElse(1) { "" }, animateFirst = false,
        )
        Icon(painterResource(R.drawable.ic_huge_arrow_down), contentDescription = null, modifier = Modifier.size(iconSize).rotate(if (expanded) 180f else 0f), tint = tint)
    }
}

/** 開いたときのツールの実行の一覧（横幅いっぱい）。 */
@Composable
fun ToolDetails(parts: List<MessagePart.ToolCall>, expanded: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = expanded, enter = expandEnter(), exit = shrinkExit(), modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            parts.forEach { ToolCallRow(it) }
        }
    }
}

/**
 * 会話の本文は、段落の中の 1 つだけの改行もそのまま改行にする（Control UI と同じ。流れてくる途中の表示とも揃う）。
 * Markdown の決まりどおりに空白へ変えると、2 行の返事が 1 行につながって見えた（マスター指摘 2026-12-09）。
 */
internal val ChatMarkdownAnnotator = com.mikepenz.markdown.model.markdownAnnotator(
    config = com.mikepenz.markdown.model.markdownAnnotatorConfig(eolAsNewLine = true),
)

@Composable
private fun MarkdownText(markdown: String, parsed: com.mikepenz.markdown.model.State?) {
    SelectionContainer {
        // 段落のリンクは長押しでメニュー（コピー・ダウンロード・ブラウザで開く）
        // 検索で当たった行だけ、一致に色を付ける
        val components = rememberHighlightComponents(LocalSearchHighlight.current)
        if (parsed != null) {
            // 解析済み（ViewModel で作った）。組み立てるだけ
            Markdown(state = parsed, colors = markdownColor(), typography = appMarkdownTypography(), padding = appMarkdownPadding(), annotator = ChatMarkdownAnnotator, components = components)
        } else {
            Markdown(content = markdown, colors = markdownColor(), typography = appMarkdownTypography(), padding = appMarkdownPadding(), annotator = ChatMarkdownAnnotator, components = components)
        }
    }
}

/** ツールの実行。折りたたみの行で、展開すると引数と出力を見られる（FR-024）。 */
@Composable
private fun ToolCallRow(part: MessagePart.ToolCall, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(part.callId, part.isResult) { mutableStateOf(false) }
    val label = stringResource(R.string.chat_tool_expand_label)
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = label) { expanded = !expanded }
            .heightIn(min = Dimens.compactTouchTarget)
            .padding(vertical = Spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Icon(
                painterResource(R.drawable.ic_huge_tool),
                contentDescription = null,
                tint = if (part.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Spacing.l),
            )
            Text(
                listOfNotNull(part.name, part.detail).joinToString("  "),
                style = MaterialTheme.typography.labelMedium,
                color = if (part.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedVisibility(visible = expanded, enter = expandEnter(), exit = shrinkExit()) {
            Surface(color = bodyContainerColor(), shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(top = Spacing.xs)) {
                SelectionContainer {
                    Text(
                        listOfNotNull(part.detail, part.result).joinToString("\n\n"),
                        style = codeTextStyle(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.m, vertical = Spacing.s),
                    )
                }
            }
        }
    }
}

/** メッセージの部品を、続いて並ぶ画像のまとまりとそれ以外に分ける。 */
private sealed interface PartBlock {
    data class Images(val images: List<MessagePart.Image>) : PartBlock
    data class Single(val part: MessagePart) : PartBlock
}

private fun groupImageRuns(parts: List<MessagePart>): List<PartBlock> {
    val blocks = mutableListOf<PartBlock>()
    for (part in parts) {
        if (part is MessagePart.Image) {
            val last = blocks.lastOrNull()
            if (last is PartBlock.Images) blocks[blocks.lastIndex] = PartBlock.Images(last.images + part)
            else blocks += PartBlock.Images(listOf(part))
        } else {
            blocks += PartBlock.Single(part)
        }
    }
    return blocks
}

/**
 * 画像の並び（Gerbil の画像の列に倣う。マスター指定 2026-11-24）。1 枚なら今までどおり大きく、
 * 複数なら同じ高さのサムネイルを 1 行に並べて横にスクロールする。押すと全画面で、その画像から横にめくれる。
 */
@Composable
internal fun MessageImages(images: List<MessagePart.Image>, onOpen: (ImageGallery) -> Unit, alignEnd: Boolean, modifier: Modifier = Modifier) {
    val scope = jp.miyavi.android.sumahoclaw.core.data.LocalMessageScope.current
    if (images.size == 1) {
        MessageImage(images.first(), { onOpen(ImageGallery(images, 0, scope)) }, modifier)
        return
    }
    androidx.compose.foundation.lazy.LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s, if (alignEnd) Alignment.End else Alignment.Start),
        // 影（3dp）が切れないよう、上下に少しあける
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Spacing.xs),
    ) {
        items(images.size, key = { index -> "${index}:${images[index].url ?: images[index].base64?.hashCode()}" }) { index ->
            MessageThumbnail(images[index]) { onOpen(ImageGallery(images, index, scope)) }
        }
    }
}

/** 並びの中の 1 枚。高さをそろえ、幅は画像の縦横比（分かるまでは正方形）。 */
@Composable
private fun MessageThumbnail(image: MessagePart.Image, onOpen: () -> Unit) {
    val cd = stringResource(R.string.chat_image_cd)
    val shape = MaterialTheme.shapes.large
    val bitmap = rememberBase64Bitmap(image.base64) ?: rememberInboundImage(image.url)
    // 縦横比は復号を待たずに頭の寸法から決める（並びの幅が後から変わらないように）
    val known = if (bitmap == null) rememberBase64ImageSize(image.base64) else null
    val ratio = (bitmap?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: known?.let { it.width.toFloat() / it.height.coerceAtLeast(1) })
        ?.coerceIn(MIN_THUMB_RATIO, MAX_THUMB_RATIO) ?: 1f
    val thumbModifier = Modifier
        .height(Dimens.messageImageRowHeight)
        .aspectRatio(ratio)
        .shadow(Dimens.imageElevation, shape)
        .clip(shape)
        .background(bodyContainerColor())
        .clickable(onClick = onOpen)
    val url = remember(image.url) { image.url?.let(::webUri) }
    when {
        bitmap != null -> Image(bitmap, contentDescription = cd, contentScale = ContentScale.Crop, modifier = thumbModifier)
        image.base64 != null -> Box(thumbModifier)
        isInboundMediaUrl(image.url) -> MediaLoadingBadge(image.url, thumbModifier)
        url != null -> AsyncImage(model = url, contentDescription = cd, contentScale = ContentScale.Crop, modifier = thumbModifier)
        else -> Box(thumbModifier)
    }
}

/** サムネイルの縦横比の範囲（極端に細長い画像で列が崩れないように）。 */
private const val MIN_THUMB_RATIO = 0.5f
private const val MAX_THUMB_RATIO = 2f

@Composable
internal fun MessageImage(image: MessagePart.Image, onOpen: (MessagePart.Image) -> Unit, modifier: Modifier = Modifier) {
    val cd = stringResource(R.string.chat_image_cd)
    val shape = MaterialTheme.shapes.large
    val imageModifier = modifier
        .widthIn(max = Dimens.messageImageMax)
        .heightIn(max = Dimens.messageImageMax)
        // 背景と同化しないよう、少し浮かせる（入力欄と同じく影の例外。マスター指定）
        .shadow(Dimens.imageElevation, shape)
        .clip(shape)
        .background(bodyContainerColor())
        .clickable { onOpen(image) }
    val url = remember(image.url) { image.url?.let(::webUri) }
    val bitmap = rememberBase64Bitmap(image.base64) ?: rememberInboundImage(image.url)
    // 復号後の画像は px の大きさを dp に直したものを上限の中で縦横比を保って縮めた大きさになる。待つあいだも同じ計算で決める
    val pendingPx = if (bitmap == null) rememberBase64ImageSize(image.base64) else null
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pendingSize = pendingPx?.let { px ->
        with(density) {
            val w = px.width.toDp()
            val h = px.height.toDp()
            val scale = minOf(1f, Dimens.messageImageMax / w, Dimens.messageImageMax / h)
            androidx.compose.ui.unit.DpSize(w * scale, h * scale)
        }
    }
    when {
        bitmap != null -> Image(bitmap, contentDescription = cd, contentScale = ContentScale.Fit, modifier = imageModifier)
        // 復号を待つあいだも、復号後と同じ大きさの面を出しておく（寸法が分からなければ仮の大きさ）
        image.base64 != null -> Box(imageModifier.then(pendingSize?.let { Modifier.size(it) } ?: Modifier.size(Dimens.imagePlaceholder)))
        isInboundMediaUrl(image.url) -> MediaLoadingBadge(image.url, imageModifier.size(Dimens.imagePlaceholder))
        url != null -> AsyncImage(model = url, contentDescription = cd, contentScale = ContentScale.Fit, modifier = imageModifier)
    }
}

/**
 * Base64 の画像を、表示に足りる大きさまで縮めて復号する。復号は画面のスレッドの外で行い（CJ レビュー 2026-11-26）、
 * 一度復号した画像は覚えておく（スクロールで画面に入り直したときは、最初のフレームから出す）。
 */
@Composable
fun rememberBase64Bitmap(base64: String?): ImageBitmap? {
    // 入力が変わったら、その場で新しい入力の値（覚えている画像か null）に切り替える（前の画像を残さない。CJ レビュー）
    val state = remember(base64) { androidx.compose.runtime.mutableStateOf(base64?.let(Base64BitmapCache::get)) }
    androidx.compose.runtime.LaunchedEffect(base64) {
        if (state.value == null && base64 != null) {
            state.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching {
                    jp.miyavi.android.sumahoclaw.core.data.decodeImageScaled(Base64.decode(base64.substringAfter("base64,"), Base64.DEFAULT))
                }.getOrNull()
            }?.also { Base64BitmapCache.put(base64, it) }
        }
    }
    return state.value
}

/**
 * base64 の画像の、復号したあとの大きさ（px）。頭の部分だけを読んで寸法を知る（復号を待つあいだの面を、
 * 復号後と同じ大きさにするため。CJ レビュー 2026-11-27）。分からなければ null。
 */
@Composable
private fun rememberBase64ImageSize(base64: String?): androidx.compose.ui.unit.IntSize? = remember(base64) {
    base64?.let(::base64ImageSize)
}

/** 頭の寸法を読む（一度読んだものは覚えておき、スクロールで入り直しても読み直さない）。 */
private fun base64ImageSize(base64: String): androidx.compose.ui.unit.IntSize? {
    val key = sizeKey(base64)
    Base64SizeCache.get(key)?.let { return it }
    val size = runCatching {
        // data URI の前置きは短い頭の中だけで探す（全文を探したり切り出したりしない。CJ レビュー 2026-11-27）
        val marker = base64.substring(0, minOf(base64.length, DATA_URI_PREFIX_MAX)).indexOf("base64,").takeIf { it >= 0 }
        val start = marker?.plus("base64,".length) ?: 0
        // 寸法はファイルの頭にある（JPEG は EXIF の後ろのこともあるので広めに読む）。4 文字単位で切る
        val length = minOf(HEADER_BASE64_CHARS, base64.length - start).let { it - it % 4 }
        val bytes = Base64.decode(base64.substring(start, start + length), Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
        else jp.miyavi.android.sumahoclaw.core.data.scaledImageSize(bounds.outWidth, bounds.outHeight).let { (w, h) -> androidx.compose.ui.unit.IntSize(w, h) }
    }.getOrNull()
    if (size != null) Base64SizeCache.put(key, size)
    return size
}

/**
 * 寸法の覚えの鍵。base64 の全文を鍵にすると、会話を離れても数 MB の文字列を何百も持ち続けるので、
 * 長さと頭・尻の短い範囲だけで作る（CJ レビュー 2026-11-27）。取り違えても仮の枠の大きさが違うだけで、絵は取り違えない。
 */
private fun sizeKey(base64: String): String =
    "${base64.length}:${base64.take(SIZE_KEY_CHARS)}:${base64.takeLast(SIZE_KEY_CHARS)}"

private const val SIZE_KEY_CHARS = 96
private val Base64SizeCache = android.util.LruCache<String, androidx.compose.ui.unit.IntSize>(256)

/** data URI の前置き（data:image/png;base64,）を探す範囲。 */
private const val DATA_URI_PREFIX_MAX = 128

/** 寸法を読むために復号する頭の長さ（base64 の文字数。約 96 KB）。 */
private const val HEADER_BASE64_CHARS = 128 * 1024

/** 展開した base64 の画像（容量を限って覚えておく。枚数で数えると大きな画像でメモリが膨らむ）。 */
private object Base64BitmapCache {
    private val cache = object : android.util.LruCache<String, ImageBitmap>(BASE64_BITMAP_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

private const val BASE64_BITMAP_CACHE_BYTES = 32 * 1024 * 1024


/** 生成中の応答で、Markdown として描いている確定した所（[end] は文字の位置、[parsed] は解析の結果）。 */
private data class CommittedMarkdown(val end: Int, val prefix: String, val parsed: com.mikepenz.markdown.model.State?) {
    companion object { val EMPTY = CommittedMarkdown(0, "", null) }
}

/** 書きかけの所の行の中の装飾。仕上がった Markdown と同じ見た目（行の中のコード・リンク）にする。 */
@Composable
private fun streamingInlineStyles(): InlineStyles {
    val typography = jp.miyavi.android.sumahoclaw.core.designsystem.appMarkdownTypography()
    val colors = markdownColor()
    val primary = MaterialTheme.colorScheme.primary
    return remember(typography, colors, primary) {
        InlineStyles(
            code = typography.inlineCode.toSpanStyle().copy(background = colors.inlineCodeBackground),
            link = typography.textLink.style ?: androidx.compose.ui.text.SpanStyle(color = primary),
        )
    }
}

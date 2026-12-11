package jp.miyavi.android.sumahoclaw.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.Agent
import jp.miyavi.android.sumahoclaw.core.data.SystemNotice
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.chatBackgroundColor
import jp.miyavi.android.sumahoclaw.core.designsystem.forwardedBubbleColor

/**
 * ほかの会話（エージェント・自動化）から届いたメッセージ。グループチャットのように送り元の顔と名前の下に吹き出しを置き、
 * 受け手の返事があれば、その吹き出しの上端に重ねて（こちらが前）どれへの返事かを見せる（マスター指定 2026-12-09。
 * Control UI の「更新1件、送信元：…」の行に当たるもの）。長い文は [FORWARDED_COLLAPSED_LINES] 行で畳み、押すと開く。
 *
 * [reply] は返事の部品。重なる高さ（[FORWARDED_OVERLAP]）を受け取り、そのぶん本文を下げる。
 */
@Composable
internal fun ForwardedMessage(
    notice: SystemNotice.Forwarded,
    text: String,
    timeLabel: String?,
    messageId: String,
    agents: Map<String, Agent>,
    modifier: Modifier = Modifier,
    reply: (@Composable (topInset: Dp) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        SenderRow(notice, timeLabel, agents)
        OverlapColumn(overlap = FORWARDED_OVERLAP) {
            ForwardedBubble(text, messageId)
            reply?.invoke(FORWARDED_OVERLAP)
        }
    }
}

/**
 * 自動化の結果が会話に直接届いたもの（announce の配信）。見回り（`sessions_send`）と同じ送り元の行（持ち主の顔とジョブのアイコン・
 * ジョブの名前・時刻）を上に出し、吹き出しは届いたメッセージと同じ明るい面にして、普段の会話の応答と見分けられるようにする
 * （マスター指定 2026-12-10）。中身は利用者に宛てた結果なので、畳まずに Markdown のまま全文を出す（[bubble] に任せる）。
 */
@Composable
internal fun AutomationResultMessage(
    label: AutomationLabel?,
    sessionAgentId: String?,
    timeLabel: String?,
    agents: Map<String, Agent>,
    modifier: Modifier = Modifier,
    bubble: @Composable () -> Unit,
) {
    val notice = SystemNotice.Forwarded(label = label?.name, agentId = label?.agentId ?: sessionAgentId, automation = true)
    Column(modifier.fillMaxWidth()) {
        SenderRow(notice, timeLabel, agents)
        bubble()
    }
}

/** 送り元の行（顔・名前・時刻）。見出しとして読み上げる。 */
@Composable
private fun SenderRow(notice: SystemNotice.Forwarded, timeLabel: String?, agents: Map<String, Agent>) {
    val agent = notice.agentId?.takeUnless { notice.automation }?.let(agents::get)
    val name = notice.label
        ?: agent?.name
        ?: notice.agentId?.takeUnless { notice.automation }
        ?: stringResource(if (notice.automation) R.string.chat_notice_forwarded_automation else R.string.chat_notice_forwarded_other)
    Row(
        Modifier.padding(start = FORWARDED_INDENT, bottom = Spacing.xs).semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SenderFace(notice, agents)
        Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (timeLabel != null) {
            Text(timeLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** 自動化の id → 名前と持ち主（[AutomationResultMessage] の送り元）。 */
internal val LocalAutomationLabels = androidx.compose.runtime.compositionLocalOf<Map<String, AutomationLabel>> { emptyMap() }

/** 会話に出ている自動化の結果の送り元を読む（エージェントの id と、自動化の id）。 */
internal val LocalAutomationLabelLoader = androidx.compose.runtime.staticCompositionLocalOf<(String, Set<String>) -> Unit> { { _, _ -> } }

/**
 * 送り元の顔。エージェントならその顔、自動化なら持ち主のエージェントの顔とジョブのアイコンを半分ずつ重ねて並べる
 * （顔が前。ジョブのアイコンは右に半分見せ、間は会話の背景の色の縁で切る。マスター指定 2026-12-09）。持ち主が一覧にいなければジョブのアイコンだけ。
 */
@Composable
private fun SenderFace(notice: SystemNotice.Forwarded, agents: Map<String, Agent>) {
    val owner = notice.agentId?.let(agents::get)
    when {
        notice.automation && owner != null -> Box(Modifier.width(Dimens.avatar * 1.5f).height(Dimens.avatar)) {
            SenderIcon(R.drawable.ic_huge_automation, Modifier.align(Alignment.CenterEnd))
            Box(Modifier.border(Dimens.avatarStackGap, chatBackgroundColor(), CircleShape)) { AgentAvatar(owner, size = Dimens.avatar) }
        }
        notice.automation -> SenderIcon(R.drawable.ic_huge_automation)
        owner != null -> AgentAvatar(owner, size = Dimens.avatar)
        else -> SenderIcon(R.drawable.ic_huge_redo)
    }
}

/** 顔の代わりの丸いアイコン（自動化・分からない送り元）。 */
@Composable
private fun SenderIcon(icon: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.size(Dimens.avatar).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(Spacing.l))
    }
}

@Composable
private fun ForwardedBubble(text: String, messageId: String) {
    var expanded by rememberSaveable(messageId) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    val plain = remember(text) { plainForwardedText(text) }
    val toggleLabel = stringResource(if (expanded) R.string.chat_forwarded_collapse else R.string.chat_forwarded_expand)
    Surface(
        color = forwardedBubbleColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = FORWARDED_INDENT, end = FORWARDED_END_INSET),
    ) {
        Column(
            Modifier
                .then(if (overflows || expanded) Modifier.clickable(onClickLabel = toggleLabel) { expanded = !expanded } else Modifier)
                .padding(horizontal = Spacing.l, vertical = Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                plain,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else FORWARDED_COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
            )
            if (overflows || expanded) {
                Text(toggleLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * 自分の発言がエージェントの発言への返信なら、元の発言の小さな吹き出しを自分の吹き出しの上端に重ねる（マスター指定 2026-12-11。
 * プレビューで案 A〜C を並べて C に決めた。届いたメッセージの見せ方と同じ重ね方を、右寄せで）。元の吹き出しを押すとそこへ移る。
 * [bubble] は自分の吹き出し。重なる高さを受け取り、そのぶん本文を下げる。
 */
@Composable
internal fun ReplyToMessage(
    reply: ReplyRef,
    agent: Agent?,
    onOpenSource: () -> Unit,
    modifier: Modifier = Modifier,
    bubble: @Composable (topInset: Dp) -> Unit,
) {
    OverlapColumn(overlap = FORWARDED_OVERLAP, alignEnd = true, modifier = modifier) {
        ReplySourceBubble(reply, agent, onOpenSource)
        bubble(FORWARDED_OVERLAP)
    }
}

/** 返信先の元の発言（顔・名前・書き出し 1 行）。応答の吹き出しと同じ面で、相手の発言の切れ端と分かるようにする。 */
@Composable
private fun ReplySourceBubble(reply: ReplyRef, agent: Agent?, onOpen: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    val openLabel = stringResource(R.string.chat_reply_source_open)
    Surface(
        onClick = onOpen,
        color = jp.miyavi.android.sumahoclaw.core.designsystem.assistantBubbleColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = shape,
        // 自分の吹き出しとの境目を、会話の背景の色の縁で切る（届いたメッセージの顔と同じ切り方）
        border = androidx.compose.foundation.BorderStroke(Dimens.avatarStackGap, chatBackgroundColor()),
        modifier = Modifier
            .padding(start = Dimens.userBubbleStartInset + Spacing.l, end = REPLY_SOURCE_END_INSET)
            .semantics { onClick(label = openLabel) { onOpen(); true } },
    ) {
        Column(Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                if (agent != null) AgentAvatar(agent, size = Dimens.replySourceFace)
                Text(
                    agent?.name ?: stringResource(R.string.chat_reply_source_unknown),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                reply.excerpt,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 1 つ目（届いた吹き出し・返信先）を前に、2 つ目（返事・自分の吹き出し）をその下端に [overlap] だけ重ねて縦に並べる。
 * [alignEnd] なら右に寄せる（自分の発言は右寄せ）。
 */
@Composable
internal fun OverlapColumn(overlap: Dp, alignEnd: Boolean = false, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val first = placeables.getOrNull(0)
        val second = placeables.getOrNull(1)
        val shift = overlap.roundToPx()
        val secondY = (first?.height ?: 0) - if (second != null) shift else 0
        val height = if (second != null) (secondY + second.height).coerceAtLeast(first?.height ?: 0) else first?.height ?: 0
        val width = placeables.maxOfOrNull { it.width } ?: 0
        val layoutWidth = width.coerceIn(constraints.minWidth, constraints.maxWidth)
        layout(layoutWidth, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            fun x(w: Int) = if (alignEnd) layoutWidth - w else 0
            second?.place(x(second.width), secondY, zIndex = 0f)
            first?.place(x(first.width), 0, zIndex = 1f)
        }
    }
}

/** 畳んだ吹き出しに出すための、Markdown の記号を外した文（コード・太字の印だけ）。 */
internal fun plainForwardedText(text: String): String =
    text.replace("```", "").replace("**", "").replace("`", "").trim()

/** 届いた吹き出しを左から字下げする幅（返事の吹き出しより細く見せる）。 */
private val FORWARDED_INDENT = Spacing.l
/** 届いた吹き出しの右の空き（返事の吹き出しの右の空き 24dp より広く）。 */
private val FORWARDED_END_INSET = Spacing.xxl + Spacing.l
/** 返信先の吹き出しの右の空き（自分の吹き出しの右端より内側に寄せ、重なりを見せる）。 */
private val REPLY_SOURCE_END_INSET = Spacing.xxl
/** 届いた吹き出しを返事の吹き出しに重ねる高さ。 */
private val FORWARDED_OVERLAP = Spacing.l
/** 畳んだときの行数。 */
private const val FORWARDED_COLLAPSED_LINES = 3

/**
 * 返信先へ移ったとき、元の発言の行を一瞬だけ `primary` で薄く光らせる（どれへ移ったかを見せる）。[trigger] が変わるたびに 1 回。
 * 不透明度は描くときに読む（毎フレームの再構成をしない。AGENTS.md 1）。色の変化なので effects のトークンで消す。
 */
@Composable
internal fun Modifier.replyFlash(trigger: Int?): Modifier {
    val alpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    androidx.compose.runtime.LaunchedEffect(trigger) {
        if (trigger == null) return@LaunchedEffect
        alpha.snapTo(1f)
        alpha.animateTo(0f, spec)
    }
    val color = MaterialTheme.colorScheme.primary
    val shape = MaterialTheme.shapes.large
    return this.then(
        Modifier.drawWithContent {
            drawContent()
            val a = alpha.value
            if (a > 0f) {
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(outline, color.copy(alpha = REPLY_FLASH_ALPHA * a))
            }
        },
    )
}

/** 返信先を光らせるときの濃さ（いちばん濃いとき）。 */
private const val REPLY_FLASH_ALPHA = 0.18f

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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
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

/** 1 つ目（届いた吹き出し）を前に、2 つ目（返事）をその下端に [overlap] だけ重ねて縦に並べる。 */
@Composable
private fun OverlapColumn(overlap: Dp, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val first = placeables.getOrNull(0)
        val second = placeables.getOrNull(1)
        val shift = overlap.roundToPx()
        val secondY = (first?.height ?: 0) - if (second != null) shift else 0
        val height = if (second != null) (secondY + second.height).coerceAtLeast(first?.height ?: 0) else first?.height ?: 0
        val width = placeables.maxOfOrNull { it.width } ?: 0
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            second?.place(0, secondY, zIndex = 0f)
            first?.place(0, 0, zIndex = 1f)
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
/** 届いた吹き出しを返事の吹き出しに重ねる高さ。 */
private val FORWARDED_OVERLAP = Spacing.l
/** 畳んだときの行数。 */
private const val FORWARDED_COLLAPSED_LINES = 3

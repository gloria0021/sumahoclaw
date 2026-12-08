package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.ReactionSummary
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing

/**
 * 会話のメッセージへのリアクション（マスター指定 2026-12-08。Control UI のリアクションに倣う）。
 * 種類は「見た」の ✅ だけ（要るなら後で増やす）。Gateway の `session.reactions.set` で付け外しし、付けたことはエージェントにも届く。
 */
class MessageReactions(val byMessage: Map<String, List<ReactionSummary>>, val toggle: (messageId: String, emoji: String) -> Unit)

/** 会話の画面が渡す。無ければ（Gateway が対応していない）出さない。 */
val LocalReactions = compositionLocalOf<MessageReactions?> { null }

/** 「見た」のリアクションの絵文字。 */
const val SEEN_REACTION = "✅"

/** 記録の id が無い（仮の id の）メッセージには付けられない。 */
private val FALLBACK_MESSAGE_ID = Regex("i\\d+-\\d+")

/**
 * メッセージの下の 1 行に置く「見た」のリアクション。付いていなければ丸のチェックのボタン、
 * 付いていれば ✅ のチップ（`secondaryContainer`。押すと外す）。
 */
@Composable
fun SeenReaction(messageId: String, tint: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val reactions = LocalReactions.current ?: return
    if (FALLBACK_MESSAGE_ID.matches(messageId)) return
    val seen = reactions.byMessage[messageId].orEmpty().any { it.emoji == SEEN_REACTION }
    if (!seen) {
        IconButton(onClick = { reactions.toggle(messageId, SEEN_REACTION) }, modifier = modifier) {
            Icon(
                painterResource(R.drawable.ic_huge_check_circle),
                contentDescription = stringResource(R.string.chat_reaction_seen_add_cd),
                tint = tint,
                modifier = Modifier.size(Dimens.smallIcon),
            )
        }
        return
    }
    val removeLabel = stringResource(R.string.chat_reaction_seen_remove_cd)
    // チップは 32dp（AGENTS.md 2.4 のチップの例外）。押せる範囲は 48dp の行の中に収める
    Box(modifier.heightIn(min = Dimens.minTouchTarget), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = androidx.compose.foundation.shape.CircleShape,   // チップ・バッジは full（AGENTS.md 2.5）
            modifier = Modifier
                .heightIn(min = Dimens.compactTouchTarget)
                .widthIn(min = Dimens.compactTouchTarget)
                .semantics { contentDescription = removeLabel }
                .clickable(role = Role.Button, onClickLabel = removeLabel) { reactions.toggle(messageId, SEEN_REACTION) },
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = Spacing.s)) {
                Text(SEEN_REACTION, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

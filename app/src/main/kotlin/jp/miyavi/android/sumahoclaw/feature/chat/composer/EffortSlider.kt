package jp.miyavi.android.sumahoclaw.feature.chat.composer

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.SettingChoice
import jp.miyavi.android.sumahoclaw.core.designsystem.SaveStateIcon
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/** スライダーを止めてから送るまでの間（動かすたびに送らない。マスター指定 2026-12-02）。 */
internal const val EFFORT_SEND_DELAY_MS = 1_000L

/**
 * エフォートの選択肢。[selected] が null なら「デフォルト」（上書きなし）で、そのとき目盛りは [defaultLevel] に置く。
 */
internal data class EffortChoices(
    val levels: List<SettingChoice>,
    val selected: String?,
    val defaultLevel: String?,
) {
    /** 目盛りの位置。デフォルトの段階が分からなければ真ん中。 */
    fun indexOf(id: String?): Int =
        levels.indexOfFirst { it.id == (id ?: defaultLevel) }.takeIf { it >= 0 } ?: (levels.size / 2)
}

/**
 * セッションのシートで、モデルのボタンの右に並べるエフォートのスライダー（標準の細いスライダー。マスター指定 2026-12-02）。
 * 今の段階はスライダーの上に書く。
 * 動かした値はすぐ見せ、送るのは指を離して [EFFORT_SEND_DELAY_MS] 止まってから（保存中なら終わるのを待つ）。
 * 送る前にシートを閉じたら、閉じたときに送る。
 */
@Composable
internal fun EffortSlider(
    choices: EffortChoices,
    enabled: Boolean,
    saving: Boolean,
    savedTick: Int,
    onCommit: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 選んでいる値（null はデフォルト＝上書きなし）。シートを開いているあいだは手元の値を正とし、
    // 送るものが無く保存も終わっているときだけ、届いた値に合わせ直す（保存に失敗したら元に戻る）
    var selection by remember { mutableStateOf(choices.selected) }
    var dirty by remember { mutableStateOf(false) }
    var changes by remember { mutableIntStateOf(0) }
    val latestSaving by rememberUpdatedState(saving)
    val commit by rememberUpdatedState(onCommit)
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val touching = dragged || pressed

    LaunchedEffect(choices.selected, saving) {
        if (!saving && !dirty) selection = choices.selected
    }
    LaunchedEffect(changes, touching) {
        if (!dirty || touching) return@LaunchedEffect
        delay(EFFORT_SEND_DELAY_MS)
        snapshotFlow { latestSaving }.first { !it }
        dirty = false
        commit(selection)
    }
    // 送る前に閉じたら、その場で送る。保存中なら ViewModel が後で送る
    DisposableEffect(Unit) {
        onDispose { if (dirty) commit(selection) }
    }

    val last = choices.levels.lastIndex
    val index = choices.indexOf(selection)
    val current = choices.levels[index]
    val title = stringResource(R.string.chat_setting_effort)
    val active = enabled && last > 0
    val detent = jp.miyavi.android.sumahoclaw.core.designsystem.rememberDetentFeedback(index)
    // 細い標準のスライダー（設定の屈折率と同じ）。今の段階はスライダーの上に書く（マスター指定 2026-12-02）
    Column(modifier) {
        Row(
            Modifier.padding(horizontal = Spacing.s).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SaveStateIcon(saving, savedTick, Modifier.size(Spacing.l)) {
                Icon(
                    painterResource(R.drawable.ic_huge_effort),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(Spacing.l),
                )
            }
            Text(
                current.label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Slider(
            value = index.toFloat(),
            onValueChange = { value ->
                val step = value.roundToInt().coerceIn(0, last)
                detent.onValue(step)
                val id = choices.levels[step].id
                if (id != selection) {
                    selection = id
                    dirty = true
                    changes++
                }
            },
            valueRange = 0f..last.coerceAtLeast(1).toFloat(),
            steps = (last - 1).coerceAtLeast(0),
            enabled = active,
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = title
                stateDescription = current.label
            },
        )
    }
}

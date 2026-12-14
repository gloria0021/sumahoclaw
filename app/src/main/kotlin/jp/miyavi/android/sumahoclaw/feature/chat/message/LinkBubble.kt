package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.SumahoClawApp
import jp.miyavi.android.sumahoclaw.core.data.LinkBubblePlace
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassDropdownMenu
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPill
import jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 会話から開いたページのバブル（マスター指定 2026-12-14。`docs/design/screens.md`）。開いたページを閉じたあとも会話の上に浮かせ、
 * 押すと同じ URL をもう一度開く。指で動かせ、離すと近い方の左右の端に寄る。つかんでいるあいだ上部に消す的を出し、
 * 的の上で離すと消える。長押しでメニュー（URL のコピー・閉じる）。
 *
 * [url] が null ならバブルを出さない。セッションを切り替えたときに出入りを動かさないよう、呼ぶ側でセッションの鍵を `key` にする
 * （最初の表示は動かさない。AGENTS.md 2.8）。[padding] は会話の上下のバー（タイトルバーと入力欄）の高さ。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LinkBubbleLayer(
    url: String?,
    hazeState: HazeState,
    padding: PaddingValues,
    place: LinkBubblePlace,
    onPlaceChange: (LinkBubblePlace) -> Unit,
    onOpen: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 消えていくあいだも中身を描けるよう、最後の URL を持っておく（状態ではない入れ物。再構成を起こさない）
    val last = remember { arrayOfNulls<String>(1) }
    if (url != null) last[0] = url
    val shownUrl = url ?: last[0]

    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (size == IntSize.Zero || shownUrl == null) return@Box
        val density = LocalDensity.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val bounds = with(density) {
            BubbleBounds(
                width = size.width.toFloat(),
                height = size.height.toFloat(),
                bubble = Dimens.floatingButtonSize.toPx(),
                margin = Spacing.l.toPx(),
                top = padding.calculateTopPadding().toPx(),
                bottom = size.height - padding.calculateBottomPadding().toPx(),
                gap = Spacing.s.toPx(),
                targetGap = Spacing.l.toPx(),
            )
        }
        val currentBounds by rememberUpdatedState(bounds)
        val currentPlace by rememberUpdatedState(place)
        val position = remember { Animatable(bounds.offsetOf(place), Offset.VectorConverter) }
        var dragging by remember { mutableStateOf(false) }
        var overTarget by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var settle by remember { mutableStateOf<Job?>(null) }
        // 画面の大きさ・入力欄の高さ（キーボード）が変わったら、置いた所へ一瞬で合わせる（表示の切り替えは動かさない。AGENTS.md 2.8）
        LaunchedEffect(bounds) {
            if (!dragging && settle?.isActive != true) position.snapTo(bounds.offsetOf(currentPlace))
        }
        val haptics = LocalAppHaptics.current
        val settleSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Offset>()
        val latestDismiss by rememberUpdatedState(onDismiss)
        val latestPlaceChange by rememberUpdatedState(onPlaceChange)

        // 消す的（つかんでいるあいだだけ、画面の上部の真ん中に出す）
        AnimatedVisibility(
            visible = dragging,
            enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding() + Spacing.l),
        ) {
            val targetScale by animateFloatAsState(
                if (overTarget) DISMISS_TARGET_ACTIVE_SCALE else 1f,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "linkBubbleTargetScale",
            )
            GlassPill(
                hazeState = hazeState,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.graphicsLayer { scaleX = targetScale; scaleY = targetScale },
            ) {
                Box(Modifier.size(Dimens.floatingButtonSize), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_huge_close), contentDescription = stringResource(R.string.link_bubble_target_cd))
                }
            }
        }

        Box(Modifier.offset { position.value.let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }) {
            // 最初に組み立てたときに出ていれば動かさずに出す（AnimatedVisibility は初めの値では動かない）
            AnimatedVisibility(
                visible = url != null,
                enter = scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                val description = stringResource(R.string.link_bubble_cd, hostOf(shownUrl))
                val closeLabel = stringResource(R.string.action_close)
                val copyLabel = stringResource(R.string.link_copy)
                GlassPill(
                    hazeState = hazeState,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.pointerInput(rtl) {
                        val direction = if (rtl) -1f else 1f
                        detectDragGestures(
                            onDragStart = {
                                settle?.cancel()
                                menu = false
                                dragging = true
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                val b = currentBounds
                                val next = b.clampDrag(position.value + Offset(amount.x * direction, amount.y))
                                scope.launch { position.snapTo(next) }
                                val over = b.isOverTarget(next)
                                if (over && !overTarget) haptics.threshold()
                                overTarget = over
                            },
                            onDragEnd = {
                                val b = currentBounds
                                val drop = overTarget
                                dragging = false
                                overTarget = false
                                if (drop) {
                                    // 的に吸い込まれるように寄せながら消す（状態は先に確定させる）
                                    settle = scope.launch { position.animateTo(b.targetOffset(), settleSpec) }
                                    latestDismiss()
                                } else {
                                    val next = b.placeOf(position.value)
                                    latestPlaceChange(next)
                                    settle = scope.launch { position.animateTo(b.offsetOf(next), settleSpec) }
                                }
                            },
                            onDragCancel = {
                                val b = currentBounds
                                dragging = false
                                overTarget = false
                                settle = scope.launch { position.animateTo(b.offsetOf(currentPlace), settleSpec) }
                            },
                        )
                    },
                ) {
                    Box(
                        Modifier
                            .size(Dimens.floatingButtonSize)
                            .combinedClickable(
                                onClickLabel = stringResource(R.string.link_bubble_open),
                                onLongClickLabel = stringResource(R.string.link_bubble_menu),
                                hapticFeedbackEnabled = false,
                                onLongClick = {
                                    haptics.longPress()
                                    menu = true
                                },
                                onClick = { onOpen(shownUrl) },
                            )
                            .semantics {
                                contentDescription = description
                                customActions = listOf(
                                    CustomAccessibilityAction(copyLabel) { onCopy(shownUrl); true },
                                    CustomAccessibilityAction(closeLabel) { onDismiss(); true },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BubbleFavicon(shownUrl)
                    }
                }
                GlassDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(copyLabel) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_huge_copy), contentDescription = null) },
                        onClick = { menu = false; onCopy(shownUrl) },
                    )
                    DropdownMenuItem(
                        text = { Text(closeLabel) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_huge_close), contentDescription = null) },
                        onClick = { menu = false; onDismiss() },
                    )
                }
            }
        }
    }
}

/** ページのファビコン（取れなければ地球のアイコン）。家の中の宛先は読まないので、開発用の URL はたいてい地球になる。 */
@Composable
private fun BubbleFavicon(url: String) {
    val loader = (LocalContext.current.applicationContext as? SumahoClawApp)?.container?.linkPreviews
    val preview by produceState(loader?.cached(url), url, loader) { if (loader != null) value = loader.load(url) }
    val icon = preview?.icon
    var failed by remember(icon) { mutableStateOf(false) }
    if (icon == null || failed) {
        Icon(painterResource(R.drawable.ic_huge_globe), contentDescription = null)
    } else {
        AsyncImage(
            model = icon,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
            modifier = Modifier.size(Dimens.linkBubbleIcon).clip(MaterialTheme.shapes.extraSmall),
        )
    }
}

private fun hostOf(url: String): String = android.net.Uri.parse(url).host ?: url

/**
 * バブルを動かせる範囲（px。x は書き始めの端から）。上下はタイトルバーの下 [top] から入力欄の上 [bottom] まで、
 * 左右は端から [margin]。消す的はタイトルバーの下 [targetGap] の真ん中。
 */
internal data class BubbleBounds(
    val width: Float,
    val height: Float,
    val bubble: Float,
    val margin: Float,
    val top: Float,
    val bottom: Float,
    val gap: Float,
    val targetGap: Float,
) {
    private val minY get() = top + gap
    private val maxY get() = maxOf(minY, bottom - gap - bubble)

    /** 置いた所の左上。 */
    fun offsetOf(place: LinkBubblePlace): Offset = Offset(
        if (place.end) maxOf(margin, width - margin - bubble) else margin,
        minY + (maxY - minY) * place.fraction,
    )

    /** 指を離した所から、近い方の端と上下の割合。 */
    fun placeOf(offset: Offset): LinkBubblePlace = LinkBubblePlace(
        end = offset.x + bubble / 2 > width / 2,
        fraction = if (maxY <= minY) 0f else ((offset.y - minY) / (maxY - minY)).coerceIn(0f, 1f),
    )

    /** つかんでいるあいだは、タイトルバーの下から入力欄の上まで、左右は画面の中で自由に動かせる。 */
    fun clampDrag(offset: Offset): Offset = Offset(
        offset.x.coerceIn(0f, maxOf(0f, width - bubble)),
        offset.y.coerceIn(top, maxOf(top, bottom - bubble)),
    )

    /** 消す的に重ねたときのバブルの左上。 */
    fun targetOffset(): Offset = Offset(width / 2 - bubble / 2, top + targetGap)

    /** バブルの真ん中が的の真ん中から [DISMISS_REACH] 個ぶん以内なら、的の上。 */
    fun isOverTarget(offset: Offset): Boolean = (offset - targetOffset()).getDistance() < bubble * DISMISS_REACH
}

/** 的に入ったと見なす距離（バブルの直径に対する割合）。 */
private const val DISMISS_REACH = 1f

/** 的に入っているあいだ、的を少し大きくして「ここで離せば消える」と見せる。 */
private const val DISMISS_TARGET_ACTIVE_SCALE = 1.2f

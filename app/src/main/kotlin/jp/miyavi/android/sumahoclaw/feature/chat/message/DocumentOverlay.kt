package jp.miyavi.android.sumahoclaw.feature.chat.message

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.NonCancellable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.LocalInboundImages
import jp.miyavi.android.sumahoclaw.core.data.decodeText
import jp.miyavi.android.sumahoclaw.core.designsystem.AppTitleBar
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.FloatingIconButton
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPill
import jp.miyavi.android.sumahoclaw.core.designsystem.ProvideScreenHaze
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.feature.files.HtmlFindState
import jp.miyavi.android.sumahoclaw.feature.files.HtmlPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** 全画面で見せる中身。 */
private sealed interface DocumentContent {
    data object Loading : DocumentContent
    data object Failed : DocumentContent
    @Immutable data class Pdf(val document: PdfDocument) : DocumentContent
    @Immutable data class Html(val html: String) : DocumentContent
}

/**
 * 添付の PDF・HTML の全画面の重ね表示（画像と同じ全画面。マスター指定 2026-12-12）。
 * 上はガラスのタイトルバー（戻る・名前・種類）、下に浮くガラスのピルに「ダウンロード ｜ 外のアプリで開く」。
 * PDF はページを縦に並べてピンチで拡大、HTML は WebView（ネットへの接続を止める。ピンチで拡大）。
 * 背景はフェードで出し入れし、消える動きを終えてから閉じる（AGENTS.md 2.8）。
 */
@Composable
fun DocumentOverlay(request: DocumentRequest?, onDismiss: () -> Unit) {
    var shown by remember { mutableStateOf<DocumentRequest?>(null) }
    val visible = remember { MutableTransitionState(false) }
    LaunchedEffect(request) {
        if (request != null) {
            shown = request
            visible.targetState = true
        } else {
            visible.targetState = false
        }
    }
    LaunchedEffect(visible.isIdle, visible.currentState) {
        if (visible.isIdle && !visible.currentState && shown != null) shown = null
    }
    val current = shown ?: return
    key(current) { DocumentContent(current, visible, onDismiss) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DocumentContent(request: DocumentRequest, visible: MutableTransitionState<Boolean>, onDismiss: () -> Unit) {
    BackHandler(enabled = visible.targetState) { onDismiss() }
    val motion = MaterialTheme.motionScheme
    val hazeState = rememberHazeState()
    val source = LocalInboundImages.current
    val saving = rememberAttachmentSaving(request.file, request.messageId)
    val content by produceState<DocumentContent>(DocumentContent.Loading, request, source) {
        val file = source?.document(request.file.url, request.messageId, DOCUMENT_PREVIEW_MAX_BYTES)
        if (file != null && request.kind == DocumentKind.PDF) {
            // IO から戻る途中にキャンセルされても、作成した側が必ず閉じる。
            var owned: PdfDocument? = null
            try {
                withContext(Dispatchers.IO) { owned = PdfDocument.open(file) }
                val pdf = owned
                if (pdf != null) {
                    value = DocumentContent.Pdf(pdf)
                    awaitCancellation()
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { owned?.close() }
            }
        }
        value = if (file == null || request.kind == DocumentKind.PDF) DocumentContent.Failed
        else withContext(Dispatchers.IO) { runCatching { decodeText(file.readBytes()) }.getOrNull() }
            ?.let { DocumentContent.Html(it) } ?: DocumentContent.Failed
    }
    val pages = (content as? DocumentContent.Pdf)?.document?.pageCount
    val meta = fileMeta(request.file, FileState.Idle, pages)

    AnimatedVisibility(visibleState = visible, enter = fadeIn(motion.defaultEffectsSpec()), exit = fadeOut(motion.fastEffectsSpec())) {
        ProvideScreenHaze(hazeState) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                val density = LocalDensity.current
                // 上の余白はタイトルバーの実際の高さ（状態バーを含む。名前が 2 行になれば伸びる）
                var barHeight by remember { mutableIntStateOf(0) }
                val top = with(density) { barHeight.toDp() }
                val bottom = WindowInsets.systemBars.getBottom(density).let { with(density) { it.toDp() } } + Dimens.minTouchTarget + Spacing.l * 2
                val padding = PaddingValues(start = Spacing.l, end = Spacing.l, top = top + Spacing.m, bottom = bottom)
                Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
                    when (val c = content) {
                        DocumentContent.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator(Modifier.size(Spacing.xl + Spacing.s))
                        }
                        DocumentContent.Failed -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                            Text(
                                stringResource(R.string.chat_file_preview_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is DocumentContent.Pdf -> PdfPages(c.document, padding)
                        is DocumentContent.Html -> HtmlPreview(
                            html = c.html,
                            query = "",
                            find = remember { HtmlFindState() },
                            contentPadding = PaddingValues(top = top, bottom = bottom),
                            zoomable = true,
                        )
                    }
                }
                Box(Modifier.onSizeChanged { barHeight = it.height }) {
                AppTitleBar(
                    hazeState = hazeState,
                    title = {
                        Column {
                            Text(request.file.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                            Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    },
                    navigationIcon = {
                        FloatingIconButton(
                            hazeState, painterResource(R.drawable.ic_huge_chevron_left), stringResource(R.string.back_cd), onDismiss,
                            modifier = Modifier.padding(start = Spacing.s),
                        )
                    },
                    actions = {},
                )
                }
                // 下に浮くガラスのピル: ダウンロード ｜ 外のアプリで開く
                GlassPill(
                    hazeState = hazeState,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(Spacing.l),
                ) {
                    val state = saving.state
                    val colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                    TextButton(onClick = { saving.save(false) }, enabled = state !is FileState.Saved, colors = colors) {
                        if (state is FileState.Saved) {
                            Icon(painterResource(R.drawable.ic_huge_check), contentDescription = null)
                        } else {
                            SaveIcon(state)
                        }
                        Spacer(Modifier.width(Spacing.s))
                        Text(
                            stringResource(
                                when (state) {
                                    is FileState.Saved -> R.string.chat_file_saved
                                    is FileState.Saving -> R.string.files_download_cancel_cd
                                    FileState.Failed -> R.string.chat_file_failed
                                    FileState.Idle -> R.string.chat_document_download
                                },
                            ),
                        )
                    }
                    VerticalDivider(Modifier.height(Spacing.xl).padding(horizontal = Spacing.xs))
                    TextButton(onClick = { saving.save(true) }, enabled = state !is FileState.Saving, colors = colors) {
                        Icon(painterResource(R.drawable.ic_huge_open_external), contentDescription = null)
                        Spacer(Modifier.width(Spacing.s))
                        Text(stringResource(R.string.chat_document_open_external))
                    }
                }
            }
        }
    }
}

/**
 * PDF のページを縦に並べる。ページは画面の幅に合わせて、見えたものだけ描く（描いたものは数ページ分手元に置く）。
 * 2 本指で拡大（1〜[MAX_PDF_SCALE] 倍。上端の中央を基準）、拡大中は 1 本指の横の動きで左右に動かす。縦は一覧のスクロール。
 */
@Composable
private fun PdfPages(document: PdfDocument, padding: PaddingValues) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.count { it.pressed }
                        val limit = { s: Float -> size.width * (s - 1f) / 2f }
                        if (pressed > 1) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, MAX_PDF_SCALE)
                            offsetX = (offsetX + event.calculatePan().x).coerceIn(-limit(scale), limit(scale))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1f) {
                            // 縦は一覧に任せ、横の動きだけ読む（消費しない）
                            offsetX = (offsetX + event.calculatePan().x).coerceIn(-limit(scale), limit(scale))
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val pageWidthPx = with(LocalDensity.current) { (maxWidth - Spacing.l * 2).roundToPx() }
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(document.pageCount, key = { it }) { index ->
                val bitmap by produceState(document.cached(index, pageWidthPx), document, index, pageWidthPx) {
                    value = document.render(index, pageWidthPx)
                }
                val cd = stringResource(R.string.chat_document_page_cd, index + 1, document.pageCount)
                val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: 1f
                // 描画用の画像は等倍のまま、一覧には拡大後の高さを渡す。余白は拡大しない。
                Box(
                    Modifier.fillMaxWidth().layout { measurable, constraints ->
                        val page = measurable.measure(constraints)
                        val zoom = scale
                        layout(page.width, scaledPageHeight(page.height, zoom)) {
                            page.placeWithLayer(0, 0) {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offsetX
                                transformOrigin = TransformOrigin(0.5f, 0f)
                            }
                        }
                    }.aspectRatio(ratio).background(MaterialTheme.colorScheme.surfaceContainerLowest),
                ) {
                    bitmap?.let { Image(it, contentDescription = cd, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

internal fun scaledPageHeight(height: Int, scale: Float) = (height * scale).roundToInt()

/** 開いている PDF（ページの大きさと、描いたページ）。PdfRenderer は 1 つずつしか使えないので鍵をかける。 */
@Immutable
internal class PdfDocument private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val pageCount: Int,
) {
    private val lock = Mutex()
    private val pages = LruCache<Int, ImageBitmap>(RENDERED_PAGES)
    @Volatile private var closed = false

    fun cached(index: Int, width: Int): ImageBitmap? = pages.get(index)?.takeIf { it.width == width }

    suspend fun render(index: Int, width: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (closed) return@withLock null
            cached(index, width)?.let { return@withLock it }
            runCatching {
                renderer.openPage(index).use { page ->
                    val scale = width.toFloat() / page.width
                    val bitmap = Bitmap.createBitmap(width, (page.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.asImageBitmap().also { pages.put(index, it) }
                }
            }.getOrNull()
        }
    }

    suspend fun close() = lock.withLock {
        closed = true
        pages.evictAll()
        try { renderer.close() } finally { fd.close() }
    }

    companion object {
        fun open(file: File): PdfDocument? {
            val fd = runCatching { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull() ?: return null
            var renderer: PdfRenderer? = null
            return try {
                renderer = PdfRenderer(fd)
                val count = renderer.pageCount
                require(count > 0)
                PdfDocument(fd, renderer, count)
            } catch (_: Exception) {
                runCatching { renderer?.close() }
                runCatching { fd.close() }
                null
            }
        }
    }
}

private const val MAX_PDF_SCALE = 4f
private const val RENDERED_PAGES = 6

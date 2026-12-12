package jp.miyavi.android.sumahoclaw.feature.chat.message

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import jp.miyavi.android.sumahoclaw.core.data.LocalInboundImages
import jp.miyavi.android.sumahoclaw.core.data.MessagePart
import jp.miyavi.android.sumahoclaw.core.data.decodeText
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.roundToInt

/** 会話の中で縮小を出し、全画面で見られる添付（マスター指定 2026-12-12）。 */
enum class DocumentKind { PDF, HTML }

/** 全画面で開く添付。[messageId] は添付の載ったメッセージ（受け取りの鍵）。 */
@Immutable
data class DocumentRequest(val file: MessagePart.File, val kind: DocumentKind, val messageId: String)

/** 会話の画面が持つ、添付の PDF・HTML を全画面で開く口（無ければ今までどおり保存して外のアプリで開く）。 */
val LocalDocumentViewer = staticCompositionLocalOf<((DocumentRequest) -> Unit)?> { null }

/** 自動で受け取って縮小を作る上限（これより大きいものは今の行だけ。マスター指定 2026-12-12）。 */
internal const val DOCUMENT_PREVIEW_MAX_BYTES = 5L * 1024 * 1024

/** 縮小を出す添付の種類。大きさが分かっていて上限を超えるものは出さない。 */
internal fun documentKindOf(file: MessagePart.File): DocumentKind? {
    if ((file.size ?: 0) > DOCUMENT_PREVIEW_MAX_BYTES) return null
    val extension = file.name.substringAfterLast('.', "").lowercase()
    val mime = file.mimeType?.substringBefore(';')?.trim()?.lowercase()
    return when {
        extension == "pdf" || mime == "application/pdf" -> DocumentKind.PDF
        extension in HTML_EXTENSIONS || mime == "text/html" || mime == "application/xhtml+xml" -> DocumentKind.HTML
        else -> null
    }
}

private val HTML_EXTENSIONS = setOf("html", "htm", "xhtml")

/** 縮小（行の上に出す 1 ページ目の上の部分）と、PDF のページ数。 */
@Immutable
data class DocumentThumb(val bitmap: ImageBitmap, val pages: Int?)

internal sealed interface DocumentThumbState {
    data object Loading : DocumentThumbState
    data object Failed : DocumentThumbState
    data class Ready(val thumb: DocumentThumb) : DocumentThumbState
}

/** 作った縮小を手元に置く（スクロールで戻っても作り直さない）。鍵はキャッシュのファイルの場所。 */
private val thumbs = LruCache<String, DocumentThumb>(THUMB_CACHE_ENTRIES)

/**
 * 添付の縮小を、見えたときに受け取って作る。受け取ったファイルと縮小は端末のキャッシュに残し、2 回目からはすぐ出す。
 * 作れない（壊れている・暗号化された PDF・読めない文字）ときは [DocumentThumbState.Failed]（行だけに戻す）。
 */
@Composable
internal fun rememberDocumentThumb(file: MessagePart.File, kind: DocumentKind, messageId: String): DocumentThumbState {
    val source = LocalInboundImages.current
    val root = LocalView.current.rootView as? ViewGroup
    val density = LocalDensity.current
    val width = with(density) { (Dimens.messageImageMax - Spacing.m * 2).roundToPx() }
    val height = with(density) { (Dimens.documentThumb - Spacing.s).roundToPx() }
    val state by produceState<DocumentThumbState>(DocumentThumbState.Loading, file.url, messageId, source) {
        val cached = source?.document(file.url, messageId, DOCUMENT_PREVIEW_MAX_BYTES)
        if (cached == null) {
            value = DocumentThumbState.Failed
            return@produceState
        }
        thumbs.get(cached.path)?.let { value = DocumentThumbState.Ready(it); return@produceState }
        val thumb = when (kind) {
            DocumentKind.PDF -> pdfThumb(cached, width, height)
            DocumentKind.HTML -> root?.let { htmlThumb(it, cached, width, height) }
        }
        value = if (thumb == null) DocumentThumbState.Failed else DocumentThumbState.Ready(thumb.also { thumbs.put(cached.path, it) })
    }
    return state
}

/**
 * 行の上の縮小（モック A。マスター指定 2026-12-12）: 面の中に左右 12dp・上 8dp をあけて、ページの上の部分を幅いっぱいに置き、
 * 面の下端で切る（ぼかさない）。受け取り中は画像と同じ進みの表示、そろったらフェードで出す。作れなければ畳んで行だけに戻す。
 */
@Composable
internal fun DocumentThumbnail(file: MessagePart.File, state: DocumentThumbState) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = state !is DocumentThumbState.Failed,
        exit = shrinkVertically(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
    ) {
        Box(Modifier.fillMaxWidth().height(Dimens.documentThumb), contentAlignment = Alignment.Center) {
            val ready = state as? DocumentThumbState.Ready
            // 最初から手元にあれば動かさない（AGENTS.md 2.8）
            val alpha by animateFloatAsState(if (ready != null) 1f else 0f, motion.defaultEffectsSpec(), label = "documentThumbFade")
            if (ready == null) {
                MediaLoadingBadge(file.url)
            } else {
                Image(
                    ready.thumb.bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillWidth,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier
                        .padding(start = Spacing.m, end = Spacing.m, top = Spacing.s)
                        .fillMaxWidth()
                        .height(Dimens.documentThumb - Spacing.s)
                        .clip(PageTopShape)
                        .graphicsLayer { this.alpha = alpha },
                )
            }
        }
    }
}

/** ページの角（上だけ少し丸め、下は面の下端で切る）。 */
private val PageTopShape = RoundedCornerShape(topStart = Spacing.xs / 2, topEnd = Spacing.xs / 2)

/** PDF の描画は 1 つずつ（PdfRenderer は同時に使えない）。 */
private val pdfLock = Mutex()

/** PDF の 1 ページ目を [width] の幅に合わせて描き、上から [height] で切る。白の地に描く（PDF の地は透明）。 */
internal suspend fun pdfThumb(file: File, width: Int, height: Int): DocumentThumb? = withContext(Dispatchers.IO) {
    pdfLock.withLock {
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    if (renderer.pageCount == 0) return@runCatching null
                    renderer.openPage(0).use { page ->
                        val scale = width.toFloat() / page.width
                        val bitmap = Bitmap.createBitmap(width, minOf(height, (page.height * scale).roundToInt()).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        DocumentThumb(bitmap.asImageBitmap(), renderer.pageCount)
                    }
                }
            }
        }.getOrNull()
    }
}

/** HTML の縮小は 1 つずつ（WebView を画面のスレッドで作るので重ねない）。 */
private val htmlLock = Mutex()

/**
 * HTML のページの上の部分を描く。見えない WebView を画面の外に置いて読み込み、描き終えたら縮めて写す
 * （画面に付けないと Chromium が描かないため）。ネットへの接続は止め、スクリプトは動かす（グラフを描くページのため）。
 * 縮小は幅 [HTML_THUMB_ZOOM] 倍のページを縮めたもの（スマホの幅より少し広く見せる）。描けなければ（真っ白なまま）null。
 */
@SuppressLint("SetJavaScriptEnabled")
internal suspend fun htmlThumb(root: ViewGroup, file: File, width: Int, height: Int): DocumentThumb? {
    val html = withContext(Dispatchers.IO) { runCatching { decodeText(file.readBytes()) }.getOrNull() } ?: return null
    return htmlLock.withLock {
        withContext(Dispatchers.Main) {
            val pageWidth = (width * HTML_THUMB_ZOOM).roundToInt()
            val pageHeight = (height * HTML_THUMB_ZOOM).roundToInt()
            val finished = CompletableDeferred<Unit>()
            val web = WebView(root.context).apply {
                settings.javaScriptEnabled = true
                settings.blockNetworkLoads = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.textZoom = 100
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                // 画面の外（左）に置く。触れられず、見えない
                translationX = -(pageWidth + root.width).toFloat()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                    override fun onPageFinished(view: WebView, url: String?) { finished.complete(Unit) }
                }
            }
            try {
                root.addView(web, ViewGroup.LayoutParams(pageWidth, pageHeight))
                web.loadDataWithBaseURL(null, OFFLINE_POLICY + html, "text/html", "utf-8", null)
                withTimeoutOrNull(HTML_THUMB_TIMEOUT_MS) { finished.await() } ?: return@withContext null
                // 読み終えてから描き終えるまで少し待つ（フォント・スクリプトの描画）
                delay(HTML_THUMB_SETTLE_MS)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).apply {
                    drawColor(android.graphics.Color.WHITE)
                    scale(width.toFloat() / pageWidth, width.toFloat() / pageWidth)
                    web.draw(this)
                }
                if (bitmap.isBlank()) null else DocumentThumb(bitmap.asImageBitmap(), null)
            } catch (_: Exception) {
                null
            } finally {
                root.removeView(web)
                web.destroy()
            }
        }
    }
}

/** 一色だけ（描けていない）か。格子状に拾って比べる。 */
private fun Bitmap.isBlank(): Boolean {
    val first = getPixel(0, 0)
    val step = maxOf(1, minOf(width, height) / BLANK_SAMPLES)
    for (y in 0 until height step step) for (x in 0 until width step step) if (getPixel(x, y) != first) return false
    return true
}

/** 見るだけのページ（ネットに出ない。ファイルビューアの HTML と同じ決まり）。 */
internal const val OFFLINE_POLICY =
    """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data: blob:; style-src 'unsafe-inline' data:; script-src 'unsafe-inline' data:; font-src data:; form-action 'none'; base-uri 'none'">"""

private const val THUMB_CACHE_ENTRIES = 24
private const val HTML_THUMB_ZOOM = 2f
private const val HTML_THUMB_TIMEOUT_MS = 8_000L
private const val HTML_THUMB_SETTLE_MS = 300L
private const val BLANK_SAMPLES = 24

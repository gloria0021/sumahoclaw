package jp.miyavi.android.sumahoclaw.core.data

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 画像の受け取りの進み（Gerbil の画像の進捗に倣う）。[total] は分からなければ 0 以下。
 * [failed] は取れなかった（Gateway が許さない場所・つながらない・大きすぎる）。
 */
data class MediaProgress(val read: Long, val total: Long, val failed: Boolean = false) {
    val fraction: Float? get() = if (total > 0) (read.toFloat() / total).coerceIn(0f, 1f) else null
}

/**
 * 会話の画像を Gateway から取り、縮めて復号し、手元に置いておく。利用者の添付（`media://inbound/...`）と、
 * エージェントが `MEDIA:` で示したホストのパスの両方。受け取りの進みを [progress] で知らせる。
 */
class InboundImageLoader(
    private val gateway: GatewayClient,
    /** 会話の中で縮小を出す添付（PDF・HTML）を置く端末のキャッシュ。null なら置かない（テスト）。 */
    private val documentDir: java.io.File? = null,
) {
    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    /** 同じ画像を一覧と全画面で同時に開いても、受け取りは 1 回にする。 */
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val _progress = MutableStateFlow<Map<String, MediaProgress>>(emptyMap())
    val progress: StateFlow<Map<String, MediaProgress>> = _progress.asStateFlow()

    suspend fun load(source: String, sessionKey: String, agentId: String?, messageScope: String = ""): ImageBitmap? {
        // 同じパスでも、接続先・会話・メッセージが違えば別のもの（ホストのパスは作り直されることがある。CJ レビュー 2026-11-26）
        val key = listOf(gateway.endpoint().orEmpty(), sessionKey, messageScope, source).joinToString("|")
        cache.get(key)?.let { return it }
        return locks.getOrPut(key) { Mutex() }.withLock {
            cache.get(key)?.let { return@withLock it }
            val bytes = gateway.loadInboundMedia(source, sessionKey, agentId) { read, total -> report(source, read, total) }
            val bitmap = bytes?.let { withContext(Dispatchers.Default) { decodeScaled(it) } }
            if (bitmap == null) {
                _progress.update { it + (source to (it[source] ?: MediaProgress(0, 0)).copy(failed = true)) }
                return@withLock null
            }
            cache.put(key, bitmap)
            _progress.update { it - source }
            bitmap
        }
    }

    private val texts = LruCache<String, String>(TEXT_CACHE_ENTRIES)

    /**
     * 添付の文字のファイル（txt・md など）の中身を UTF-8 で読む（会話の中で開いて見る用）。
     * [maxBytes] を超える・文字でない（NUL を含む）・取れなければ null。開き直しても取り直さないよう手元に置く。
     */
    suspend fun loadText(source: String, sessionKey: String, agentId: String?, messageScope: String, maxBytes: Long): String? {
        val key = listOf(gateway.endpoint().orEmpty(), sessionKey, messageScope, source).joinToString("|")
        texts.get(key)?.let { return it }
        val bytes = gateway.streamAssistantMedia(source, sessionKey, agentId) { input, total ->
            if (total > maxBytes) null else GatewayClient.readWithProgress(input, total, maxBytes, null)
        } ?: return null
        val text = withContext(Dispatchers.Default) { decodeText(bytes) } ?: return null
        texts.put(key, text)
        return text
    }

    /**
     * 添付の PDF・HTML を端末のキャッシュに受け取る（会話の中の縮小と全画面で使う。マスター指定 2026-12-12）。
     * 一度受け取ったら開き直しても取り直さない。[maxBytes] を超える・取れなければ null。進みは画像と同じ [progress] で知らせる。
     */
    suspend fun loadDocument(source: String, sessionKey: String, agentId: String?, messageScope: String, maxBytes: Long, endpoint: String): java.io.File? {
        val dir = documentDir ?: return null
        if (gateway.endpoint() != endpoint) return null
        val key = listOf(endpoint, sessionKey, messageScope, source).joinToString("|")
        val file = java.io.File(dir, cacheKeyDigest(key))
        return withContext(Dispatchers.IO) {
            locks.getOrPut(key) { Mutex() }.withLock {
                if (file.isFile && file.length() in 1..maxBytes) return@withLock file.also { it.setLastModified(System.currentTimeMillis()) }
                val attempt = "${file.name}:$maxBytes"
                if (documentFailures.blocked(attempt)) return@withLock null
                var tooLarge = false
                try {
                    val bytes = gateway.streamAssistantMedia(source, sessionKey, agentId, endpoint) { input, total ->
                        if (total > maxBytes) {
                            tooLarge = true
                            null
                        } else {
                            // 長さ不明でも readWithProgress が null を返すのは上限を超えたときだけ。
                            GatewayClient.readWithProgress(input, total, maxBytes) { read, all -> report(source, read, all) }
                                .also { tooLarge = it == null }
                        }
                    }
                    if (bytes == null || bytes.isEmpty() || !writeDocument(file, bytes)) {
                        documentFailures.failed(attempt, permanent = tooLarge)
                        return@withLock null
                    }
                    trimDocuments(dir)
                    file.takeIf { it.isFile }
                } finally {
                    _progress.update { it - source }
                }
            }
        }
    }

    private val documentFailures = DocumentFailures()

    /** 元のままのバイト列（保存用。縮めない）。 */
    suspend fun loadBytes(source: String, sessionKey: String, agentId: String?): ByteArray? =
        gateway.loadInboundMedia(source, sessionKey, agentId)

    /**
     * 画像でない添付ファイルを端末の「ダウンロード」に保存する（メモリに載せずに書き出す）。
     * 同じ名前があれば MediaStore が別名にする。書き終えるまで IS_PENDING で隠し、失敗・中止したら消す。保存できたらその Uri。
     */
    suspend fun saveFile(
        resolver: android.content.ContentResolver,
        file: MessagePart.File,
        sessionKey: String,
        agentId: String?,
        endpoint: String,
        onProgress: (read: Long, total: Long) -> Unit,
    ): DownloadResult {
        val mime = file.mimeType?.takeIf(String::isNotBlank)
            ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val uri = DownloadsStore.create(resolver, file.name, mime) ?: return DownloadResult.Failed(DownloadSource.Reason.FAILED)
        // 受け取りの繰り返しは中断できない読み出しなので、中止されたら塊ごとに確かめて抜ける
        val caller = kotlin.coroutines.coroutineContext
        val ok = try {
            gateway.streamAssistantMedia(file.url, sessionKey, agentId, endpoint) { input, total ->
                resolver.openOutputStream(uri, "wt")?.use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                    var read = 0L
                    var reported = -1L
                    onProgress(0, total)
                    while (true) {
                        if (!caller[kotlinx.coroutines.Job]!!.isActive) return@use false
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        read += n
                        if (read - reported >= UNKNOWN_SIZE_STEP) {
                            reported = read
                            onProgress(read, total)
                        }
                    }
                    onProgress(read, total)
                    true
                } ?: false
            } == true
        } catch (e: kotlinx.coroutines.CancellationException) {
            DownloadsStore.discard(resolver, uri)
            throw e
        }
        // 途中で止められたときは、書きかけを消して中止として返す
        if (caller[kotlinx.coroutines.Job]?.isActive == false) {
            DownloadsStore.discard(resolver, uri)
            throw kotlinx.coroutines.CancellationException("cancelled")
        }
        return DownloadsStore.finish(resolver, uri, ok, file.name, mime) ?: DownloadResult.Failed(DownloadSource.Reason.FAILED)
    }

    /** 表示が変わる単位（1%、全体が分からなければ 64 KB）ごとにだけ知らせる。 */
    private fun report(source: String, read: Long, total: Long) {
        _progress.update { current ->
            val prev = current[source]
            val next = MediaProgress(read, total)
            val changed = prev == null || prev.failed || prev.total != total || if (total > 0) {
                (prev.read * 100 / total) != (read * 100 / total)
            } else read - prev.read >= UNKNOWN_SIZE_STEP
            if (changed) current + (source to next) else current
        }
    }

    private fun decodeScaled(bytes: ByteArray): ImageBitmap? = decodeImageScaled(bytes)

    /** キャッシュが [DOCUMENT_CACHE_BYTES] を超えたら、使っていない順に消す。 */
    private fun trimDocuments(dir: java.io.File) {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEach { f ->
            total += f.length()
            if (total > DOCUMENT_CACHE_BYTES) f.delete()
        }
    }

    private companion object {
        const val DOCUMENT_CACHE_BYTES = 64L * 1024 * 1024
        const val CACHE_BYTES = 48 * 1024 * 1024
        const val TEXT_CACHE_ENTRIES = 16
        const val UNKNOWN_SIZE_STEP = 64 * 1024L
    }
}

/** 表示に使う最大の辺。これより大きい画像は 2 の累乗で縮めて復号する（原寸のまま持たない。CJ レビュー 2026-11-26）。 */
const val MAX_IMAGE_SIDE_PX = 2048

/** [decodeImageScaled] で縮める倍率（2 の累乗。長い辺が [maxSide] 以下になるまで）。 */
fun imageSampleSize(width: Int, height: Int, maxSide: Int = MAX_IMAGE_SIDE_PX): Int {
    var sample = 1
    while (maxOf(width, height) / sample > maxSide) sample *= 2
    return sample
}

/** 縮めて復号したあとの大きさ（px）。BitmapFactory と同じく切り上げ。 */
fun scaledImageSize(width: Int, height: Int, maxSide: Int = MAX_IMAGE_SIDE_PX): Pair<Int, Int> {
    val sample = imageSampleSize(width, height, maxSide)
    return (width + sample - 1) / sample to (height + sample - 1) / sample
}

/** 画像のバイト列を、表示に足りる大きさまで縮めて復号する（画面のスレッドの外で呼ぶ）。 */
fun decodeImageScaled(bytes: ByteArray, maxSide: Int = MAX_IMAGE_SIDE_PX): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    // 今の倍率での長い辺が上限以下になるまで 2 の累乗で縮める（4032×3024 の写真は 1/2 の 2016×1512）
    val sample = imageSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

/**
 * 文字のファイルのバイト列を文字にする。エディターと同じ判定（UTF-8・UTF-16・Shift_JIS・EUC-JP、BOM を外し改行を LF に）で読み、
 * どれでも読めなければ null（化けた文字を見せない。CJ レビュー 2026-11-28）。
 */
fun decodeText(bytes: ByteArray): String? = jp.miyavi.android.sumahoclaw.core.text.TextDecoding.detect(bytes)?.text

/** 今開いている会話で、会話の画像を取る口。 */
interface InboundImageSource {
    /** [messageScope] は画像の載ったメッセージの ID（同じパスに作り直された画像を取り違えない）。 */
    suspend fun load(source: String, messageScope: String = ""): ImageBitmap?

    /** 保存用の元のバイト列。取れなければ null。 */
    suspend fun bytes(source: String): ByteArray? = null

    /** 画像ごとの受け取りの進み。 */
    val progress: StateFlow<Map<String, MediaProgress>> get() = EMPTY_PROGRESS

    /** 添付の文字のファイルの中身（会話の中で開いて見る）。取れなければ null。 */
    suspend fun text(source: String, messageScope: String, maxBytes: Long): String? = null

    /** 添付の PDF・HTML を端末のキャッシュに受け取ったファイル（会話の中の縮小と全画面用）。取れなければ null。 */
    suspend fun document(source: String, messageScope: String, maxBytes: Long): java.io.File? = null

    /** 添付ファイルの保存先の記録の鍵（接続先・会話・メッセージ・場所で区別する）。 */
    suspend fun storageKey(source: String, messageId: String): String = "$messageId|$source"

    /** 添付ファイルを「ダウンロード」に保存する。 */
    suspend fun saveFile(resolver: android.content.ContentResolver, file: MessagePart.File, onProgress: (Long, Long) -> Unit): DownloadResult =
        DownloadResult.Failed(DownloadSource.Reason.FAILED)
}

private val EMPTY_PROGRESS: StateFlow<Map<String, MediaProgress>> = MutableStateFlow(emptyMap())

/** 容量不足や移動失敗で未完成のファイルを次の表示に使わない。 */
internal fun writeDocument(file: java.io.File, bytes: ByteArray): Boolean {
    val partial = java.io.File(file.parentFile, file.name + ".part")
    return try {
        file.parentFile?.mkdirs()
        partial.writeBytes(bytes)
        partial.renameTo(file)
    } catch (_: java.io.IOException) {
        false
    } finally {
        partial.delete()
    }
}

/** スクロールでの再試行を抑える。上限超過は記録が残る間、通信・描画の失敗は短時間だけ。 */
internal class DocumentFailures(private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    private val retryAt = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 128
    }

    @Synchronized fun blocked(key: String): Boolean {
        val until = retryAt[key] ?: return false
        if (now() < until) return true
        retryAt.remove(key)
        return false
    }

    @Synchronized fun failed(key: String, permanent: Boolean = false) {
        retryAt[key] = if (permanent) Long.MAX_VALUE else now() + 60_000L
    }
}

/** キャッシュの鍵の SHA-256。接続先や会話の名前をファイル名・設定名に出さない。 */
internal fun cacheKeyDigest(key: String): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

val LocalInboundImages = staticCompositionLocalOf<InboundImageSource?> { null }

/** いま組み立てているメッセージの ID（会話の画像・添付の鍵に使う。メッセージの外では空）。 */
val LocalMessageScope = staticCompositionLocalOf { "" }

/** Gateway から取る画像か（利用者の添付 `media://inbound/...`、エージェントが `MEDIA:` で示したホストのパス）。 */
fun isInboundMediaUrl(url: String?): Boolean = GatewayClient.isGatewayMediaSource(url)

/** Gateway の画像を読み込む（読み込み中・失敗は null）。 */
@Composable
fun rememberInboundImage(url: String?): ImageBitmap? {
    val loader = LocalInboundImages.current
    val scope = LocalMessageScope.current
    val image by produceState<ImageBitmap?>(null, url, loader, scope) {
        value = if (url != null && loader != null && isInboundMediaUrl(url)) loader.load(url, scope) else null
    }
    return image
}

/** [url] の受け取りの進みだけを見る（ほかの画像の進みが変わっても再構成しない）。 */
@Composable
fun rememberMediaProgress(url: String?): MediaProgress? {
    val loader = LocalInboundImages.current ?: return null
    val flow = remember(loader, url) { loader.progress.map { it[url] }.distinctUntilChanged() }
    return flow.collectAsState(initial = null).value
}

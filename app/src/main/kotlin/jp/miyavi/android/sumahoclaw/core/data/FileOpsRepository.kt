package jp.miyavi.android.sumahoclaw.core.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * ファイルの作成・削除・名前の変更（spec 005 US6）。ターミナルと同じ `operator.admin` の範囲でだけ使える。
 * 1 つずつ行う（同じ場所への操作が重ならないように）。
 */
/**
 * アップロードする 1 件。[name] は端末での名前、[target] は置く名前（同じ名前があって別名にしたときは違う）。
 * [open] で中身を開く（開けなければ null。呼ぶ側が閉じる。入出力のスレッドで呼ぶ）。
 */
class UploadFile(
    val name: String,
    val target: String,
    val size: Long?,
    val overwrite: Boolean,
    val open: () -> java.io.InputStream?,
)

/** アップロードの結果のうち、大きすぎて送らなかったもの（[FileOpResult.Failed] の理由）。 */
const val UPLOAD_TOO_LARGE = "too-large"

/** 1 ファイルの上限（マスター指定 2026-12-15。以前は 1 通に収まる 12 MB）。 */
const val MAX_UPLOAD_BYTES = 200 * 1000 * 1000

/**
 * 1 通で送る断片の大きさ。Gateway の `terminal.upload` は 1 通 16 MiB まで、OkHttp の送信も 1 通 16 MiB までなので、
 * base64 にして（約 4/3 倍）収まる大きさに分けて送り、ホストで順につなげる。
 */
internal const val UPLOAD_CHUNK_BYTES = 12 * 1000 * 1000

/** 断片の数（空のファイルも 1 つ送る）。 */
internal fun uploadChunks(size: Long): Int = maxOf(1L, (size + UPLOAD_CHUNK_BYTES - 1) / UPLOAD_CHUNK_BYTES).toInt()

class FileOpsRepository(private val terminal: TerminalRepository) {
    private val lock = Mutex()

    /** 使えるか（ターミナルを開ける接続か）。 */
    fun available(): Boolean = terminal.availability() == null

    suspend fun run(agentId: String?, root: String, op: FileOp): FileOpResult = lock.withLock {
        val nonce = (1..NONCE_LENGTH).map { NONCE_CHARS.random() }.joinToString("")
        terminal.runOnce(agentId, fileOpCommand(op, root, nonce), TIMEOUT_MS) { parseFileOpOutput(it, nonce) }
            ?: FileOpResult.Unknown
    }

    /**
     * 端末のファイルを作業フォルダの [parent] にアップロードする（Gateway の `terminal.upload` でホストの一時置き場に置き、
     * シェルで目的のフォルダへ移す）。1 つずつ、[UPLOAD_CHUNK_BYTES] ずつに分けて送り、[onProgress] で何件目か・その件を
     * 何バイト送ったかを知らせる。結果は送った順。開けない・切れたときは、残りを [FileOpResult.Unknown] にする。
     */
    suspend fun upload(
        agentId: String?,
        root: String,
        parent: String,
        files: List<UploadFile>,
        onProgress: (index: Int, file: UploadFile, sent: Long) -> Unit,
    ): List<FileOpResult> = lock.withLock {
        val results = mutableListOf<FileOpResult>()
        // 待ち時間は断片の数に比べる（大きさの分からないものは上限の大きさとみなす）
        val timeout = files.sumOf { uploadChunks(it.size ?: MAX_UPLOAD_BYTES.toLong()) } * PER_CHUNK_TIMEOUT_MS + files.size * TIMEOUT_MS
        terminal.withOneShot(agentId, timeout) {
            files.forEachIndexed { index, file ->
                onProgress(index, file, 0)
                results += if ((file.size ?: 0) > MAX_UPLOAD_BYTES) FileOpResult.Failed(UPLOAD_TOO_LARGE)
                else uploadOne(file, parent, root) { sent -> onProgress(index, file, sent) }
            }
        }
        results + List(files.size - results.size) { FileOpResult.Unknown }
    }

    /** 1 件を断片に分けて送り、つなげて置く。送り終えなかったときは、送った断片を消す。 */
    private suspend fun TerminalRepository.OneShot.uploadOne(file: UploadFile, parent: String, root: String, onSent: (Long) -> Unit): FileOpResult {
        val io = kotlinx.coroutines.Dispatchers.IO
        val input = kotlinx.coroutines.withContext(io) { runCatching { file.open() }.getOrNull() } ?: return FileOpResult.Failed(null)
        val staged = mutableListOf<String>()
        var placed = false
        try {
            var sent = 0L
            while (true) {
                // 少しずつ読む（大きなファイルを丸ごとメモリに載せない）。上限を超えたら、大きさの分からないものもここで止める
                val chunk = kotlinx.coroutines.withContext(io) { runCatching { input.readNBytes(UPLOAD_CHUNK_BYTES) }.getOrNull() }
                    ?: return FileOpResult.Failed(null)
                if (chunk.isEmpty() && staged.isNotEmpty()) break
                if (sent + chunk.size > MAX_UPLOAD_BYTES) return FileOpResult.Failed(UPLOAD_TOO_LARGE)
                // 最大 12 MB を文字にするので、画面のスレッドの外で行う（CJ レビュー 2026-11-26）
                val encoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { java.util.Base64.getEncoder().encodeToString(chunk) }
                staged += upload(if (staged.isEmpty()) file.name else "${file.name}.${staged.size}", encoded) ?: return FileOpResult.Unknown
                sent += chunk.size
                onSent(sent)
                if (chunk.size < UPLOAD_CHUNK_BYTES) break
            }
            val nonce = (1..NONCE_LENGTH).map { NONCE_CHARS.random() }.joinToString("")
            val result = run(fileOpCommand(FileOp.Place(parent, file.target, staged, file.overwrite), root, nonce)) { parseFileOpOutput(it, nonce) }
                ?: FileOpResult.Unknown
            placed = result == FileOpResult.Done
            return result
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { input.close() }
                // 置けなかった・途中で止めた断片は一時置き場に残さない（Gateway もしばらくして消すが、大きいので先に消す）
                if (!placed && staged.isNotEmpty()) {
                    val nonce = (1..NONCE_LENGTH).map { NONCE_CHARS.random() }.joinToString("")
                    kotlinx.coroutines.withTimeoutOrNull(TIMEOUT_MS) {
                        runCatching { run(fileOpCommand(FileOp.Discard(staged), root, nonce)) { parseFileOpOutput(it, nonce) } }
                    }
                }
            }
        }
    }

    private companion object {
        /** 断片 1 つを送り終えるまでの待ち時間（[TerminalRepository] の 1 通の待ち時間と同じくらい）。 */
        const val PER_CHUNK_TIMEOUT_MS = 200_000L
        const val TIMEOUT_MS = 15_000L
        const val NONCE_LENGTH = 16
        val NONCE_CHARS = ('a'..'z') + ('0'..'9')
    }
}

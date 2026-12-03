package jp.miyavi.android.sumahoclaw.core.data

/**
 * Git の履歴（コミットの一覧と 1 つのコミットの中身）。Gateway に履歴の RPC が無く、`sessions.diff` の 1 コミットの差分は
 * 既定のブランチより先のコミットしか受け付けないので、使い捨てのシェルで `git log` / `git show` を 1 回だけ流す
 * （ファイル操作と同じ経路。spec 005 R7）。ここは送る 1 行・出力の読み取り・グラフの列の割り当てだけの純粋な関数。
 *
 * 出力は端末の処理（改行の変換・制御文字）で崩れないよう base64 にして受け取り、前後に印を付けて切り出す。
 */

/** コミットに付いた名前（ブランチ・タグ）。 */
data class GitRef(val name: String, val kind: GitRefKind)

enum class GitRefKind {
    /** いまのブランチ（`HEAD -> main`）。 */
    CURRENT,
    /** ブランチを指していない HEAD。 */
    DETACHED_HEAD,
    BRANCH,
    REMOTE,
    TAG,
}

data class GitCommit(
    val hash: String,
    val parents: List<String>,
    val refs: List<GitRef>,
    val author: String,
    /** コミットした時刻（作者の時刻。エポックからの秒）。 */
    val timeSeconds: Long,
    val subject: String,
) {
    val shortHash: String get() = hash.take(SHORT_HASH_LENGTH)
}

/** 1 つのコミットの中身（メッセージの全文とファイルごとの差分）。 */
data class GitCommitDetail(
    val commit: GitCommit,
    /** 件名を含むメッセージの全文。 */
    val message: String,
    val files: List<DiffFile>,
    val additions: Int,
    val deletions: Int,
    /** 差分が大きく、途中で切った。 */
    val truncated: Boolean,
)

/** シェルで Git を読んだ結果。 */
sealed interface GitResult<out T> {
    data class Ok<T>(val value: T) : GitResult<T>
    /** 作業フォルダが Git のリポジトリではない。 */
    data object NotGit : GitResult<Nothing>
    /** まだコミットが無い（履歴）、またはコミットが見つからない（中身）。 */
    data object Empty : GitResult<Nothing>
    /** 作業フォルダが無い。 */
    data object NoFolder : GitResult<Nothing>
    /** シェルを開けない・時間切れ・読めない出力。 */
    data object Failed : GitResult<Nothing>
}

/** 1 ページ分のコミット。[hasMore] なら続きがある。 */
data class GitLogPage(val commits: List<GitCommit>, val hasMore: Boolean)

/**
 * シェルへ送る入力（最後の改行込み）。[root] の作業フォルダで [skip] 件目から [count] 件を読む。
 * HEAD に加えて、並行開発のブランチ（手元とリモートの、名前が `openclaw/` で始まるもの）もたどる（まだ入っていない枝を見せる）。
 */
fun gitLogCommand(root: String, skip: Int, count: Int, nonce: String): String =
    gitCommand(nonce, listOf("log", root, skip.toString(), (count + 1).toString()))

/**
 * [branch] が既定のブランチに入っているかを確かめる入力（並行開発を終えてよいかの判断）。[root] は元のリポジトリか
 * ワークツリーのフォルダ（ブランチは共通）。既定のブランチは `origin/HEAD`、無ければ origin/main・origin/master・main・master の順。
 */
fun gitMergedCommand(root: String, branch: String, nonce: String): String =
    gitCommand(nonce, listOf("merged", root, branch))

/** 1 つのコミットの中身を読む入力。差分は [maxPatchBytes] で切る。 */
fun gitShowCommand(root: String, hash: String, nonce: String, maxPatchBytes: Int = MAX_PATCH_BYTES): String =
    gitCommand(nonce, listOf("show", root, hash, maxPatchBytes.toString()))

// shortcut: POSIX のシェル（bash・zsh・sh）前提（fileOpCommand と同じ）。fish では $? が使えず結果が Failed になる
private fun gitCommand(nonce: String, args: List<String>): String {
    val quoted = args.joinToString(" ", transform = ::shellQuote)
    // 先に履歴のファイルを外す（使い捨てのシェルの入力を、利用者のシェルの履歴に残さない）。
    // 印の \036 は送る文字では書かない（打ち返された入力を印と取り違えない）
    return "unset HISTFILE\rstty -echo; printf '\\036%s:b\\036' ${shellQuote(nonce)}; " +
        "sh -c ${shellQuote(GIT_SCRIPT)} sumahoclaw-git $quoted; printf '\\036%s:%s\\036\\n' ${shellQuote(nonce)} \"$?\"\r"
}

/** 出力から 1 ページ分を読む。印がまだ無ければ null（続きを待つ）。 */
fun parseGitLogOutput(output: String, nonce: String, count: Int): GitResult<GitLogPage>? =
    parseShellBlobs(output, nonce)?.map { blobs ->
        val all = parseCommitRecords(blobs.firstOrNull() ?: ByteArray(0))
        GitLogPage(all.take(count), all.size > count)
    }

/** ブランチが既定のブランチに入っているか。 */
data class GitMerged(val merged: Boolean, val base: String)

/** 出力から [gitMergedCommand] の結果を読む。印がまだ無ければ null。ブランチが無ければ [GitResult.Empty]。 */
fun parseGitMergedOutput(output: String, nonce: String): GitResult<GitMerged>? =
    parseShellBlobs(output, nonce)?.map { blobs ->
        val text = String(blobs.firstOrNull() ?: return@map null, Charsets.UTF_8).trim()
        val (answer, base) = text.split(' ', limit = 2).takeIf { it.size == 2 } ?: return@map null
        when (answer) {
            "yes" -> GitMerged(true, base)
            "no" -> GitMerged(false, base)
            else -> null
        }
    }

/** 出力から 1 つのコミットの中身を読む。印がまだ無ければ null。 */
fun parseGitShowOutput(output: String, nonce: String, maxPatchBytes: Int = MAX_PATCH_BYTES): GitResult<GitCommitDetail>? =
    parseShellBlobs(output, nonce)?.map { blobs ->
        if (blobs.size < 3) return@map null
        val (meta, message) = parseCommitMeta(blobs[0]) ?: return@map null
        val patchBytes = blobs[2]
        val truncated = patchBytes.size >= maxPatchBytes
        val files = mergeNumstatAndPatch(String(blobs[1], Charsets.UTF_8), String(patchBytes, Charsets.UTF_8), truncated)
        GitCommitDetail(meta, message, files, files.sumOf { it.additions }, files.sumOf { it.deletions }, truncated)
    }

private inline fun <T : Any> GitResult<List<ByteArray>>.map(transform: (List<ByteArray>) -> T?): GitResult<T> = when (this) {
    is GitResult.Ok -> transform(value)?.let { GitResult.Ok(it) } ?: GitResult.Failed
    GitResult.NotGit -> GitResult.NotGit
    GitResult.Empty -> GitResult.Empty
    GitResult.NoFolder -> GitResult.NoFolder
    GitResult.Failed -> GitResult.Failed
}

/** 印の間の base64 の塊（`.` で区切る）を取り出す。終わりの印がまだ無ければ null。 */
internal fun parseShellBlobs(output: String, nonce: String): GitResult<List<ByteArray>>? {
    val end = Regex("\u001e" + Regex.escape(nonce) + ":(\\d+)\u001e").find(output) ?: return null
    return when (end.groupValues[1].toInt()) {
        0 -> {
            val beginMark = "\u001e$nonce:b\u001e"
            val begin = output.lastIndexOf(beginMark, end.range.first)
            if (begin < 0) return GitResult.Failed
            val body = output.substring(begin + beginMark.length, end.range.first).filter { it in BASE64_CHARS }
            runCatching { body.split('.').map { java.util.Base64.getDecoder().decode(it) } }
                .fold({ GitResult.Ok(it) }, { GitResult.Failed })
        }
        3 -> GitResult.NotGit
        4 -> GitResult.NoFolder
        5 -> GitResult.Empty
        else -> GitResult.Failed
    }
}

/** `git log` の 1 件（`%H %P %D %an %at %s` を \x1f で区切り、\x1e で終える）を読む。 */
internal fun parseCommitRecords(bytes: ByteArray): List<GitCommit> =
    String(bytes, Charsets.UTF_8).split(RECORD_END).mapNotNull { record ->
        val fields = record.trimStart('\n').split(FIELD_SEPARATOR, limit = 6)
        if (fields.size < 6 || fields[0].isBlank()) return@mapNotNull null
        GitCommit(
            hash = fields[0],
            parents = fields[1].split(' ').filter(String::isNotBlank),
            refs = parseDecorations(fields[2]),
            author = fields[3],
            timeSeconds = fields[4].toLongOrNull() ?: 0,
            subject = fields[5].trimEnd('\n'),
        )
    }

/** 中身の頭（`%H %P %D %an %at %B`）。件名はメッセージの最初の行。 */
private fun parseCommitMeta(bytes: ByteArray): Pair<GitCommit, String>? {
    val fields = String(bytes, Charsets.UTF_8).split(FIELD_SEPARATOR, limit = 6)
    if (fields.size < 6 || fields[0].isBlank()) return null
    val message = fields[5].trim('\n')
    val commit = GitCommit(
        hash = fields[0].trim(),
        parents = fields[1].split(' ').filter(String::isNotBlank),
        refs = parseDecorations(fields[2]),
        author = fields[3],
        timeSeconds = fields[4].trim().toLongOrNull() ?: 0,
        subject = message.lineSequence().firstOrNull().orEmpty(),
    )
    return commit to message
}

/** `%D`（`--decorate=full`）を読む。`refs/remotes/<名前>/HEAD` は飾りなので外す。 */
internal fun parseDecorations(text: String): List<GitRef> = text.split(", ").mapNotNull { raw ->
    val item = raw.trim()
    when {
        item.isEmpty() -> null
        item == "HEAD" -> GitRef("HEAD", GitRefKind.DETACHED_HEAD)
        item.startsWith("HEAD -> ") -> GitRef(item.removePrefix("HEAD -> ").removePrefix("refs/heads/"), GitRefKind.CURRENT)
        item.startsWith("tag: ") -> GitRef(item.removePrefix("tag: ").removePrefix("refs/tags/"), GitRefKind.TAG)
        item.startsWith("refs/heads/") -> GitRef(item.removePrefix("refs/heads/"), GitRefKind.BRANCH)
        item.startsWith("refs/remotes/") -> item.removePrefix("refs/remotes/").takeUnless { it.endsWith("/HEAD") }
            ?.let { GitRef(it, GitRefKind.REMOTE) }
        item.startsWith("refs/") -> null
        else -> GitRef(item, GitRefKind.BRANCH)
    }
}

/**
 * `--numstat -z` とパッチを合わせて、ファイルごとの差分にする。パッチは `diff --git` ごとに切り、同じ順で割り当てる
 * （どちらも Git が同じ順に出す）。数が合わないとき・切ったあとの分は、差分の中身を持たない。
 */
internal fun mergeNumstatAndPatch(numstat: String, patch: String, truncated: Boolean): List<DiffFile> {
    val stats = parseNumstatZ(numstat)
    val chunks = splitPatch(patch)
    // 切っていなければ数がそろうはず。そろわなければ中身を割り当てない（取り違えるよりよい）
    val aligned = chunks.size == stats.size || (truncated && chunks.size <= stats.size)
    return stats.mapIndexed { index, stat ->
        val chunk = if (aligned) chunks.getOrNull(index) else null
        // 切った最後の 1 つは途中までなので出さない
        val usable = chunk?.takeUnless { truncated && index == chunks.size - 1 }
        DiffFile(
            path = stat.path,
            oldPath = stat.oldPath,
            status = when {
                stat.oldPath != null -> "renamed"
                chunk?.contains("\nnew file mode ") == true -> "added"
                chunk?.contains("\ndeleted file mode ") == true -> "deleted"
                else -> "modified"
            },
            additions = stat.additions ?: 0,
            deletions = stat.deletions ?: 0,
            binary = stat.additions == null,
            patch = usable?.let(::patchBody)?.takeIf { stat.additions != null },
        )
    }
}

private data class NumStat(val additions: Int?, val deletions: Int?, val path: String, val oldPath: String?)

/** `added\tdeleted\tpath\0`、名前の変更は `added\tdeleted\t\0old\0new\0`。二進は数が `-`。 */
private fun parseNumstatZ(text: String): List<NumStat> {
    val parts = text.split('\u0000')
    val out = mutableListOf<NumStat>()
    var i = 0
    while (i < parts.size) {
        val head = parts[i].trimStart('\n')
        val cols = head.split('\t', limit = 3)
        if (cols.size < 3) { i++; continue }
        val add = cols[0].toIntOrNull()
        val del = cols[1].toIntOrNull()
        if (cols[2].isEmpty() && i + 2 < parts.size) {
            out += NumStat(add, del, parts[i + 2], parts[i + 1])
            i += 3
        } else {
            out += NumStat(add, del, cols[2], null)
            i++
        }
    }
    return out
}

private fun splitPatch(patch: String): List<String> {
    if (patch.isBlank()) return emptyList()
    val starts = Regex("(?m)^diff --git ").findAll(patch).map { it.range.first }.toList()
    return starts.mapIndexed { index, start -> patch.substring(start, starts.getOrElse(index + 1) { patch.length }) }
}

/** 変更量のシートと同じ形（`---` / `+++` から下）にする。 */
private fun patchBody(chunk: String): String? {
    val from = Regex("(?m)^(--- |@@ )").find(chunk)?.range?.first ?: return null
    return chunk.substring(from).trimEnd('\n')
}

/** グラフの 1 本の線（列 [from] から列 [to] へ）。[main] は本流（HEAD の一番目の親をたどる列 0）の線。 */
data class GraphEdge(val from: Int, val to: Int, val main: Boolean)

/**
 * 1 行分のグラフ。行の上半分（上の行から点まで）と下半分（点から下の行まで）の線。
 * [width] はこの行で使う列の数。
 */
data class GraphRow(
    val column: Int,
    val width: Int,
    val top: List<GraphEdge>,
    val bottom: List<GraphEdge>,
    val main: Boolean,
    val merge: Boolean,
)

/**
 * コミットの並び（`--topo-order`、新しい順）に列を割り当てる。列は待っている親のハッシュを持ち、空いた列は再び使う。
 * HEAD の一番目の親をたどる列 0 が本流になる。HEAD より新しい枝（並行開発のブランチ）が先に来ても、列 0 は HEAD のために空けておく。
 */
fun layoutGraph(commits: List<GitCommit>): List<GraphRow> {
    val head = commits.firstOrNull { c -> c.refs.any { it.kind == GitRefKind.CURRENT || it.kind == GitRefKind.DETACHED_HEAD } }
    // 列 0 の予約（HEAD が来るまで線を引かず、ほかの枝にも使わせない）
    val lanes = mutableListOf<String?>()
    if (head != null && head !== commits.first()) lanes += HEAD_LANE
    return commits.map { commit ->
        // HEAD は、ほかの枝から待たれていても列 0 に置く（待っていた列は点へ寄せる）
        var column = if (commit === head && lanes.firstOrNull() == HEAD_LANE) 0 else lanes.indexOf(commit.hash)
        if (column < 0) {
            column = lanes.indexOf(null).takeIf { it >= 0 } ?: lanes.size.also { lanes += null }
        }
        if (lanes[column] == HEAD_LANE) lanes[column] = null
        // 上半分: 待っていた列のうち、このコミットを待つものは点へ寄せ、ほかはまっすぐ通す
        val top = lanes.mapIndexedNotNull { index, hash ->
            when (hash) {
                null, HEAD_LANE -> null
                commit.hash -> GraphEdge(index, column, main = index == 0 && column == 0)
                else -> GraphEdge(index, index, main = index == 0)
            }
        }
        for (index in lanes.indices) if (lanes[index] == commit.hash) lanes[index] = null
        // 下半分: 一番目の親は同じ列で、ほかの親は待っている列か空いた列へ
        val fromNode = mutableListOf<GraphEdge>()
        commit.parents.forEachIndexed { order, parent ->
            val target = if (order == 0 && lanes[column] == null) {
                column.also { lanes[it] = parent }
            } else {
                lanes.indexOf(parent).takeIf { it >= 0 }
                    ?: (lanes.indexOf(null).takeIf { it >= 0 } ?: lanes.size.also { lanes += null }).also { lanes[it] = parent }
            }
            fromNode += GraphEdge(column, target, main = column == 0 && target == 0)
        }
        val passing = lanes.mapIndexedNotNull { index, hash ->
            if (hash == null || hash == HEAD_LANE || fromNode.any { it.to == index }) null else GraphEdge(index, index, main = index == 0)
        }
        while (lanes.isNotEmpty() && lanes.last() == null) lanes.removeAt(lanes.lastIndex)
        val width = maxOf(column + 1, top.maxOfOrNull { maxOf(it.from, it.to) + 1 } ?: 0, (fromNode + passing).maxOfOrNull { maxOf(it.from, it.to) + 1 } ?: 0)
        GraphRow(column, width, top, fromNode.distinct() + passing, main = column == 0, merge = commit.parents.size > 1)
    }
}

/** 1 ページの件数と、1 つのコミットの差分の上限。 */
const val GIT_LOG_PAGE_SIZE = 200
const val MAX_PATCH_BYTES = 512 * 1024
private const val SHORT_HASH_LENGTH = 7
/** [layoutGraph] で、HEAD が来るまで列 0 を空けておく印（ハッシュには現れない文字列）。 */
private const val HEAD_LANE = "\u0000head"
private const val FIELD_SEPARATOR = "\u001f"
private const val RECORD_END = "\u001e"
private val BASE64_CHARS = (('A'..'Z') + ('a'..'z') + ('0'..'9') + listOf('+', '/', '=', '.')).toSet()

/**
 * 履歴を読むスクリプト（sh -c の引数。`$1` が log / show / merged、`$2` が作業フォルダ）。
 * 終わり方: 0 = 読めた、3 = Git でない、4 = フォルダが無い、5 = コミット・ブランチが無い・見つからない、1 = そのほか。
 */
internal val GIT_SCRIPT = """
mode=${"$"}1 root=${"$"}2
cd -P -- "${"$"}root" 2>/dev/null || exit 4
git rev-parse --is-inside-work-tree >/dev/null 2>&1 || exit 3
g() { git --no-pager -c core.quotepath=off -c log.showSignature=false -c color.ui=false "${"$"}@"; }
case "${"$"}mode" in
  log)
    g rev-parse -q --verify HEAD >/dev/null 2>&1 || exit 5
    out=${"$"}(g log --topo-order --decorate=full --skip="${"$"}3" --max-count="${"$"}4" --format='%H%x1f%P%x1f%D%x1f%an%x1f%at%x1f%s%x1e' HEAD --branches='openclaw/*' --remotes='*/openclaw/*' -- 2>/dev/null) || exit 1
    printf '%s' "${"$"}out" | base64 ;;
  show)
    g rev-parse -q --verify "${"$"}3^{commit}" >/dev/null 2>&1 || exit 5
    meta=${"$"}(g show -s --decorate=full --format='%H%x1f%P%x1f%D%x1f%an%x1f%at%x1f%B' "${"$"}3" -- 2>/dev/null) || exit 1
    printf '%s' "${"$"}meta" | base64
    printf '.'
    g show --format= --numstat -z -M --diff-merges=first-parent "${"$"}3" -- 2>/dev/null | base64
    printf '.'
    g show --format= --patch -M --no-ext-diff --no-textconv --diff-merges=first-parent "${"$"}3" -- 2>/dev/null | head -c "${"$"}4" | base64 ;;
  merged)
    g rev-parse -q --verify "refs/heads/${"$"}3^{commit}" >/dev/null 2>&1 || exit 5
    base=${"$"}(g symbolic-ref -q refs/remotes/origin/HEAD 2>/dev/null)
    if [ -z "${"$"}base" ]; then
      for c in refs/remotes/origin/main refs/remotes/origin/master refs/heads/main refs/heads/master; do
        if g rev-parse -q --verify "${"$"}c" >/dev/null 2>&1; then base=${"$"}c; break; fi
      done
    fi
    [ -n "${"$"}base" ] || exit 1
    g merge-base --is-ancestor "refs/heads/${"$"}3" "${"$"}base" 2>/dev/null
    case ${"$"}? in 0) r=yes ;; 1) r=no ;; *) exit 1 ;; esac
    printf '%s %s' "${"$"}r" "${"$"}{base#refs/}" | base64 ;;
  *) exit 64 ;;
esac
exit 0
""".trim()

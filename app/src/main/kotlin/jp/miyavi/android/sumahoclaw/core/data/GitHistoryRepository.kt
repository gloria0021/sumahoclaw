package jp.miyavi.android.sumahoclaw.core.data

import java.util.UUID

/**
 * Git の履歴（会話のメニューの「履歴」）。ターミナルと同じ `operator.admin` の範囲でだけ使える。
 * 読むたびに使い捨てのシェルを 1 つ開いて閉じる（[GitHistory.kt] のコマンド）。
 */
class GitHistoryRepository(private val terminal: TerminalRepository) {

    /** 使えるか（ターミナルを開ける接続か）。 */
    fun available(): Boolean = terminal.availability() == null

    /** [root] の HEAD から [skip] 件目のあとの 1 ページ。 */
    suspend fun log(agentId: String?, root: String, skip: Int, count: Int = GIT_LOG_PAGE_SIZE): GitResult<GitLogPage> {
        val nonce = UUID.randomUUID().toString()
        return terminal.runOnce(agentId, gitLogCommand(root, skip, count, nonce), TIMEOUT_MS) {
            parseGitLogOutput(it, nonce, count)
        } ?: GitResult.Failed
    }

    /** [branch] が既定のブランチに入っているか（[root] は元のリポジトリかワークツリーのフォルダ）。 */
    suspend fun merged(agentId: String?, root: String, branch: String): GitResult<GitMerged> {
        val nonce = UUID.randomUUID().toString()
        return terminal.runOnce(agentId, gitMergedCommand(root, branch, nonce), TIMEOUT_MS) {
            parseGitMergedOutput(it, nonce)
        } ?: GitResult.Failed
    }

    /** 1 つのコミットの中身。 */
    suspend fun show(agentId: String?, root: String, hash: String): GitResult<GitCommitDetail> {
        val nonce = UUID.randomUUID().toString()
        return terminal.runOnce(agentId, gitShowCommand(root, hash, nonce), TIMEOUT_MS) {
            parseGitShowOutput(it, nonce)
        } ?: GitResult.Failed
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}

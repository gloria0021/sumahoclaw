package jp.miyavi.android.sumahoclaw.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import jp.miyavi.android.sumahoclaw.core.data.GitCommit
import jp.miyavi.android.sumahoclaw.core.data.GitCommitDetail
import jp.miyavi.android.sumahoclaw.core.data.GitHistoryRepository
import jp.miyavi.android.sumahoclaw.core.data.GitResult
import jp.miyavi.android.sumahoclaw.core.data.GraphRow
import jp.miyavi.android.sumahoclaw.core.data.layoutGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 履歴の 1 行（グラフの列と、日時の文字は ViewModel で一度だけ作る）。 */
data class HistoryRow(val commit: GitCommit, val graph: GraphRow, val date: String)

/** 最初の 1 ページを読めないときの理由。 */
enum class HistoryProblem { NOT_GIT, EMPTY, NO_FOLDER, UNAVAILABLE, FAILED }

data class GitHistoryUiState(
    val rows: List<HistoryRow> = emptyList(),
    /** どの行でも同じ幅にするグラフの列の数（件名の頭をそろえる）。 */
    val lanes: Int = 1,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    /** 最初の 1 ページを読めなかった。 */
    val problem: HistoryProblem? = null,
    /** 続きを読めなかった（一覧の末尾で取り直せる）。 */
    val moreFailed: Boolean = false,
)

/**
 * Git の履歴の画面（会話のメニューの「履歴」）。HEAD から新しい順に 1 ページずつ読み、末尾に来たら続きを読む。
 * グラフの列は読んだ分の全体で割り当て直す（続きを足しても上の行の線は変わらない）。
 */
class GitHistoryViewModel(
    private val repository: GitHistoryRepository,
    private val agentId: String?,
    private val root: String,
    private val formatTime: (Long) -> String,
) : ViewModel() {
    private val _state = MutableStateFlow(GitHistoryUiState())
    val state: StateFlow<GitHistoryUiState> = _state.asStateFlow()

    private var commits: List<GitCommit> = emptyList()
    private var loadJob: Job? = null
    private val details = mutableMapOf<String, GitCommitDetail>()

    init {
        reload()
    }

    /** 最初から読み直す。 */
    fun reload() {
        loadJob?.cancel()
        commits = emptyList()
        _state.value = GitHistoryUiState(loading = true)
        loadJob = viewModelScope.launch { loadPage(first = true) }
    }

    /** 末尾に来たら続きを読む（読んでいる最中・続きが無いときは何もしない）。 */
    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || !current.hasMore || loadJob?.isActive == true) return
        _state.update { it.copy(loadingMore = true, moreFailed = false) }
        loadJob = viewModelScope.launch { loadPage(first = false) }
    }

    private suspend fun loadPage(first: Boolean) {
        if (!repository.available()) {
            _state.update { it.copy(loading = false, loadingMore = false, problem = HistoryProblem.UNAVAILABLE) }
            return
        }
        when (val result = repository.log(agentId, root, skip = commits.size)) {
            is GitResult.Ok -> {
                // 続きのページの頭が前のページと重なっていたら（読むあいだにコミットが増えた）、重ならない所から足す
                val known = commits.mapTo(HashSet()) { it.hash }
                val next = commits + result.value.commits.filterNot { it.hash in known }
                commits = next
                val built = withContext(Dispatchers.Default) {
                    val graph = layoutGraph(next)
                    next.mapIndexed { index, commit -> HistoryRow(commit, graph[index], formatTime(commit.timeSeconds * 1000)) }
                }
                _state.update {
                    it.copy(
                        rows = built,
                        lanes = built.maxOfOrNull { row -> row.graph.width }?.coerceAtLeast(1) ?: 1,
                        loading = false,
                        loadingMore = false,
                        hasMore = result.value.hasMore,
                        problem = null,
                        moreFailed = false,
                    )
                }
            }
            else -> {
                val problem = when (result) {
                    GitResult.NotGit -> HistoryProblem.NOT_GIT
                    GitResult.Empty -> HistoryProblem.EMPTY
                    GitResult.NoFolder -> HistoryProblem.NO_FOLDER
                    else -> HistoryProblem.FAILED
                }
                _state.update {
                    if (first) it.copy(loading = false, problem = problem) else it.copy(loadingMore = false, moreFailed = true)
                }
            }
        }
    }

    /** 1 つのコミットの中身（一度読んだものは覚えておく）。 */
    suspend fun detail(hash: String): GitResult<GitCommitDetail> {
        details[hash]?.let { return GitResult.Ok(it) }
        if (!repository.available()) return GitResult.Failed
        return repository.show(agentId, root, hash).also { if (it is GitResult.Ok) details[hash] = it.value }
    }
}

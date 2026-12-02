package jp.miyavi.android.sumahoclaw.feature.search

import jp.miyavi.android.sumahoclaw.core.data.SearchHit
import jp.miyavi.android.sumahoclaw.core.data.SessionSummary
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 検索の画面で押した結果。会話の画面がその会話を開き、同じ語の会話の中の検索でそのメッセージへ送る。 */
data class SearchJump(val hit: SearchHit, val query: String, val session: SessionSummary?)

/** 検索の画面から会話の画面へ、押した結果を渡す（画面ごとの ViewModel をまたぐため、アプリに 1 つ）。 */
class SearchJumps {
    private val _jumps = MutableSharedFlow<SearchJump>(extraBufferCapacity = 4)
    val jumps: SharedFlow<SearchJump> = _jumps.asSharedFlow()

    fun emit(jump: SearchJump) {
        _jumps.tryEmit(jump)
    }
}

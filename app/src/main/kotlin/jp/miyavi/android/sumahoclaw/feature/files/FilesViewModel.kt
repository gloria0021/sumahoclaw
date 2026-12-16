package jp.miyavi.android.sumahoclaw.feature.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import jp.miyavi.android.sumahoclaw.core.data.FileDownloads
import jp.miyavi.android.sumahoclaw.core.data.FileEntry
import androidx.lifecycle.SavedStateHandle
import jp.miyavi.android.sumahoclaw.core.data.FileListing
import jp.miyavi.android.sumahoclaw.core.data.FileOp
import jp.miyavi.android.sumahoclaw.core.data.FileOpResult
import jp.miyavi.android.sumahoclaw.core.data.FileOpsRepository
import jp.miyavi.android.sumahoclaw.core.data.FileRoot
import jp.miyavi.android.sumahoclaw.core.data.FileSource
import jp.miyavi.android.sumahoclaw.core.data.OpenedFile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 一覧の状態。 */
sealed interface ListingState {
    data object Loading : ListingState
    data class Loaded(val listing: FileListing) : ListingState
    data object Failed : ListingState
}

/** 開いたファイルの状態（data-model の移り変わり）。 */
sealed interface OpenedState {
    val path: String
    data class Loading(override val path: String) : OpenedState
    data class Failed(override val path: String, val missing: Boolean) : OpenedState
    data class Ready(
        val file: OpenedFile,
        /** 読むときの色分け（ViewModel で一度だけ作る）。 */
        val spans: List<TokenSpan>,
        /** Markdown / HTML ならプレビューできる。 */
        val preview: PreviewFormat? = null,
        /** HTML のプレビュー用に、相対の CSS・JS・画像を埋め込んだもの（無ければ元の文字）。 */
        val htmlInline: String? = null,
        /** Markdown の塗（ViewModel で一度だけ解析する）。 */
        val blocks: List<MarkdownBlock> = emptyList(),
        /** 元の文字を見ている（プレビューできるファイルは、ふだんはプレビュー）。 */
        val showCode: Boolean = preview == null,
        /** ファイル内の検索（null なら閉じている）。 */
        val search: FileSearch? = null,
        /** 引き下げて読み直している（表示はそのまま、終わったら中身だけ入れ替える）。 */
        val refreshing: Boolean = false,
    ) : OpenedState {
        override val path: String get() = file.path
    }
}

data class FilesUiState(
    /** 作業フォルダ（会話に作業フォルダが無ければ null）。 */
    val sessionRoot: FileRoot.Session?,
    val workspaceRoot: FileRoot.Workspace,
    val root: FileRoot,
    /** ファイルのツリー（spec 005 US4）。 */
    val tree: FileTreeState = FileTreeState(),
    /** 作業フォルダの絶対パス（ファイルの操作に使う。ワークスペースでは null）。 */
    val rootPath: String? = null,
    val opened: OpenedState? = null,
    /** ファイルの作成・削除・名前の変更ができる（作業フォルダで、ターミナルを開ける接続。spec 005 FR-065・066）。 */
    val canModify: Boolean = false,
    /** 操作の途中のパス（その行に進み具合を出す）。 */
    val pendingOp: String? = null,
    /** ツリーを引き下げて読み直している。 */
    val treeRefreshing: Boolean = false,
    /** アップロードの途中（何件目か）。 */
    val upload: UploadStatus? = null,
) {
    /** 画面の中だけで済む「戻る」（検索）があるか。 */
    val handlesBackInPage: Boolean
        get() = (opened as? OpenedState.Ready)?.search != null

    val rows: List<TreeRow> get() = flattenTree(tree)
}

/** アップロードの進み。[index] は 0 始まり、[size] は今送っているファイルの大きさ（分かれば）。 */
/** アップロードの進み。[sent] は今の件を送ったバイト数（分けて送るので、断片を送るたびに増える）。 */
data class UploadStatus(val parent: String, val index: Int, val total: Int, val name: String, val size: Long? = null, val sent: Long = 0)

sealed interface FilesEvent {
    /**
     * アップロードが終わった。[done] 件置けた、[tooLarge] は容量の上限を超えて送らなかった名前、
     * [failed] はそれ以外で置けなかった件数、[cancelled] は途中で止めた。
     */
    data class Uploaded(val done: Int, val failed: Int, val tooLarge: List<String> = emptyList(), val cancelled: Boolean = false) : FilesEvent
    data object FileGone : FilesEvent
    /** 編集はエディターの画面で行う（spec 008）。画面がエディターを開く。 */
    data class OpenEditor(val file: OpenedFile) : FilesEvent
    /** 読み直しに失敗した（表示は前のまま）。[tree] ならツリー（引き下げ）、そうでなければ開いたファイル（読み直すボタン）。 */
    data class RefreshFailed(val tree: Boolean) : FilesEvent
    /** 開いたファイルを読み直せた。[changed] なら中身が変わっていた。 */
    data class Refreshed(val changed: Boolean) : FilesEvent
    /** ファイルの操作の結果（spec 005 FR-067）。 */
    data class Operated(val op: FileOp, val result: FileOpResult) : FilesEvent
}

/**
 * ファイルビューア（spec 002 US1〜US3）。一覧・開く・ダウンロード。編集・保存・下書きはエディターの画面（spec 008）。
 * 色分けの解析は Default のスレッドで一度だけ（AGENTS.md 1）。
 */
class FilesViewModel(
    private val files: FileSource,
    private val downloader: FileDownloads,
    sessionKey: String,
    agentId: String,
    /** 会話に作業フォルダがあるか（無ければワークスペースから始める）。 */
    hasWorkingFolder: Boolean,
    /** ファイルの作成・削除・名前の変更（無ければ出さない）。 */
    private val ops: FileOpsRepository? = null,
    /** 開いていたフォルダとファイル（プロセスの終了を越えて残す。spec 005 FR-042）。 */
    private val saved: SavedStateHandle = SavedStateHandle(),
    /** 折り返しの選択を覚える所（無ければ画面の中だけ）。 */
    private val settings: jp.miyavi.android.sumahoclaw.core.settings.SettingsStore? = null,
    /** 最後に開いていたファイルと展開を、アプリを閉じても覚えておく所（会話ごと）。 */
    private val memory: FileViewMemory? = null,
    /** エディターで保存した結果（開いているファイルを差し替える。spec 008）。 */
    editorResults: kotlinx.coroutines.flow.Flow<jp.miyavi.android.sumahoclaw.feature.editor.EditorResult>? = null,
) : ViewModel() {
    init {
        // 前回の続き（最後に開いたファイル・展開していたフォルダ）から始める
        if (memory != null && saved.keys().isEmpty()) memory.load().forEach { (key, value) -> saved[key] = value }
    }

    /** コードを折り返すか（spec 005 FR-053）。 */
    val wrap: StateFlow<Boolean> = settings?.codeWrap?.let { flow ->
        flow.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)
    } ?: MutableStateFlow(false)

    fun toggleWrap() {
        val next = !wrap.value
        settings?.let { viewModelScope.launch { it.setCodeWrap(next) } } ?: (wrap as MutableStateFlow).let { it.value = next }
    }

    private val agentId = agentId
    private val sessionRoot = FileRoot.Session(sessionKey, agentId).takeIf { hasWorkingFolder }
    private val workspaceRoot = FileRoot.Workspace(agentId)

    private val _state = MutableStateFlow(
        FilesUiState(
            sessionRoot, workspaceRoot,
            root = if (saved.get<Boolean>(KEY_WORKSPACE) == true) workspaceRoot else sessionRoot ?: workspaceRoot,
            tree = FileTreeState(expanded = saved.get<ArrayList<String>>(KEY_EXPANDED).orEmpty().toSet()),
        ),
    )
    val state: StateFlow<FilesUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<FilesEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<FilesEvent> = _events.asSharedFlow()

    private val listJobs = mutableMapOf<String, Job>()
    /** 引き下げての読み直しで読めなかったフォルダ（前の一覧を残したもの）。 */
    private val refreshFailures = mutableSetOf<String>()

    /** 開いたファイルの状態の移り変わり（004 と共有）。状態は [_state] の `opened` に同期して書く。 */
    private val opened = OpenedFileController(
        scope = viewModelScope,
        files = files,
        read = { _state.value.opened },
        write = { block -> _state.update { it.copy(opened = block(it.opened)) } },
        emit = { _events.tryEmit(it) },
    )

    init {
        _state.value.tree.needsLoad().forEach(::load)
        saved.get<String>(KEY_OPENED)?.let { opened.open(_state.value.root, it) }
        updateCanModify()
        editorResults?.let { flow ->
            viewModelScope.launch {
                flow.collect { r -> if (r is jp.miyavi.android.sumahoclaw.feature.editor.EditorResult.Saved) opened.applySaved(r.file) }
            }
        }
    }

    fun selectRoot(root: FileRoot) {
        if (root == _state.value.root) return
        opened.close()
        _state.update { it.copy(root = root, tree = FileTreeState(), rootPath = null, opened = null) }
        store(KEY_WORKSPACE, root is FileRoot.Workspace)
        persistTree()
        store(KEY_OPENED, null)
        listJobs.values.forEach { it.cancel() }
        listJobs.clear()
        load("")
        updateCanModify()
    }

    /** フォルダはその場で開閉、ファイルは開く。 */
    fun openEntry(entry: FileEntry) {
        if (entry.isDirectory) toggleFolder(entry.path) else openFile(entry.path)
    }

    fun toggleFolder(path: String) {
        _state.update { it.copy(tree = it.tree.toggle(path)) }
        persistTree()
        if (path in _state.value.tree.expanded && _state.value.tree.children[path].let { it == null || it == ListingState.Failed }) load(path)
    }

    private fun openFile(path: String, edit: Boolean = false) {
        opened.open(_state.value.root, path, edit)
        store(KEY_OPENED, path)
    }

    fun retry() {
        val current = _state.value.opened
        if (current is OpenedState.Failed) opened.open(_state.value.root, current.path)
        _state.value.tree.needsLoad().forEach(::load)
    }

    /** 開いているファイルを読み直す。 */
    fun refreshOpened() = opened.refresh()

    /**
     * ツリーを読み直す（引き下げ）。開いているフォルダは前の一覧を出したまま取り直し、
     * 閉じているフォルダの覚えていた中身は捨てる（次に開いたときに読む）。
     */
    fun refreshTree() {
        if (_state.value.treeRefreshing) return
        val paths = listOf("") + _state.value.tree.expanded
        _state.update { s -> s.copy(treeRefreshing = true, tree = s.tree.copy(children = s.tree.children.filterKeys { it in paths })) }
        val jobs = paths.map { load(it, quiet = true) }
        viewModelScope.launch {
            jobs.forEach { it.join() }
            _state.update { it.copy(treeRefreshing = false) }
            // 読めなかったフォルダがあれば知らせる（前の一覧は残している。途中で取り消したときは黙る）
            val failed = refreshFailures.isNotEmpty() && jobs.none { it.isCancelled }
            refreshFailures.clear()
            if (failed) _events.tryEmit(FilesEvent.RefreshFailed(tree = true))
        }
    }

    /** 戻る操作。true なら処理した（false なら画面を閉じてよい）。 */
    fun back(): Boolean {
        val current = _state.value.opened
        return when {
            current is OpenedState.Ready && current.search != null -> { closeSearch(); true }
            else -> false
        }
    }

    fun closeFile() {
        opened.close()
        store(KEY_OPENED, null)
    }

    /**
     * フォルダの中身を読む（読み込み中に同じフォルダを頼まれたら、前のものをやめて読み直す）。
     * [quiet] なら読み込み中の行に替えず前の一覧を出したままにし、失敗しても前の一覧を残す（引き下げての読み直し）。
     */
    private fun load(path: String, quiet: Boolean = false): Job {
        listJobs.remove(path)?.cancel()
        val root = _state.value.root
        val keep = quiet && _state.value.tree.children[path] is ListingState.Loaded
        if (!keep) _state.update { it.copy(tree = it.tree.loading(path)) }
        val job = viewModelScope.launch {
            val result = runCatchingNonCancel { files.list(root, path) }
            if (result == null && keep) refreshFailures += path
            _state.update { current ->
                if (current.root != root) current
                else if (result == null && keep) current
                else current.copy(
                    tree = current.tree.loaded(path, result?.let(ListingState::Loaded) ?: ListingState.Failed),
                    rootPath = if (path.isEmpty()) result?.root ?: current.rootPath else current.rootPath,
                )
            }
            if (path.isEmpty()) updateCanModify()
        }
        listJobs[path] = job
        return job
    }

    private fun store(key: String, value: Any?) {
        saved[key] = value
        memory?.save(key, value)
    }

    private fun persistTree() {
        store(KEY_EXPANDED, ArrayList(_state.value.tree.expanded))
    }

    private fun updateCanModify() = _state.update {
        it.copy(canModify = ops?.available() == true && it.root is FileRoot.Session && it.rootPath != null)
    }

    /**
     * ファイルの作成・削除・名前の変更（spec 005 US6）。終わったら親のフォルダを取り直して結果を確かめる（FR-067）。
     * 作ったファイルは編集できる状態で開き、名前を変えた・消したファイルが開いていれば開き直す・閉じる。
     */
    fun operate(op: FileOp) {
        val repo = ops ?: return
        val s = _state.value
        val root = s.rootPath ?: return
        if (!s.canModify || s.pendingOp != null) return
        val target = when (op) {
            is FileOp.CreateFile -> childPath(op.parent, op.name)
            is FileOp.CreateFolder -> childPath(op.parent, op.name)
            is FileOp.Rename -> op.path
            is FileOp.Delete -> op.path
            is FileOp.Place -> childPath(op.parent, op.name)
            // アップロードの内側だけで使う（利用者の操作ではない）
            is FileOp.Discard -> return
        }
        val parent = when (op) {
            is FileOp.CreateFile -> op.parent
            is FileOp.CreateFolder -> op.parent
            is FileOp.Rename -> op.path.substringBeforeLast('/', "")
            is FileOp.Delete -> op.path.substringBeforeLast('/', "")
            is FileOp.Place -> op.parent
            is FileOp.Discard -> return
        }
        _state.update { it.copy(pendingOp = target) }
        viewModelScope.launch {
            val result = runCatchingNonCancel { repo.run(agentId, root, op) } ?: FileOpResult.Unknown
            val openedPath = _state.value.opened?.path
            _state.update { current ->
                var tree = current.tree.invalidate(parent)
                if (result == FileOpResult.Done || result == FileOpResult.Unknown) {
                    if (op is FileOp.Rename || op is FileOp.Delete) tree = tree.forget(target)
                    if (op is FileOp.CreateFolder && parent.isNotEmpty() && parent !in tree.expanded) tree = tree.toggle(parent)
                    if (op is FileOp.CreateFile && parent.isNotEmpty() && parent !in tree.expanded) tree = tree.toggle(parent)
                }
                current.copy(tree = tree, pendingOp = null)
            }
            persistTree()
            load(parent)
            if (result == FileOpResult.Done) {
                when (op) {
                    is FileOp.CreateFile -> openFile(target, edit = true)
                    is FileOp.Rename -> if (openedPath == target || openedPath?.startsWith("$target/") == true) {
                        closeFile()
                        if (openedPath == target) openFile(childPath(parent, op.newName))
                    }
                    is FileOp.Delete -> if (openedPath == target || openedPath?.startsWith("$target/") == true) closeFile()
                    is FileOp.CreateFolder, is FileOp.Place, is FileOp.Discard -> Unit
                }
            }
            _events.tryEmit(FilesEvent.Operated(op, result))
        }
    }

    /**
     * 端末のファイルを [parent] にアップロードする（1 つずつ。終わったらフォルダを読み直して知らせる）。
     * 置く名前と上書きするかは、呼ぶ側が同じ名前の確認を済ませて [files] に入れておく。
     */
    fun upload(parent: String, files: List<jp.miyavi.android.sumahoclaw.core.data.UploadFile>) {
        val repo = ops ?: return
        val s = _state.value
        val root = s.rootPath ?: return
        if (!s.canModify || s.upload != null || files.isEmpty()) return
        _state.update { it.copy(upload = UploadStatus(parent, 0, files.size, files.first().name, files.first().size)) }
        uploadJob = viewModelScope.launch {
            var results: List<FileOpResult> = emptyList()
            var cancelled = false
            try {
                results = runCatchingNonCancel {
                    repo.upload(agentId, root, parent, files) { index, file, sent ->
                        _state.update { it.copy(upload = UploadStatus(parent, index, files.size, file.name, file.size, sent)) }
                    }
                } ?: List(files.size) { FileOpResult.Unknown }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled = true
                throw e
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    _state.update { current ->
                        var tree = current.tree.invalidate(parent)
                        if (parent.isNotEmpty() && parent !in tree.expanded) tree = tree.toggle(parent)
                        current.copy(tree = tree, upload = null)
                    }
                    persistTree()
                    load(parent)
                    val tooLarge = files.zip(results).filter { (_, r) -> (r as? FileOpResult.Failed)?.message == jp.miyavi.android.sumahoclaw.core.data.UPLOAD_TOO_LARGE }.map { it.first.name }
                    val done = results.count { it == FileOpResult.Done }
                    _events.tryEmit(FilesEvent.Uploaded(done, results.size - done - tooLarge.size, tooLarge, cancelled))
                }
            }
        }
    }

    /** アップロードを止める（送り終えたファイルはそのまま。送っている途中の 1 件は置かない）。 */
    fun cancelUpload() {
        uploadJob?.cancel()
    }

    private var uploadJob: Job? = null

    fun startEditing() = opened.startEditing()
    fun toggleCode() = opened.toggleCode()
    fun openSearch() = opened.openSearch()
    fun closeSearch() = opened.closeSearch()
    fun setSearchQuery(query: String) = opened.setSearchQuery(query)
    fun moveMatch(step: Int) = opened.moveMatch(step)

    private fun childPath(parent: String, name: String) = if (parent.isEmpty()) name else "$parent/$name"

    /** ダウンロード（FR-013）。`path` を渡さなければ開いているファイル。進み具合はアプリ全体（上部と通知）に出る。 */
    fun download(path: String? = null) {
        val target = path ?: _state.value.opened?.path ?: return
        downloader.start(_state.value.root, target)
    }

    private companion object {
        const val KEY_EXPANDED = "files.expanded"
        const val KEY_OPENED = "files.opened"
        const val KEY_WORKSPACE = "files.workspace"
    }
}

/** 会話ごとに、最後に開いていたファイル・展開・ルートを覚えておく（spec 005 FR-042。マスター指定 2026-11-24）。 */
class FileViewMemory(private val prefs: android.content.SharedPreferences, private val key: String) {
    fun load(): Map<String, Any?> = buildMap {
        prefs.getString("$key|opened", null)?.let { put("files.opened", it) }
        prefs.getStringSet("$key|expanded", null)?.let { put("files.expanded", ArrayList(it)) }
        if (prefs.getBoolean("$key|workspace", false)) put("files.workspace", true)
    }

    fun save(name: String, value: Any?) {
        prefs.edit().apply {
            when (name) {
                "files.opened" -> if (value == null) remove("$key|opened") else putString("$key|opened", value as String)
                "files.expanded" -> putStringSet("$key|expanded", (value as? Collection<*>)?.map { it.toString() }?.toSet().orEmpty())
                "files.workspace" -> putBoolean("$key|workspace", value == true)
            }
        }.apply()
    }
}

package com.abyss.manager.ui.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abyss.manager.AppGraph
import com.abyss.manager.data.model.FolderItem
import com.abyss.manager.data.model.VideoFile
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.ui.common.apiResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SortKey(val label: String) { NAME("Name"), DATE("Date"), SIZE("Size") }

data class FilesUi(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: ApiException? = null,
    val path: List<FolderItem> = emptyList(),
    val folders: List<FolderItem> = emptyList(),
    val files: List<VideoFile> = emptyList(),
    val next: String? = null,
    val query: String = "",
    val sort: SortKey = SortKey.DATE,
    val ascending: Boolean = false,
    val grid: Boolean = false,
    val selected: Set<String> = emptySet(),
    val message: String? = null,
)

class FilesViewModel(private val graph: AppGraph) : ViewModel() {
    private val repo = graph.repository
    private val _ui = MutableStateFlow(FilesUi(grid = graph.settings.current.gridView))
    val ui: StateFlow<FilesUi> = _ui.asStateFlow()
    private var loadJob: Job? = null

    init {
        reload()
        viewModelScope.launch { graph.filesChanged.collect { reload(pull = true) } }
    }

    val currentFolderId: String? get() = _ui.value.path.lastOrNull()?.id

    fun reload(pull: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val s = _ui.value
            _ui.update {
                it.copy(
                    loading = !pull && it.files.isEmpty() && it.folders.isEmpty(),
                    refreshing = pull, error = null, next = null, selected = emptySet(),
                )
            }
            val folderId = s.path.lastOrNull()?.id
            val filesJob = async { apiResult { repo.resources(folderId, s.query.ifBlank { null }) } }
            val foldersJob = async { apiResult { repo.folders(folderId) } }
            val fr = filesJob.await()
            val fo = foldersJob.await()
            val page = fr.getOrNull()
            if (page == null) {
                _ui.update { it.copy(loading = false, refreshing = false, error = fr.exceptionOrNull() as? ApiException) }
                return@launch
            }
            var folders = (page.folders + (fo.getOrNull() ?: emptyList())).distinctBy { it.id }
            if (s.query.isNotBlank()) folders = folders.filter { it.name.contains(s.query, ignoreCase = true) }
            _ui.update {
                it.copy(
                    loading = false, refreshing = false,
                    files = page.files, folders = folders, next = page.nextPageToken,
                    message = if (fo.isFailure) "Folder list unavailable: ${(fo.exceptionOrNull() as? ApiException)?.userMessage}" else it.message,
                )
            }
        }
    }

    fun loadMore() {
        val s = _ui.value
        val token = s.next ?: return
        if (s.loadingMore || s.loading) return
        _ui.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            val r = apiResult { repo.resources(s.path.lastOrNull()?.id, s.query.ifBlank { null }, token) }
            _ui.update { cur ->
                val page = r.getOrNull()
                if (page == null) cur.copy(loadingMore = false, next = null, message = (r.exceptionOrNull() as? ApiException)?.userMessage)
                else cur.copy(
                    loadingMore = false,
                    files = (cur.files + page.files).distinctBy { it.id },
                    folders = (cur.folders + page.folders).distinctBy { it.id },
                    next = page.nextPageToken,
                )
            }
        }
    }

    fun search(q: String) {
        _ui.update { it.copy(query = q.trim()) }
        reload()
    }

    fun openFolder(f: FolderItem) {
        _ui.update { it.copy(path = it.path + f, query = "", files = emptyList(), folders = emptyList()) }
        reload()
    }

    fun goUp() = goTo(_ui.value.path.size - 2)

    /** index -1 = root. */
    fun goTo(index: Int) {
        _ui.update { it.copy(path = it.path.take(index + 1), query = "", files = emptyList(), folders = emptyList()) }
        reload()
    }

    fun setSort(key: SortKey) = _ui.update {
        if (it.sort == key) it.copy(ascending = !it.ascending) else it.copy(sort = key, ascending = key == SortKey.NAME)
    }

    fun toggleGrid() {
        val g = !_ui.value.grid
        _ui.update { it.copy(grid = g) }
        viewModelScope.launch { graph.settings.setGrid(g) }
    }

    fun toggleSelect(id: String) = _ui.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    fun clearSelection() = _ui.update { it.copy(selected = emptySet()) }
    fun consumeMessage() = _ui.update { it.copy(message = null) }

    private fun isFolder(id: String) = _ui.value.folders.any { it.id == id }

    private fun runBatch(ids: Collection<String>, verb: String, op: suspend (String, Boolean) -> Unit) {
        viewModelScope.launch {
            var ok = 0
            var failed = 0
            var last: String? = null
            for (id in ids) {
                apiResult { op(id, isFolder(id)) }
                    .onSuccess { ok++ }
                    .onFailure { failed++; last = (it as ApiException).userMessage }
            }
            _ui.update {
                it.copy(
                    selected = emptySet(),
                    message = if (failed == 0) "$verb $ok item${if (ok == 1) "" else "s"}" else "$verb $ok, failed $failed: $last",
                )
            }
            graph.filesChanged.tryEmit(Unit)
        }
    }

    fun delete(ids: Collection<String>) = runBatch(ids, "Deleted") { id, folder ->
        if (folder) repo.deleteFolder(id) else repo.deleteFile(id)
    }

    fun move(ids: Collection<String>, destination: String?) = runBatch(ids, "Moved") { id, folder ->
        if (folder) repo.moveFolder(id, destination) else repo.moveFile(id, destination)
    }

    fun rename(id: String, name: String) = runBatch(listOf(id), "Renamed") { i, folder ->
        if (folder) repo.renameFolder(i, name) else repo.renameFile(i, name)
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            apiResult { repo.createFolder(name, currentFolderId) }
                .onSuccess { _ui.update { s -> s.copy(message = "Folder created") } }
                .onFailure { e -> _ui.update { s -> s.copy(message = (e as ApiException).userMessage) } }
            graph.filesChanged.tryEmit(Unit)
        }
    }
}

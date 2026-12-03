package com.abyss.manager.ui.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.abyss.manager.AppGraph
import com.abyss.manager.data.model.FolderItem
import com.abyss.manager.data.model.VideoFile
import com.abyss.manager.data.model.sortKeyOf
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.ConfirmDialog
import com.abyss.manager.ui.common.EmptyState
import com.abyss.manager.ui.common.ErrorState
import com.abyss.manager.ui.common.FolderPickerDialog
import com.abyss.manager.ui.common.SkeletonList
import com.abyss.manager.ui.common.TextInputDialog
import com.abyss.manager.ui.common.apiResult
import com.abyss.manager.ui.common.formatBytes
import com.abyss.manager.ui.common.formatDate
import com.abyss.manager.ui.common.rememberVideoPicker
import com.abyss.manager.ui.common.summary
import com.abyss.manager.ui.common.vmFactory
import kotlinx.coroutines.launch

private sealed interface Entry {
    val id: String
    data class Dir(val f: FolderItem) : Entry { override val id: String get() = f.id }
    data class Vid(val f: VideoFile) : Entry { override val id: String get() = f.id }
}

private fun sortFiles(files: List<VideoFile>, key: SortKey, asc: Boolean): List<VideoFile> {
    val cmp: Comparator<VideoFile> = when (key) {
        SortKey.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        SortKey.DATE -> compareBy { sortKeyOf(it.createdAt) }
        SortKey.SIZE -> compareBy { it.size ?: 0L }
    }
    return files.sortedWith(if (asc) cmp else cmp.reversed())
}

private fun sortFolders(folders: List<FolderItem>, key: SortKey, asc: Boolean): List<FolderItem> {
    val cmp: Comparator<FolderItem> = when (key) {
        SortKey.DATE -> compareBy { sortKeyOf(it.createdAt) }
        else -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    return folders.sortedWith(if (asc || key == SortKey.SIZE) cmp else cmp.reversed())
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(graph: AppGraph, nav: NavController) {
    val vm: FilesViewModel = viewModel(factory = vmFactory { FilesViewModel(graph) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var search by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteTargets by remember { mutableStateOf<List<String>?>(null) }
    var moveTargets by remember { mutableStateOf<List<String>?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var infoFile by remember { mutableStateOf<VideoFile?>(null) }
    var sortMenu by remember { mutableStateOf(false) }

    val pick = rememberVideoPicker(graph) { r ->
        scope.launch { snackbar.showSnackbar(r.summary()) }
        if (r.added > 0) nav.navigate("uploads")
    }

    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    BackHandler(enabled = ui.selected.isNotEmpty() || ui.path.isNotEmpty()) {
        if (ui.selected.isNotEmpty()) vm.clearSelection() else vm.goUp()
    }

    val entries = remember(ui.files, ui.folders, ui.sort, ui.ascending) {
        sortFolders(ui.folders, ui.sort, ui.ascending).map { Entry.Dir(it) as Entry } +
            sortFiles(ui.files, ui.sort, ui.ascending).map { Entry.Vid(it) as Entry }
    }
    val selecting = ui.selected.isNotEmpty()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${ui.selected.size} selected") },
                    navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Clear selection") } },
                    actions = {
                        IconButton(onClick = { moveTargets = ui.selected.toList() }) { Icon(Icons.Filled.DriveFileMove, "Move") }
                        IconButton(onClick = { deleteTargets = ui.selected.toList() }) { Icon(Icons.Filled.Delete, "Delete") }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("Files") },
                    actions = {
                        IconButton(onClick = { showCreate = true }) { Icon(Icons.Filled.CreateNewFolder, "New folder") }
                        IconButton(onClick = vm::toggleGrid) {
                            Icon(if (ui.grid) Icons.Filled.ViewList else Icons.Filled.GridView, "Toggle view")
                        }
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.Sort, "Sort") }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                SortKey.values().forEach { k ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(k.label + if (ui.sort == k) (if (ui.ascending) "  ↑" else "  ↓") else "")
                                        },
                                        onClick = { vm.setSort(k); sortMenu = false },
                                        trailingIcon = { if (ui.sort == k) Icon(Icons.Filled.Check, null) },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = pick,
                icon = { Icon(Icons.Filled.Upload, null) },
                text = { Text("Upload") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                placeholder = { Text("Search files and folders") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = ""; vm.search("") }) { Icon(Icons.Filled.Close, "Clear") }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(search) }),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { vm.goTo(-1) }) { Text("Root") }
                ui.path.forEachIndexed { i, f ->
                    Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { vm.goTo(i) }) { Text(f.name, maxLines = 1) }
                }
            }

            val err = ui.error
            when {
                ui.loading -> SkeletonList(7)
                err != null -> ErrorState(err, onRetry = { vm.reload() }, onLogin = { nav.navigate(Routes.CONNECT) })
                else -> PullToRefreshBox(
                    isRefreshing = ui.refreshing,
                    onRefresh = { vm.reload(pull = true) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (entries.isEmpty()) {
                        EmptyState(
                            Icons.Filled.VideoLibrary,
                            if (ui.query.isNotBlank()) "No matches" else "Nothing here yet",
                            if (ui.query.isNotBlank()) "Try a different search." else "Upload a video or create a folder to get started.",
                            actionLabel = "Upload videos",
                            onAction = pick,
                        )
                    } else if (ui.grid) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(160.dp),
                            contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(entries, key = { it.id }) { e ->
                                EntryCard(
                                    entry = e,
                                    selected = e.id in ui.selected,
                                    onClick = {
                                        if (selecting) vm.toggleSelect(e.id) else open(e, vm, nav)
                                    },
                                    onLongClick = { vm.toggleSelect(e.id) },
                                    menu = {
                                        EntryMenu(e, nav, vm, { renameTarget = it }, { deleteTargets = it }, { moveTargets = it }, { infoFile = it })
                                    },
                                )
                            }
                            if (ui.next != null) {
                                item(span = { GridItemSpan(maxLineSpan) }) { LoadMore(ui.next!!, vm::loadMore) }
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 96.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(entries, key = { it.id }) { e ->
                                EntryRow(
                                    entry = e,
                                    selected = e.id in ui.selected,
                                    onClick = {
                                        if (selecting) vm.toggleSelect(e.id) else open(e, vm, nav)
                                    },
                                    onLongClick = { vm.toggleSelect(e.id) },
                                    menu = {
                                        EntryMenu(e, nav, vm, { renameTarget = it }, { deleteTargets = it }, { moveTargets = it }, { infoFile = it })
                                    },
                                )
                            }
                            if (ui.next != null) {
                                item { LoadMore(ui.next!!, vm::loadMore) }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { (id, name) ->
        TextInputDialog(
            title = "Rename",
            label = "Name",
            initial = name,
            confirmLabel = "Rename",
            onConfirm = { vm.rename(id, it); renameTarget = null },
            onDismiss = { renameTarget = null },
        )
    }
    deleteTargets?.let { ids ->
        ConfirmDialog(
            title = "Delete ${ids.size} item${if (ids.size == 1) "" else "s"}?",
            message = "This permanently deletes the selected item${if (ids.size == 1) "" else "s"} from Abyss.to. This cannot be undone.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(ids); deleteTargets = null },
            onDismiss = { deleteTargets = null },
        )
    }
    moveTargets?.let { ids ->
        FolderPickerDialog(
            repo = graph.repository,
            title = "Move to…",
            excludeIds = ids.toSet(),
            onPick = { vm.move(ids, it?.id); moveTargets = null },
            onDismiss = { moveTargets = null },
        )
    }
    if (showCreate) {
        TextInputDialog(
            title = "New folder",
            label = "Folder name",
            confirmLabel = "Create",
            onConfirm = { vm.createFolder(it); showCreate = false },
            onDismiss = { showCreate = false },
        )
    }
    infoFile?.let { FileInfoDialog(graph, it) { infoFile = null } }
}

private fun open(e: Entry, vm: FilesViewModel, nav: NavController) {
    when (e) {
        is Entry.Dir -> vm.openFolder(e.f)
        is Entry.Vid -> nav.navigate(Routes.player(e.f.id))
    }
}

@Composable
private fun LoadMore(token: String, onLoad: () -> Unit) {
    LaunchedEffect(token) { onLoad() }
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp))
    }
}

@Composable
private fun EntryMenu(
    e: Entry,
    nav: NavController,
    vm: FilesViewModel,
    onRename: (Pair<String, String>) -> Unit,
    onDelete: (List<String>) -> Unit,
    onMove: (List<String>) -> Unit,
    onInfo: (VideoFile) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            when (e) {
                is Entry.Dir -> DropdownMenuItem(text = { Text("Open") }, onClick = { open = false; vm.openFolder(e.f) })
                is Entry.Vid -> {
                    DropdownMenuItem(text = { Text("Play") }, onClick = { open = false; nav.navigate(Routes.player(e.f.id)) })
                    DropdownMenuItem(text = { Text("Details") }, onClick = { open = false; onInfo(e.f) })
                    DropdownMenuItem(text = { Text("Subtitles") }, onClick = { open = false; nav.navigate(Routes.subtitles(e.f.id)) })
                }
            }
            val name = when (e) { is Entry.Dir -> e.f.name; is Entry.Vid -> e.f.name }
            DropdownMenuItem(text = { Text("Rename") }, onClick = { open = false; onRename(e.id to name) })
            DropdownMenuItem(text = { Text("Move") }, onClick = { open = false; onMove(listOf(e.id)) })
            DropdownMenuItem(text = { Text("Delete") }, onClick = { open = false; onDelete(listOf(e.id)) })
        }
    }
}

@Composable
private fun Thumb(entry: Entry, modifier: Modifier) {
    val thumb = (entry as? Entry.Vid)?.f?.thumbnail
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (thumb != null) {
            AsyncImage(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(
                if (entry is Entry.Dir) Icons.Filled.Folder else Icons.Filled.VideoLibrary,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun subtitleOf(e: Entry): String = when (e) {
    is Entry.Dir -> "Folder"
    is Entry.Vid -> listOfNotNull(
        formatBytes(e.f.size).takeIf { e.f.size != null },
        e.f.status,
        e.f.resolutions.takeIf { it.isNotEmpty() }?.joinToString("/"),
        e.f.createdAt?.let { formatDate(it) },
    ).joinToString(" · ")
}

private fun titleOf(e: Entry): String = when (e) {
    is Entry.Dir -> e.f.name
    is Entry.Vid -> e.f.name
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: Entry,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menu: @Composable () -> Unit,
) {
    ListItem(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = ListItemDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        ),
        leadingContent = { Thumb(entry, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))) },
        headlineContent = { Text(titleOf(entry), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(subtitleOf(entry), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = { menu() },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryCard(
    entry: Entry,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menu: @Composable () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = Modifier
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(20.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Thumb(entry, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(titleOf(entry), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitleOf(entry), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            menu()
        }
    }
}

/** Shows the real GET /v1/files/{id} response (refreshed from the server on open). */
@Composable
private fun FileInfoDialog(graph: AppGraph, file: VideoFile, onDismiss: () -> Unit) {
    var raw by remember { mutableStateOf(file.raw) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(file.id) {
        apiResult { graph.repository.fileInfo(file.id) }
            .onSuccess { raw = it }
            .onFailure { error = (it as com.abyss.manager.data.network.ApiException).userMessage }
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(raw.entrySet().filter { it.value.isJsonPrimitive }.toList(), key = { it.key }) { (k, v) ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(v.asString, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

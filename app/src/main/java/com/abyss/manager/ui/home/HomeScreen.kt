package com.abyss.manager.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.abyss.manager.AppGraph
import com.abyss.manager.data.local.UploadState
import com.abyss.manager.data.model.AboutInfo
import com.abyss.manager.data.model.VideoFile
import com.abyss.manager.data.model.sortKeyOf
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.ErrorState
import com.abyss.manager.ui.common.SkeletonList
import com.abyss.manager.ui.common.apiResult
import com.abyss.manager.ui.common.formatBytes
import com.abyss.manager.ui.common.formatDate
import com.abyss.manager.ui.common.formatSpeed
import com.abyss.manager.ui.common.rememberVideoPicker
import com.abyss.manager.ui.common.summary
import com.abyss.manager.ui.common.vmFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUi(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val about: AboutInfo? = null,
    val recent: List<VideoFile> = emptyList(),
    val error: ApiException? = null,
)

class HomeViewModel(private val graph: AppGraph) : ViewModel() {
    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()

    init {
        load()
        viewModelScope.launch { graph.filesChanged.collect { load(silent = true) } }
    }

    fun load(silent: Boolean = false) {
        viewModelScope.launch {
            _ui.update { it.copy(loading = !silent && it.about == null, refreshing = silent, error = null) }
            val aboutJob = async { apiResult { graph.repository.about(forceRefresh = true) } }
            val recentJob = async { apiResult { graph.repository.resources(maxResults = 30) } }
            val about = aboutJob.await()
            val recent = recentJob.await()
            _ui.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    about = about.getOrNull() ?: it.about,
                    recent = recent.getOrNull()?.files
                        ?.sortedByDescending { f -> sortKeyOf(f.createdAt) }?.take(8) ?: it.recent,
                    error = (about.exceptionOrNull() ?: recent.exceptionOrNull()) as? ApiException,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(graph: AppGraph, nav: NavController) {
    val vm: HomeViewModel = viewModel(factory = vmFactory { HomeViewModel(graph) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val uploads by graph.uploadStore.items.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pick = rememberVideoPicker(graph) { result ->
        scope.launch { snackbar.showSnackbar(result.summary()) }
        if (result.added > 0) nav.navigate("uploads")
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Abyss Manager") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val err = ui.error
            when {
                ui.loading -> SkeletonList(5)
                err != null && ui.about == null -> ErrorState(
                    err,
                    onRetry = { vm.load() },
                    onLogin = { nav.navigate(Routes.CONNECT) },
                )
                else -> PullToRefreshBox(isRefreshing = ui.refreshing, onRefresh = { vm.load(silent = true) }) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item { ui.about?.let { QuotaCards(it) } }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = pick, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.CloudUpload, null)
                                    Spacer(Modifier.size(8.dp))
                                    Text("Quick upload")
                                }
                                OutlinedButton(onClick = { nav.navigate("remote") }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.CloudDownload, null)
                                    Spacer(Modifier.size(8.dp))
                                    Text("Google Drive")
                                }
                            }
                        }
                        item { UploadActivity(uploads.take(4), onOpen = { nav.navigate("uploads") }) }
                        item {
                            Text("Recent videos", style = MaterialTheme.typography.titleMedium)
                        }
                        if (ui.recent.isEmpty()) {
                            item {
                                Text(
                                    "No videos yet. Upload one or import from Google Drive.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            items(ui.recent, key = { it.id }) { f -> RecentRow(f) { nav.navigate(Routes.player(f.id)) } }
                        }
                        val done = uploads.filter { it.state == UploadState.DONE }.take(3)
                        if (done.isNotEmpty()) {
                            item { Text("Recent files uploaded from this phone", style = MaterialTheme.typography.titleMedium) }
                            items(done, key = { it.id }) { u ->
                                ListItem(
                                    headlineContent = { Text(u.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text("${formatBytes(u.size)} · ${u.slug ?: ""}") },
                                    leadingContent = { Icon(Icons.Filled.Movie, null) },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaCards(a: AboutInfo) {
  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(28.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Storage", style = MaterialTheme.typography.titleMedium)
            val used = a.storageActual
            val limit = a.storageLimit
            Text(
                "${formatBytes(used)} of ${formatBytes(limit)} used",
                style = MaterialTheme.typography.headlineSmall,
            )
            if (used != null && limit != null && limit > 0) {
                LinearProgressIndicator(
                    progress = { (used.toFloat() / limit).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                )
                Text("Remaining: ${formatBytes((limit - used).coerceAtLeast(0))}")
            }
            a.storageUsage?.let { Text("Reported usage value: $it", style = MaterialTheme.typography.labelMedium) }
        }
    }
    Card(shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Daily upload quota", style = MaterialTheme.typography.titleMedium)
            Text(
                "${formatBytes(a.dailyUsed)} of ${formatBytes(a.dailyQuota)} used",
                style = MaterialTheme.typography.titleLarge,
            )
            val used = a.dailyUsed
            val quota = a.dailyQuota
            if (used != null && quota != null && quota > 0) {
                LinearProgressIndicator(
                    progress = { (used.toFloat() / quota).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                )
            }
            Text("Remaining today: ${formatBytes(a.dailyRemaining)}")
            Text("Max file size: ${formatBytes(a.maxUploadSize)}")
        }
    }
  }
}

@Composable
private fun UploadActivity(items: List<com.abyss.manager.data.local.UploadItem>, onOpen: () -> Unit) {
    Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Upload activity", style = MaterialTheme.typography.titleMedium)
            if (items.isEmpty()) {
                Text("No uploads yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items.forEach { u ->
                Column {
                    Text(u.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    when (u.state) {
                        UploadState.UPLOADING -> {
                            val p = if (u.size > 0) (u.uploaded.toFloat() / u.size).coerceIn(0f, 1f) else 0f
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                            Text("${(p * 100).toInt()}% · ${formatSpeed(u.speedBps)}", style = MaterialTheme.typography.labelSmall)
                        }
                        else -> Text(u.state.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentRow(f: VideoFile, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("${formatBytes(f.size)} · ${formatDate(f.createdAt)}") },
        leadingContent = {
            if (f.thumbnail != null) {
                AsyncImage(
                    model = f.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.VideoLibrary, null) }
            }
        },
        trailingContent = { f.status?.let { Text(it, style = MaterialTheme.typography.labelSmall) } },
    )
}

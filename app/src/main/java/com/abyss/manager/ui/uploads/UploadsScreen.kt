package com.abyss.manager.ui.uploads

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.abyss.manager.AppGraph
import com.abyss.manager.data.local.UploadItem
import com.abyss.manager.data.local.UploadState
import com.abyss.manager.ui.common.EmptyState
import com.abyss.manager.ui.common.formatBytes
import com.abyss.manager.ui.common.formatEta
import com.abyss.manager.ui.common.formatSpeed
import com.abyss.manager.ui.common.rememberVideoPicker
import com.abyss.manager.ui.common.summary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadsScreen(graph: AppGraph, nav: NavController) {
    val items by graph.uploadStore.items.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val manager = graph.uploadManager
    val context = LocalContext.current
    val pick = rememberVideoPicker(graph) { r -> scope.launch { snackbar.showSnackbar(r.summary()) } }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Uploads") },
                actions = {
                    IconButton(onClick = manager::clearFinished) { Icon(Icons.Filled.DeleteSweep, "Clear finished") }
                    IconButton(onClick = pick) { Icon(Icons.Filled.Add, "Add videos") }
                },
            )
        },
    ) { padding ->
        if (items.isEmpty()) {
            EmptyState(
                Icons.Filled.CloudUpload,
                "No uploads yet",
                "Pick one or more videos. Uploads continue in the background.",
                modifier = Modifier.padding(padding),
                actionLabel = "Select videos",
                onAction = pick,
            )
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items, key = { it.id }) { u ->
                    UploadCard(
                        u,
                        onCancel = { manager.cancel(u.id) },
                        onRetry = { manager.retry(u.id) },
                        onRemove = { manager.remove(u.id) },
                        onCopy = {
                            u.slug?.let { slug ->
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Abyss file ID", slug))
                                scope.launch { snackbar.showSnackbar("File ID copied") }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadCard(
    u: UploadItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onCopy: () -> Unit,
) {
    Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(u.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when (u.state) {
                UploadState.UPLOADING -> {
                    val p = if (u.size > 0) (u.uploaded.toFloat() / u.size).coerceIn(0f, 1f) else 0f
                    if (u.size > 0) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "${(p * 100).toInt()}%  ·  ${formatBytes(u.uploaded)} / ${formatBytes(u.size)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "${formatSpeed(u.speedBps)}  ·  ETA ${formatEta(u.etaSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                UploadState.QUEUED -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Waiting for network or a free slot · ${formatBytes(u.size)}", style = MaterialTheme.typography.bodySmall)
                }
                UploadState.DONE -> Text(
                    "Uploaded · ${formatBytes(u.size)}" + (u.slug?.let { " · ID $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                UploadState.FAILED -> Text(
                    "Failed: ${u.error ?: "Unknown error"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                UploadState.CANCELED -> Text("Canceled", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (u.state) {
                    UploadState.UPLOADING, UploadState.QUEUED -> TextButton(onClick = onCancel) { Text("Cancel") }
                    UploadState.FAILED, UploadState.CANCELED -> {
                        TextButton(onClick = onRetry) { Text("Retry") }
                        TextButton(onClick = onRemove) { Text("Remove") }
                    }
                    UploadState.DONE -> {
                        if (u.slug != null) TextButton(onClick = onCopy) { Text("Copy ID") }
                        TextButton(onClick = onRemove) { Text("Remove") }
                    }
                }
            }
        }
    }
}

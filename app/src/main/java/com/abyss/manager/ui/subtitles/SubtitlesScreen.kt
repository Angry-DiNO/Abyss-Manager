package com.abyss.manager.ui.subtitles

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.abyss.manager.AppGraph
import com.abyss.manager.data.model.SubtitleItem
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.ConfirmDialog
import com.abyss.manager.ui.common.EmptyState
import com.abyss.manager.ui.common.ErrorState
import com.abyss.manager.ui.common.LoadingBox
import com.abyss.manager.ui.common.apiResult
import kotlinx.coroutines.launch

private val SUGGESTED = listOf(
    "English", "Spanish", "French", "German", "Portuguese", "Hindi", "Arabic",
    "Russian", "Japanese", "Korean", "Chinese", "Indonesian", "Turkish", "Italian",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitlesScreen(graph: AppGraph, nav: NavController, fileId: String) {
    val repo = graph.repository
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<ApiException?>(null) }
    var items by remember { mutableStateOf(listOf<SubtitleItem>()) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var pendingName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SubtitleItem?>(null) }
    var uploading by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            apiResult { repo.subtitles(fileId) }
                .onSuccess { items = it }
                .onFailure { error = it as ApiException }
            loading = false
        }
    }
    LaunchedEffect(fileId) { refresh() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var name = uri.lastPathSegment ?: "subtitle.srt"
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (i >= 0) name = c.getString(i) ?: name
                    }
                }
            } catch (e: Exception) {
                // keep fallback name
            }
            pendingName = name
            pendingUri = uri
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Subtitles") },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { refresh() }) { Icon(Icons.Filled.Refresh, "Refresh") }
                    IconButton(onClick = { picker.launch(arrayOf("application/x-subrip", "text/*", "application/octet-stream")) }, enabled = !uploading) {
                        Icon(Icons.Filled.Add, "Upload SRT")
                    }
                },
            )
        },
        modifier = Modifier.navigationBarsPadding(),
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val err = error
            when {
                loading -> LoadingBox()
                err != null -> ErrorState(err, onRetry = { refresh() }, onLogin = { nav.navigate(Routes.CONNECT) })
                items.isEmpty() -> EmptyState(
                    Icons.Filled.Subtitles, "No subtitles", "Upload an SRT file to add subtitles to this video.",
                    actionLabel = "Upload SRT",
                    onAction = { picker.launch(arrayOf("application/x-subrip", "text/*", "application/octet-stream")) },
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(items, key = { it.id }) { s ->
                        ListItem(
                            headlineContent = { Text(s.language ?: "Unknown language") },
                            supportingContent = { Text(s.filename ?: s.id) },
                            leadingContent = { Icon(Icons.Filled.Subtitles, null) },
                            trailingContent = {
                                IconButton(onClick = { deleteTarget = s }) { Icon(Icons.Filled.Delete, "Delete") }
                            },
                        )
                    }
                }
            }
        }
    }

    pendingUri?.let { uri ->
        var language by remember(uri) { mutableStateOf("English") }
        AlertDialog(
            onDismissRequest = { pendingUri = null },
            title = { Text("Upload subtitle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(pendingName, style = MaterialTheme.typography.bodyMedium)
                    if (!pendingName.endsWith(".srt", ignoreCase = true)) {
                        Text("This file is not named .srt. Only SRT subtitles are supported.", color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(
                        value = language, onValueChange = { language = it },
                        label = { Text("Language") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SUGGESTED.forEach { l -> AssistChip(onClick = { language = l }, label = { Text(l) }) }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = language.isNotBlank(),
                    onClick = {
                        val u = uri
                        val lang = language.trim()
                        val fname = pendingName
                        pendingUri = null
                        scope.launch {
                            uploading = true
                            apiResult { repo.uploadSubtitle(fileId, u, lang, fname) }
                                .onSuccess { snackbar.showSnackbar("Subtitle uploaded") }
                                .onFailure { snackbar.showSnackbar((it as ApiException).userMessage) }
                            uploading = false
                            refresh()
                        }
                    },
                ) { Text("Upload") }
            },
            dismissButton = { TextButton(onClick = { pendingUri = null }) { Text("Cancel") } },
        )
    }

    deleteTarget?.let { s ->
        ConfirmDialog(
            title = "Delete subtitle?",
            message = "${s.language ?: "This subtitle"} (${s.filename ?: s.id}) will be permanently removed.",
            confirmLabel = "Delete",
            onConfirm = {
                deleteTarget = null
                scope.launch {
                    apiResult { repo.deleteSubtitle(s.id) }
                        .onSuccess { snackbar.showSnackbar("Subtitle deleted") }
                        .onFailure { snackbar.showSnackbar((it as ApiException).userMessage) }
                    refresh()
                }
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

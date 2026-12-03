package com.abyss.manager.ui.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.abyss.manager.AppGraph
import com.abyss.manager.upload.EnqueueResult
import kotlinx.coroutines.launch

/** Android Storage Access Framework multi-picker for video files. Returns a launcher function. */
@Composable
fun rememberVideoPicker(graph: AppGraph, onResult: (EnqueueResult) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch { onResult(graph.uploadManager.enqueue(uris)) }
        }
    }
    return { launcher.launch(arrayOf("video/*", "application/x-matroska", "application/octet-stream")) }
}

fun EnqueueResult.summary(): String {
    if (error != null) return error.userMessage
    val parts = mutableListOf<String>()
    if (added > 0) parts.add("$added upload${if (added == 1) "" else "s"} queued")
    if (duplicates.isNotEmpty()) parts.add("${duplicates.size} duplicate skipped")
    if (rejected.isNotEmpty()) parts.add(rejected.first() + if (rejected.size > 1) " (+${rejected.size - 1} more)" else "")
    return parts.joinToString(" · ").ifEmpty { "Nothing to upload" }
}

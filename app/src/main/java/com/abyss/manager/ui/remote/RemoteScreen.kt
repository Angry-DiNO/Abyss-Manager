package com.abyss.manager.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.abyss.manager.AppGraph
import com.abyss.manager.data.AbyssRepository
import com.abyss.manager.data.model.FolderItem
import com.abyss.manager.data.model.ImportPhase
import com.abyss.manager.data.model.RemoteImportInfo
import com.abyss.manager.data.model.phaseOf
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.data.network.ErrorKind
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.FolderPickerDialog
import com.abyss.manager.ui.common.apiResult
import com.abyss.manager.ui.common.formatBytes
import com.abyss.manager.ui.common.formatDate
import com.abyss.manager.ui.common.vmFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RemoteUi(
    val input: String = "",
    val inputError: String? = null,
    val folder: FolderItem? = null,
    val busy: Boolean = false,
    val info: RemoteImportInfo? = null,
    val phase: ImportPhase? = null,
    val error: ApiException? = null,
)

class RemoteViewModel(private val graph: AppGraph) : ViewModel() {
    private val repo = graph.repository
    private val _ui = MutableStateFlow(RemoteUi())
    val ui: StateFlow<RemoteUi> = _ui.asStateFlow()
    private var job: Job? = null

    fun setInput(v: String) = _ui.update { it.copy(input = v, inputError = null) }
    fun setFolder(f: FolderItem?) = _ui.update { it.copy(folder = f) }

    fun start() {
        val raw = _ui.value.input
        if (AbyssRepository.extractDriveId(raw) == null) {
            _ui.update { it.copy(inputError = "Enter a Google Drive file ID or a file URL (…/file/d/<id>/…).") }
            return
        }
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null, phase = null) }
            val folder = _ui.value.folder
            val r = apiResult { repo.importFromDrive(raw, folder?.id) }
            val info = r.getOrNull()
            if (info == null) {
                _ui.update { it.copy(busy = false, error = r.exceptionOrNull() as? ApiException, phase = ImportPhase.FAILED) }
                return@launch
            }
            publish(info)
            poll(info.id)
        }
    }

    private fun publish(info: RemoteImportInfo) {
        val phase = phaseOf(info.status)
        _ui.update { it.copy(info = info, phase = phase, busy = phase == ImportPhase.WAITING || phase == ImportPhase.PROCESSING) }
        if (phase == ImportPhase.SUCCESS) graph.filesChanged.tryEmit(Unit)
    }

    private suspend fun poll(id: String) {
        var notFound = 0
        var rounds = 0
        while (rounds < 150) { // ~10 minutes at 4 s
            val phase = _ui.value.phase
            if (phase != ImportPhase.WAITING && phase != ImportPhase.PROCESSING) return
            delay(4000)
            rounds++
            val r = apiResult { repo.importStatus(id) }
            val next = r.getOrNull()
            if (next != null) {
                val old = _ui.value.info
                publish(next.copy(name = next.name ?: old?.name, size = next.size ?: old?.size, createdAt = next.createdAt ?: old?.createdAt))
            } else {
                val e = r.exceptionOrNull() as? ApiException
                if (e?.kind == ErrorKind.NOT_FOUND && ++notFound <= 3) continue
                _ui.update { it.copy(busy = false, error = e) }
                return
            }
        }
        _ui.update { it.copy(busy = false) }
    }

    fun stopWatching() {
        job?.cancel()
        _ui.update { it.copy(busy = false) }
    }

    fun reset() {
        job?.cancel()
        _ui.update { RemoteUi(folder = it.folder) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(graph: AppGraph, nav: NavController) {
    val vm: RemoteViewModel = viewModel(factory = vmFactory { RemoteViewModel(graph) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    var picker by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Google Drive import") }) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Abyss.to pulls the video straight from Google Drive. Nothing is downloaded to your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = ui.input,
                onValueChange = vm::setInput,
                label = { Text("Drive file URL or ID") },
                isError = ui.inputError != null,
                supportingText = { ui.inputError?.let { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
                enabled = !ui.busy,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker = true }, enabled = !ui.busy) {
                    Icon(Icons.Filled.Folder, null)
                    Text("  " + (ui.folder?.name ?: "Root folder"))
                }
                if (ui.folder != null) TextButton(onClick = { vm.setFolder(null) }, enabled = !ui.busy) { Text("Use root") }
            }
            if (ui.folder != null) {
                Text(
                    "Folder import uses POST /v1/remote/drive/{id}/folder. Its request body is not confirmed by the supplied documentation, so if it is rejected, import into the root and move the file afterwards.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = vm::start, enabled = !ui.busy && ui.input.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.CloudDownload, null)
                Text("  Start import")
            }

            if (ui.phase != null || ui.error != null) StatusCard(ui, vm, nav)
        }
    }

    if (picker) {
        FolderPickerDialog(
            repo = graph.repository,
            title = "Import destination",
            onPick = { vm.setFolder(it); picker = false },
            onDismiss = { picker = false },
        )
    }
}

@Composable
private fun StatusCard(ui: RemoteUi, vm: RemoteViewModel, nav: NavController) {
    val failed = ui.phase == ImportPhase.FAILED
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (failed) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ImportPhase.WAITING to "Waiting",
                    ImportPhase.PROCESSING to "Processing",
                    ImportPhase.SUCCESS to "Done",
                ).forEach { (p, label) ->
                    FilterChip(selected = ui.phase == p, onClick = {}, label = { Text(label) }, enabled = false)
                }
                if (failed) FilterChip(selected = true, onClick = {}, label = { Text("Failed") }, enabled = false)
            }
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.info?.let { i ->
                Text(i.name ?: i.id, style = MaterialTheme.typography.titleMedium)
                Text("ID: ${i.id}")
                if (i.size != null) Text("Size: ${formatBytes(i.size)}")
                i.status?.let { Text("Status: $it") }
                i.createdAt?.let { Text("Created: ${formatDate(it)}") }
            }
            ui.error?.let { e ->
                Text(
                    e.userMessage + (e.detail?.let { "\n($it)" } ?: ""),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.busy) TextButton(onClick = vm::stopWatching) { Text("Stop watching") }
                if (ui.phase == ImportPhase.SUCCESS) {
                    Button(onClick = { nav.navigate("files") }) { Text("Open files") }
                    ui.info?.let { i -> OutlinedButton(onClick = { nav.navigate(Routes.player(i.id)) }) { Text("Play") } }
                }
                if (!ui.busy && (failed || ui.error != null)) {
                    Button(onClick = vm::start) { Text("Retry") }
                }
                if (!ui.busy) TextButton(onClick = vm::reset) { Text("Clear") }
            }
        }
    }
}

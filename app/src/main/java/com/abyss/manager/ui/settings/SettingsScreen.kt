package com.abyss.manager.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.imageLoader
import com.abyss.manager.AppGraph
import com.abyss.manager.data.local.AuthMode
import com.abyss.manager.data.local.ThemeMode
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.ConfirmDialog
import com.abyss.manager.ui.common.FolderPickerDialog
import com.abyss.manager.ui.common.TextInputDialog
import kotlinx.coroutines.launch

private enum class Edit { API, UPLOAD, PLAYBACK }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(graph: AppGraph, nav: NavController) {
    val s by graph.settings.flow.collectAsStateWithLifecycle(initialValue = graph.settings.current)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var edit by remember { mutableStateOf<Edit?>(null) }
    var pickFolder by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmHistory by remember { mutableStateOf(false) }

    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
    }

    fun toast(msg: String) = scope.launch { snackbar.showSnackbar(msg) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("Settings") }) },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item { Header("Account") }
            item {
                ListItem(
                    headlineContent = { Text(if (s.authMode == AuthMode.API_KEY) "Signed in with API key" else "Signed in via backend") },
                    supportingContent = {
                        Text(
                            if (!graph.repository.isAuthenticated()) "Not connected"
                            else if (s.authMode == AuthMode.PROXY_JWT) graph.repository.accountEmail ?: "Session active"
                            else "Key stored encrypted on this device"
                        )
                    },
                    modifier = Modifier.clickable { nav.navigate(Routes.CONNECT) },
                )
            }
            item { HorizontalDivider() }

            item { Header("API connection") }
            item {
                ListItem(
                    headlineContent = { Text("API base URL") },
                    supportingContent = { Text(s.apiBase) },
                    modifier = Modifier.clickable { edit = Edit.API },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Upload base URL") },
                    supportingContent = { Text(s.uploadBase) },
                    modifier = Modifier.clickable { edit = Edit.UPLOAD },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Playback URL template") },
                    supportingContent = {
                        Text(s.playbackTemplate.ifBlank { "Not set. Needed only if the API does not return a stream URL. Use {id} as placeholder." })
                    },
                    modifier = Modifier.clickable { edit = Edit.PLAYBACK },
                )
            }
            item { HorizontalDivider() }

            item { Header("Appearance") }
            item {
                ListItem(
                    headlineContent = { Text("Theme") },
                    supportingContent = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.values().forEach { m ->
                                FilterChip(
                                    selected = s.themeMode == m,
                                    onClick = { scope.launch { graph.settings.setTheme(m) } },
                                    label = { Text(m.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                )
                            }
                        }
                    },
                )
            }
            item {
                val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ListItem(
                    headlineContent = { Text("Dynamic color") },
                    supportingContent = { Text(if (supported) "Use colors from your wallpaper (Material You)" else "Requires Android 12 or newer") },
                    trailingContent = {
                        Switch(
                            checked = s.dynamicColor && supported,
                            onCheckedChange = { scope.launch { graph.settings.setDynamicColor(it) } },
                            enabled = supported,
                        )
                    },
                )
            }
            item { HorizontalDivider() }

            item { Header("Uploads") }
            item {
                ListItem(
                    headlineContent = { Text("Default upload destination") },
                    supportingContent = {
                        Text(
                            (s.defaultFolderName ?: "Root") +
                                "  ·  files are moved here after a successful upload"
                        )
                    },
                    modifier = Modifier.clickable { pickFolder = true },
                )
            }
            item { HorizontalDivider() }

            item { Header("Cache & data") }
            item {
                ListItem(
                    headlineContent = { Text("Clear image cache") },
                    supportingContent = { Text("Thumbnails are downloaded again when needed") },
                    modifier = Modifier.clickable {
                        context.imageLoader.memoryCache?.clear()
                        context.imageLoader.diskCache?.clear()
                        graph.repository.invalidateAbout()
                        toast("Image cache cleared")
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Clear resume positions") },
                    supportingContent = { Text("Forget where you stopped watching") },
                    modifier = Modifier.clickable {
                        graph.playbackStore.clear()
                        toast("Resume positions cleared")
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Clear upload history") },
                    supportingContent = { Text("Removes finished and failed entries from the list") },
                    modifier = Modifier.clickable { confirmHistory = true },
                )
            }
            item { HorizontalDivider() }

            item { Header("About") }
            item {
                ListItem(
                    headlineContent = { Text("Abyss Manager") },
                    supportingContent = { Text("Version $version · Unofficial client for the Abyss.to API") },
                )
            }
            item { HorizontalDivider() }
            item {
                ListItem(
                    headlineContent = { Text("Log out", color = MaterialTheme.colorScheme.error) },
                    supportingContent = { Text("Removes your stored credentials from this device") },
                    modifier = Modifier.clickable { confirmLogout = true },
                )
            }
        }
    }

    when (edit) {
        Edit.API -> TextInputDialog("API base URL", "URL", s.apiBase, "Save",
            onConfirm = { scope.launch { graph.settings.setApiBase(it) }; edit = null }, onDismiss = { edit = null })
        Edit.UPLOAD -> TextInputDialog("Upload base URL", "URL", s.uploadBase, "Save",
            onConfirm = { scope.launch { graph.settings.setUploadBase(it) }; edit = null }, onDismiss = { edit = null })
        Edit.PLAYBACK -> TextInputDialog("Playback URL template", "e.g. https://host/path/{id}/master.m3u8", s.playbackTemplate, "Save",
            onConfirm = { scope.launch { graph.settings.setPlaybackTemplate(it) }; edit = null }, onDismiss = { edit = null })
        null -> {}
    }
    if (pickFolder) {
        FolderPickerDialog(
            repo = graph.repository,
            title = "Default upload destination",
            onPick = { f ->
                scope.launch { graph.settings.setDefaultFolder(f?.id, f?.name) }
                pickFolder = false
            },
            onDismiss = { pickFolder = false },
        )
    }
    if (confirmHistory) {
        ConfirmDialog("Clear upload history?", "Active uploads are kept.", "Clear",
            onConfirm = { graph.uploadStore.clearFinished(); confirmHistory = false },
            onDismiss = { confirmHistory = false })
    }
    if (confirmLogout) {
        ConfirmDialog("Log out?", "Your API key or session token is deleted from this device.", "Log out",
            onConfirm = {
                graph.repository.logout()
                confirmLogout = false
                nav.navigate(Routes.CONNECT) {
                    popUpTo(nav.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            },
            onDismiss = { confirmLogout = false })
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

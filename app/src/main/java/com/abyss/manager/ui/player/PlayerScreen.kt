package com.abyss.manager.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import com.abyss.manager.AppGraph
import com.abyss.manager.data.model.SubtitleItem
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.EmptyState
import com.abyss.manager.ui.common.apiResult
import com.abyss.manager.util.str
import com.google.gson.JsonObject
import kotlinx.coroutines.delay

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private data class TrackOption(val label: String, val override: TrackSelectionOverride)

private data class Prepared(val url: String?, val title: String, val subs: List<SubtitleItem>, val error: ApiException?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(graph: AppGraph, nav: NavController, id: String) {
    val context = LocalContext.current
    val repo = graph.repository

    var prepared by remember { mutableStateOf<Prepared?>(null) }
    LaunchedEffect(id) {
        var raw: JsonObject? = null
        var err: ApiException? = null
        apiResult { repo.fileInfo(id) }
            .onSuccess { raw = it }
            .onFailure { err = it as ApiException }
        var subs = listOf<SubtitleItem>()
        apiResult { repo.subtitles(id) }.onSuccess { subs = it }
        val url = repo.resolvePlaybackUrl(raw, id)
        prepared = Prepared(url, raw?.str("name", "title", "filename") ?: id, subs, if (url == null) err else null)
    }

    val p = prepared
    if (p == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (p.url == null) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopAppBar(
                    title = { Text(p.title, maxLines = 1) },
                    navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                )
            },
            modifier = Modifier.navigationBarsPadding(),
        ) { padding ->
            EmptyState(
                icon = Icons.Filled.PlayCircle,
                title = "No playback URL available",
                message = p.error?.userMessage
                    ?: "The file details returned by the API contain no stream URL, and the supplied API documentation does not define one. " +
                    "Set a Playback URL template (with {id}) in Settings once you have the official playback/embed URL format.",
                modifier = Modifier.padding(padding),
                actionLabel = "Open settings",
                onAction = { nav.navigate("settings") },
            )
        }
        return
    }

    PlayerContent(graph, nav, id, p.url, p.title, p.subs)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerContent(
    graph: AppGraph,
    nav: NavController,
    id: String,
    url: String,
    title: String,
    subs: List<SubtitleItem>,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember { context.findActivity() }
    var fullscreen by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf(1f) }
    var speedMenu by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var dialog by remember { mutableStateOf<String?>(null) } // "quality" | "subs"

    val player = remember(url) {
        ExoPlayer.Builder(context).build().also { exo ->
            val subConfigs = subs.mapNotNull { s ->
                val u = s.url ?: return@mapNotNull null
                val mime = if (u.substringBefore('?').endsWith(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(u))
                    .setMimeType(mime)
                    .setLanguage(s.language)
                    .setLabel(s.language ?: s.filename)
                    .build()
            }
            exo.setMediaItem(MediaItem.Builder().setUri(url).setSubtitleConfigurations(subConfigs).build())
            val resume = graph.playbackStore.position(id)
            if (resume > 0) exo.seekTo(resume)
            exo.playWhenReady = true
            exo.prepare()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) graph.playbackStore.save(id, 0)
            }

            override fun onPlayerError(error: PlaybackException) {
                errorText = "Playback failed: ${error.errorCodeName}. The stream may be unavailable, still processing, or the URL may be wrong."
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }
        }
        player.addListener(listener)
        onDispose {
            graph.playbackStore.save(id, player.currentPosition)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            delay(5000)
            if (player.isPlaying) graph.playbackStore.save(id, player.currentPosition)
        }
    }

    DisposableEffect(fullscreen) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (fullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (fullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = fullscreen) { fullscreen = false }

    val playerView: @Composable (Modifier) -> Unit = { mod ->
        Box(mod.background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                        keepScreenOn = true
                        setShowSubtitleButton(true)
                        setFullscreenButtonClickListener { isFs -> fullscreen = isFs }
                    }
                },
                update = { it.player = player },
            )
            if (buffering && errorText == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            errorText?.let { msg ->
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(msg, color = Color.White)
                    Button(onClick = {
                        errorText = null
                        player.prepare()
                        player.play()
                    }) { Text("Retry") }
                }
            }
        }
    }

    if (fullscreen) {
        playerView(Modifier.fillMaxSize())
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        modifier = Modifier.navigationBarsPadding(),
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            playerView(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box {
                    AssistChip(onClick = { speedMenu = true }, label = { Text("Speed ${speed}x") })
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            DropdownMenuItem(text = { Text("${s}x") }, onClick = {
                                speed = s
                                player.setPlaybackSpeed(s)
                                speedMenu = false
                            })
                        }
                    }
                }
                AssistChip(onClick = { dialog = "quality" }, label = { Text("Quality") })
                AssistChip(onClick = { dialog = "subs" }, label = { Text("Subtitles") })
                AssistChip(onClick = { nav.navigate(Routes.subtitles(id)) }, label = { Text("Manage subtitles") })
                AssistChip(onClick = { fullscreen = true }, label = { Text("Fullscreen") })
            }
        }
    }

    when (dialog) {
        "quality" -> TrackDialog(
            title = "Video quality",
            options = videoOptions(tracks),
            autoLabel = "Auto",
            onAuto = {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
            },
            onPick = {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(it.override).build()
            },
            onDismiss = { dialog = null },
        )
        "subs" -> TrackDialog(
            title = "Subtitles",
            options = textOptions(tracks),
            autoLabel = "Off",
            onAuto = {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            },
            onPick = {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(it.override).build()
            },
            onDismiss = { dialog = null },
        )
    }
}

private fun videoOptions(tracks: Tracks): List<TrackOption> {
    val out = mutableListOf<TrackOption>()
    tracks.groups.forEach { g ->
        if (g.type != C.TRACK_TYPE_VIDEO) return@forEach
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val label = if (f.height > 0) "${f.height}p" + (if (f.bitrate > 0) " · ${f.bitrate / 1000} kbps" else "") else "Track ${out.size + 1}"
            out.add(TrackOption(label, TrackSelectionOverride(g.mediaTrackGroup, i)))
        }
    }
    return out.sortedByDescending { it.label.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
}

private fun textOptions(tracks: Tracks): List<TrackOption> {
    val out = mutableListOf<TrackOption>()
    tracks.groups.forEach { g ->
        if (g.type != C.TRACK_TYPE_TEXT) return@forEach
        for (i in 0 until g.length) {
            val f = g.getTrackFormat(i)
            out.add(TrackOption(f.label ?: f.language ?: "Subtitle ${out.size + 1}", TrackSelectionOverride(g.mediaTrackGroup, i)))
        }
    }
    return out
}

@Composable
private fun TrackDialog(
    title: String,
    options: List<TrackOption>,
    autoLabel: String,
    onAuto: () -> Unit,
    onPick: (TrackOption) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                item {
                    ListItem(
                        headlineContent = { Text(autoLabel) },
                        modifier = Modifier.clickable { onAuto(); onDismiss() },
                    )
                }
                items(options) { o ->
                    ListItem(
                        headlineContent = { Text(o.label) },
                        modifier = Modifier.clickable { onPick(o); onDismiss() },
                    )
                }
                if (options.isEmpty()) {
                    item { Text("No selectable tracks reported by this stream.", style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

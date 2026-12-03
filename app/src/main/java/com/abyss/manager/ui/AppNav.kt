package com.abyss.manager.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.net.Uri
import com.abyss.manager.AppGraph
import com.abyss.manager.ui.connect.ConnectScreen
import com.abyss.manager.ui.files.FilesScreen
import com.abyss.manager.ui.home.HomeScreen
import com.abyss.manager.ui.player.PlayerScreen
import com.abyss.manager.ui.remote.RemoteScreen
import com.abyss.manager.ui.settings.SettingsScreen
import com.abyss.manager.ui.subtitles.SubtitlesScreen
import com.abyss.manager.ui.uploads.UploadsScreen

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Filled.Home),
    Files("files", "Files", Icons.Filled.VideoLibrary),
    Remote("remote", "Remote", Icons.Filled.CloudDownload),
    Uploads("uploads", "Uploads", Icons.Filled.CloudUpload),
    Settings("settings", "Settings", Icons.Filled.Settings),
}

object Routes {
    const val CONNECT = "connect"
    const val PLAYER = "player/{id}"
    const val SUBTITLES = "subtitles/{id}"
    fun player(id: String) = "player/${Uri.encode(id)}"
    fun subtitles(id: String) = "subtitles/${Uri.encode(id)}"
}

@Composable
fun AppRoot(
    graph: AppGraph,
    sharedUris: List<Uri>,
    onSharedConsumed: () -> Unit,
) {
    val nav = rememberNavController()
    val start = remember { if (graph.repository.isAuthenticated()) Tab.Home.route else Routes.CONNECT }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = Tab.values().any { it.route == route }

    LaunchedEffect(Unit) {
        graph.sessionExpired.collect {
            nav.navigate(Routes.CONNECT) { launchSingleTop = true }
        }
    }

    LaunchedEffect(sharedUris) {
        if (sharedUris.isNotEmpty()) {
            if (graph.repository.isAuthenticated()) {
                graph.uploadManager.enqueue(sharedUris)
                nav.navigate(Tab.Uploads.route) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            } else {
                nav.navigate(Routes.CONNECT) { launchSingleTop = true }
            }
            onSharedConsumed()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            AnimatedVisibility(visible = showBar, enter = fadeIn(), exit = fadeOut()) {
                NavigationBar {
                    Tab.values().forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = start,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(160)) },
        ) {
            composable(Tab.Home.route) { HomeScreen(graph, nav) }
            composable(Tab.Files.route) { FilesScreen(graph, nav) }
            composable(Tab.Remote.route) { RemoteScreen(graph, nav) }
            composable(Tab.Uploads.route) { UploadsScreen(graph, nav) }
            composable(Tab.Settings.route) { SettingsScreen(graph, nav) }
            composable(Routes.CONNECT) { ConnectScreen(graph, nav) }
            composable(
                Routes.PLAYER,
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry -> PlayerScreen(graph, nav, entry.arguments?.getString("id").orEmpty()) }
            composable(
                Routes.SUBTITLES,
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry -> SubtitlesScreen(graph, nav, entry.arguments?.getString("id").orEmpty()) }
        }
    }
}

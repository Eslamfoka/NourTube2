package com.nourtube.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nourtube.app.core.ui.theme.NourTubeTheme
import com.nourtube.app.feature.browse.BrowseScreen
import com.nourtube.app.feature.downloads.DownloadsScreen
import com.nourtube.app.player.PlayerScreen
import com.nourtube.app.startup.StartupMessageDialog
import com.nourtube.app.vip.ui.VipPaywallScreen
import com.nourtube.app.vip.ui.VipSettingsScreen

private const val ROUTE_BROWSE = "browse"
private const val ROUTE_DOWNLOADS = "downloads"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_PAYWALL = "paywall"
private const val ROUTE_PLAYER = "player/{videoId}"

private fun playerRoute(videoId: String) = "player/$videoId"

@Composable
fun NourTubeApp() {
    NourTubeTheme {
        val navController = rememberNavController()
        Scaffold(
            bottomBar = { NourTubeBottomBar(navController) },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = ROUTE_BROWSE,
                modifier = Modifier.padding(padding),
            ) {
                composable(ROUTE_BROWSE) {
                    BrowseScreen(onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) })
                }
                composable(ROUTE_DOWNLOADS) {
                    DownloadsScreen(onUpgradeClick = { navController.navigate(ROUTE_PAYWALL) })
                }
                composable(ROUTE_SETTINGS) { VipSettingsScreen() }
                composable(ROUTE_PAYWALL) { VipPaywallScreen(onDone = { navController.popBackStack() }) }
                composable(
                    route = ROUTE_PLAYER,
                    arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    val videoId = backStackEntry.arguments?.getString("videoId")
                    val bridge: PlayerDownloadBridge = hiltViewModel()
                    val isDownloadingFullVideo by bridge.isDownloadingFullVideo.collectAsStateWithLifecycle()
                    PlayerScreen(
                        isDownloadingFullVideo = isDownloadingFullVideo,
                        onDownloadFullVideo = { videoId?.let { bridge.downloadFullVideo(it, it) } },
                        onUpgradeClick = { navController.navigate(ROUTE_PAYWALL) },
                    )
                }
            }
        }
        StartupMessageDialog()
    }
}

@Composable
private fun NourTubeBottomBar(navController: NavHostController) {
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    NavigationBar {
        NavigationBarItem(
            selected = currentRoute == ROUTE_BROWSE,
            onClick = { navigateToTab(ROUTE_BROWSE) },
            icon = { Icon(Icons.Filled.Home, contentDescription = "Browse") },
            label = { Text("Browse") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_DOWNLOADS,
            onClick = { navigateToTab(ROUTE_DOWNLOADS) },
            icon = { Icon(Icons.Filled.CloudDownload, contentDescription = "Downloads") },
            label = { Text("Downloads") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_SETTINGS,
            onClick = { navigateToTab(ROUTE_SETTINGS) },
            icon = { Icon(Icons.Filled.Star, contentDescription = "VIP") },
            label = { Text("VIP") },
        )
    }
}

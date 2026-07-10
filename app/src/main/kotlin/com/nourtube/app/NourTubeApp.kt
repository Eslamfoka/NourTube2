package com.nourtube.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.nourtube.app.core.ui.components.NourTubeTopBar
import com.nourtube.app.core.ui.theme.NourTubeTheme
import com.nourtube.app.feature.browse.BrowseScreen
import com.nourtube.app.feature.browse.ChannelScreen
import com.nourtube.app.feature.browse.MusicScreen
import com.nourtube.app.feature.browse.NotificationsScreen
import com.nourtube.app.feature.browse.SearchScreen
import com.nourtube.app.feature.browse.SubscriptionsScreen
import com.nourtube.app.feature.downloads.DownloadsScreen
import com.nourtube.app.feature.library.HistoryScreen
import com.nourtube.app.feature.library.LibraryScreen
import com.nourtube.app.feature.library.LikedScreen
import com.nourtube.app.feature.library.PlaylistDetailScreen
import com.nourtube.app.feature.library.PlaylistsScreen
import com.nourtube.app.feature.library.WatchLaterScreen
import com.nourtube.app.library.api.UserProfile
import com.nourtube.app.onboarding.OnboardingScreen
import com.nourtube.app.player.PlayerScreen
import com.nourtube.app.startup.StartupMessageDialog
import com.nourtube.app.vip.ui.VipPaywallScreen
import com.nourtube.app.vip.ui.VipSettingsScreen
import java.net.URLEncoder

private const val ROUTE_HOME = "home"
private const val ROUTE_MUSIC = "music"
private const val ROUTE_SUBSCRIPTIONS = "subscriptions"
private const val ROUTE_LIBRARY = "library"
private const val ROUTE_SEARCH = "search"
private const val ROUTE_NOTIFICATIONS = "notifications"
private const val ROUTE_DOWNLOADS = "downloads"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_PAYWALL = "paywall"
private const val ROUTE_PLAYER = "player/{videoId}"
private const val ROUTE_CHANNEL = "channel/{channelId}"
private const val ROUTE_HISTORY = "history"
private const val ROUTE_WATCH_LATER = "watchLater"
private const val ROUTE_LIKED = "liked"
private const val ROUTE_PLAYLISTS = "playlists"
private const val ROUTE_PLAYLIST_DETAIL = "playlist/{playlistId}"

/** The 4 bottom-nav tab routes; the app-level top bar is shown only while one of these is current. */
private val TAB_ROUTES = setOf(ROUTE_HOME, ROUTE_MUSIC, ROUTE_SUBSCRIPTIONS, ROUTE_LIBRARY)

private fun playerRoute(videoId: String) = "player/$videoId"

/** `channelId` is the canonical channel URL -- URL-encoded here per the plan's channel-id convention, decoded by `ChannelViewModel`. */
private fun channelRoute(channelId: String) = "channel/" + URLEncoder.encode(channelId, "UTF-8")

/** `playlistId` is a plain UUID string (see [com.nourtube.app.library.api.PlaylistsRepository.create]) -- no URL-encoding needed. */
private fun playlistRoute(playlistId: String) = "playlist/$playlistId"

@Composable
fun NourTubeApp() {
    NourTubeTheme {
        val appShellViewModel: AppShellViewModel = hiltViewModel()
        val profile by appShellViewModel.profile.collectAsStateWithLifecycle()
        val loaded by appShellViewModel.loaded.collectAsStateWithLifecycle()

        when {
            // DataStore's first read hasn't landed yet -- render nothing rather than guessing,
            // so onboarding never flashes for a returning, already-signed-in user.
            !loaded -> Unit
            profile == null -> OnboardingScreen()
            else -> NourTubeScaffold(profile = profile)
        }
        StartupMessageDialog()
    }
}

@Composable
private fun NourTubeScaffold(profile: UserProfile?) {
    val navController = rememberNavController()
    var showAccountSheet by remember { mutableStateOf(false) }
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val inboxViewModel: InboxViewModel = hiltViewModel()
    val showUnseenDot by inboxViewModel.showUnseenDot.collectAsStateWithLifecycle()
    val videoActionsViewModel: VideoActionsViewModel = hiltViewModel()
    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            if (currentRoute in TAB_ROUTES) {
                NourTubeTopBar(
                    profileInitial = profile?.displayName?.firstOrNull()?.uppercaseChar()?.toString() ?: "N",
                    showUnseenDot = showUnseenDot,
                    onNotificationsClick = { navController.navigate(ROUTE_NOTIFICATIONS) },
                    onSearchClick = { navController.navigate(ROUTE_SEARCH) },
                    onAccountClick = { showAccountSheet = true },
                )
            }
        },
        bottomBar = { NourTubeBottomBar(navController, currentRoute) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = ROUTE_HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(ROUTE_HOME) {
                BrowseScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                )
            }
            composable(ROUTE_MUSIC) {
                MusicScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                )
            }
            composable(ROUTE_SUBSCRIPTIONS) {
                SubscriptionsScreen(
                    onChannelClick = { channelId -> navController.navigate(channelRoute(channelId)) },
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                )
            }
            composable(
                route = ROUTE_CHANNEL,
                arguments = listOf(navArgument("channelId") { type = NavType.StringType }),
            ) {
                ChannelScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_LIBRARY) {
                LibraryScreen(
                    onHistoryClick = { navController.navigate(ROUTE_HISTORY) },
                    onWatchLaterClick = { navController.navigate(ROUTE_WATCH_LATER) },
                    onLikedClick = { navController.navigate(ROUTE_LIKED) },
                    onDownloadsClick = { navController.navigate(ROUTE_DOWNLOADS) },
                    onPlaylistsClick = { navController.navigate(ROUTE_PLAYLISTS) },
                    onPlaylistClick = { playlistId -> navController.navigate(playlistRoute(playlistId)) },
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                )
            }
            composable(ROUTE_HISTORY) {
                HistoryScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_WATCH_LATER) {
                WatchLaterScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_LIKED) {
                LikedScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_PLAYLISTS) {
                PlaylistsScreen(
                    onPlaylistClick = { playlistId -> navController.navigate(playlistRoute(playlistId)) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = ROUTE_PLAYLIST_DETAIL,
                arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
            ) {
                PlaylistDetailScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_NOTIFICATIONS) {
                NotificationsScreen(
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_SEARCH) {
                SearchScreen(
                    onBackClick = { navController.popBackStack() },
                    onVideoClick = { videoId -> navController.navigate(playerRoute(videoId)) },
                    onVideoOptions = videoActionsViewModel::open,
                )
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

    if (showAccountSheet) {
        AccountSheet(
            profile = profile,
            onVipSettingsClick = {
                showAccountSheet = false
                navController.navigate(ROUTE_SETTINGS)
            },
            onDownloadsClick = {
                showAccountSheet = false
                navController.navigate(ROUTE_DOWNLOADS)
            },
            onDismiss = { showAccountSheet = false },
        )
    }

    // Global per-video options sheet -- every screen's onVideoOptions above opens it via
    // videoActionsViewModel::open; "Play" from the sheet is the one onVideoClick-adjacent path
    // that records watch history (see VideoActionsViewModel's class doc for why direct VideoCard
    // taps below don't also record it).
    VideoOptionsHost(
        snackbarHostState = snackbarHostState,
        onNavigateToPlayer = { videoId -> navController.navigate(playerRoute(videoId)) },
        onPaywall = { navController.navigate(ROUTE_PAYWALL) },
        viewModel = videoActionsViewModel,
    )
}

@Composable
private fun NourTubeBottomBar(navController: NavHostController, currentRoute: String?) {
    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    NavigationBar {
        NavigationBarItem(
            selected = currentRoute == ROUTE_HOME,
            onClick = { navigateToTab(ROUTE_HOME) },
            icon = { Icon(Icons.Filled.Home, contentDescription = "Home") },
            label = { Text("Home") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_MUSIC,
            onClick = { navigateToTab(ROUTE_MUSIC) },
            icon = { Icon(Icons.Filled.MusicNote, contentDescription = "Music") },
            label = { Text("Music") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_SUBSCRIPTIONS,
            onClick = { navigateToTab(ROUTE_SUBSCRIPTIONS) },
            icon = { Icon(Icons.Filled.Subscriptions, contentDescription = "Subscriptions") },
            label = { Text("Subscriptions") },
        )
        NavigationBarItem(
            selected = currentRoute == ROUTE_LIBRARY,
            onClick = { navigateToTab(ROUTE_LIBRARY) },
            icon = { Icon(Icons.Filled.VideoLibrary, contentDescription = "Library") },
            label = { Text("Library") },
        )
    }
}

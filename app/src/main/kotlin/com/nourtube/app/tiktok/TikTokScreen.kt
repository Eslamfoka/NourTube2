package com.nourtube.app.tiktok

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.iptv.SharedLibVlc
import kotlinx.coroutines.delay
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * The TikTok tab (Round 10): a full-screen vertical swipe feed. Only the on-screen page plays; the
 * others are paused. A right-side action rail gives favorite / download / share; a top bar switches
 * between Trending / Favorites and offers search + @user / #hashtag lookup. Honest empty/error
 * states reflect TikTok's anti-scraping limits (see TikTokSource/TikTokViewModel).
 */
@Composable
fun TikTokScreen(viewModel: TikTokViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val feedKind by viewModel.feedKind.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    // Round 11: the search box is open by default — pasting a TikTok link is the primary action.
    var showSearch by remember { mutableStateOf(true) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val state = uiState) {
            TikTokUiState.Loading -> CircularProgressIndicator(
                Modifier.align(Alignment.Center),
                color = Color.White,
            )
            is TikTokUiState.Empty -> Text(
                state.message,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            is TikTokUiState.Error -> Text(
                state.message,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            is TikTokUiState.Content -> TikTokPager(
                videos = state.videos,
                favoriteIds = favoriteIds,
                onToggleFavorite = viewModel::toggleFavorite,
                onDownload = viewModel::download,
            )
        }

        // Top overlay: feed switch + search.
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TabRow(
                    selectedTabIndex = if (feedKind == TikTokFeedKind.Favorites) 1 else 0,
                    containerColor = Color.Transparent,
                    contentColor = Color.White,
                    modifier = Modifier.weight(1f),
                ) {
                    Tab(
                        selected = feedKind != TikTokFeedKind.Favorites,
                        onClick = { viewModel.loadTrending() },
                        text = { Text("For you", color = Color.White) },
                    )
                    Tab(
                        selected = feedKind == TikTokFeedKind.Favorites,
                        onClick = { viewModel.showFavorites() },
                        text = { Text("Favorites", color = Color.White) },
                    )
                }
                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(Icons.Filled.Search, "Search", tint = Color.White)
                }
            }
            if (showSearch) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Paste a TikTok link, or @user / #hashtag", color = Color.White.copy(alpha = 0.6f)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Paste a video link to play + download it. @user / #hashtag / search are best-effort " +
                        "(TikTok often blocks them).",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }

    // Search-on-type (debounced): a pasted TikTok link resolves to a single video (the reliable
    // path); @user / #hashtag / free-text are best-effort scrapes.
    LaunchedEffect(query, showSearch) {
        if (!showSearch) return@LaunchedEffect
        val q = query.trim()
        if (q.length < 2) return@LaunchedEffect
        delay(600)
        when {
            q.contains("tiktok.com") -> viewModel.resolveLink(q)
            q.startsWith("@") -> viewModel.loadUser(q)
            q.startsWith("#") -> viewModel.loadHashtag(q)
            else -> viewModel.loadSearch(q)
        }
    }
}

@Composable
private fun TikTokPager(
    videos: List<TikTokVideo>,
    favoriteIds: Set<String>,
    onToggleFavorite: (TikTokVideo) -> Unit,
    onDownload: (TikTokVideo) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { videos.size })
    VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
        val video = videos[page]
        val isActive = pagerState.currentPage == page
        Box(Modifier.fillMaxSize()) {
            TikTokVideoPlayer(url = video.playUrl, isActive = isActive)

            // Bottom-left caption / author.
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.8f)
                    .padding(12.dp),
            ) {
                if (video.author.isNotBlank()) {
                    Text("@${video.author}", color = Color.White, fontWeight = FontWeight.Bold)
                }
                if (video.description.isNotBlank()) {
                    Text(
                        video.description,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // Right action rail.
            Column(
                Modifier.align(Alignment.CenterEnd).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val isFav = video.id in favoriteIds
                IconButton(onClick = { onToggleFavorite(video) }) {
                    Icon(
                        if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFav) Color.Red else Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(onClick = { onDownload(video) }) {
                    Icon(Icons.Filled.Download, "Download", tint = Color.White, modifier = Modifier.size(32.dp))
                }
                val context = LocalContext.current
                IconButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, video.webUrl)
                    }
                    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) {
                    Icon(Icons.Filled.Share, "Share", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}

@Composable
private fun TikTokVideoPlayer(url: String, isActive: Boolean) {
    val context = LocalContext.current
    // Round 12: shared engine (SharedLibVlc) — the pager keeps ~3 pages composed, and each page
    // booting its own LibVLC was a triple native-engine cost. TikTok's loop-forever behaviour moved
    // from an engine flag to the per-media ":input-repeat" option below.
    val libVLC = remember { SharedLibVlc.get(context) }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, true)
        onDispose {
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
        }
    }

    // Only the on-screen page plays; others pause to save CPU/battery/data.
    LaunchedEffect(isActive, url) {
        if (isActive) {
            if (mediaPlayer.media == null) {
                val media = Media(libVLC, Uri.parse(url)).apply {
                    setHWDecoderEnabled(true, false)
                    addOption(":network-caching=1500")
                    // Loop the clip forever, TikTok-style (was an engine-wide flag pre-Round 12).
                    addOption(":input-repeat=65535")
                }
                mediaPlayer.media = media
                media.release()
            }
            mediaPlayer.play()
        } else {
            if (mediaPlayer.isPlaying) mediaPlayer.pause()
        }
    }

    AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())
}

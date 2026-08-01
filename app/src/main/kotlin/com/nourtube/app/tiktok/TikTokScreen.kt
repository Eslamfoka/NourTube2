package com.nourtube.app.tiktok

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Bookmark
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
fun TikTokScreen(
    viewModel: TikTokViewModel = hiltViewModel(),
    // Round 25: a URL shared into NourTube (Android share sheet) auto-runs the resolver here.
    sharedUrl: String? = null,
    onSharedUrlConsumed: () -> Unit = {},
    /** Opens the WhatsApp status/chat-media saver — statuses expire, so it lives one tap away. */
    onOpenWhatsAppSaver: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val feedKind by viewModel.feedKind.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    // Round 11: the search box is open by default — pasting a TikTok link is the primary action.
    var showSearch by remember { mutableStateOf(true) }
    // v1.9.3: the same screen lock as every other player (owner request). Input-only — the feed
    // keeps playing, it just stops reacting, which matters most here: this is a vertical pager, so
    // an accidental brush of the thumb normally skips to another video.
    var isLocked by remember { mutableStateOf(false) }

    // Round 25: resolve a shared URL exactly once per non-null value, then report back so the holder
    // in NourTubeApp clears it and this doesn't re-fire on recomposition.
    LaunchedEffect(sharedUrl) {
        val url = sharedUrl
        if (!url.isNullOrBlank()) {
            viewModel.resolveLink(url)
            onSharedUrlConsumed()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val state = uiState) {
            TikTokUiState.Loading -> CircularProgressIndicator(
                Modifier.align(Alignment.Center),
                color = Color.White,
            )
            // Round 12 polish: empty/error read as a designed state, not a bare wall of text.
            is TikTokUiState.Empty -> TikTokMessageCard(
                state.message,
                Modifier.align(Alignment.Center),
            )
            is TikTokUiState.Error -> TikTokMessageCard(
                state.message,
                Modifier.align(Alignment.Center),
            )
            is TikTokUiState.Content -> TikTokPager(
                videos = state.videos,
                favoriteIds = favoriteIds,
                onToggleFavorite = viewModel::toggleFavorite,
                onDownload = viewModel::download,
            )
        }

        // Top overlay: feed switch + search. Hidden while locked, like every other player's chrome.
        if (!isLocked) Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TabRow(
                    selectedTabIndex = when (feedKind) {
                        TikTokFeedKind.Favorites -> 1
                        TikTokFeedKind.Imported -> 2
                        else -> 0
                    },
                    containerColor = Color.Transparent,
                    contentColor = Color.White,
                    modifier = Modifier.weight(1f),
                ) {
                    Tab(
                        selected = feedKind != TikTokFeedKind.Favorites && feedKind != TikTokFeedKind.Imported,
                        onClick = { viewModel.loadTrending() },
                        text = { Text("For you", color = Color.White) },
                    )
                    Tab(
                        selected = feedKind == TikTokFeedKind.Favorites,
                        onClick = { viewModel.showFavorites() },
                        text = { Text("Favorites", color = Color.White) },
                    )
                    // Round 25: "Reels" — every external video pulled in by pasting or sharing a link
                    // (Facebook Reels, Instagram, X, any public site), replayable + downloadable anytime.
                    Tab(
                        selected = feedKind == TikTokFeedKind.Imported,
                        onClick = { viewModel.showImported() },
                        text = { Text("Reels", color = Color.White) },
                    )
                }
                IconButton(onClick = onOpenWhatsAppSaver) {
                    Icon(
                        Icons.Filled.Bookmark,
                        contentDescription = "WhatsApp saver",
                        tint = androidx.compose.ui.graphics.Color(0xFF25D366),
                    )
                }
                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(Icons.Filled.Search, "Search", tint = Color.White)
                }
                com.nourtube.app.core.ui.components.NourLockButton(onClick = { isLocked = true })
            }
            if (showSearch) {
                // Round 13: searches run on the keyboard's Search action, not on every keystroke
                // (the old 600ms debounce fired a network call per typed character). Pasted LINKS
                // still auto-resolve below — pasting is a single event, not typing.
                fun runQuery() {
                    val q = query.trim()
                    if (q.length < 2) return
                    when {
                        q.contains("http") || q.contains("tiktok.com") -> viewModel.resolveLink(q)
                        q.startsWith("@") -> viewModel.loadUser(q)
                        q.startsWith("#") -> viewModel.loadHashtag(q)
                        else -> viewModel.loadSearch(q)
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            "Search TikTok, or paste any video link",
                            color = Color.White.copy(alpha = 0.6f),
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runQuery() }),
                    trailingIcon = {
                        IconButton(onClick = { runQuery() }) {
                            Icon(Icons.Filled.Search, "Go", tint = Color.White)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Keyword / @user / #hashtag search TikTok. Links from TikTok, Facebook, X or " +
                        "any public site play + download here.",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // LAST child of the screen Box: covers the pager and the chrome, swallowing every touch.
        if (isLocked) {
            com.nourtube.app.core.ui.components.NourScreenLock(onUnlock = { isLocked = false })
        }
    }

    // Pasted links auto-resolve (a paste lands as one big onValueChange, so this fires once);
    // typed text waits for the explicit Search action above.
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.startsWith("http") || q.contains("tiktok.com/")) {
            delay(400)
            viewModel.resolveLink(q)
        }
    }
}

/** Frosted message card with a music-note medallion — the tab's empty/error state (Round 12). */
@Composable
private fun TikTokMessageCard(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Color(0xFFE50914).copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            message,
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.bodyMedium,
        )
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
        // Round 23: tap the video to pause/resume. Reset to playing whenever the active page changes
        // so a new swiped-to video always starts playing.
        var userPaused by remember(page) { mutableStateOf(false) }
        LaunchedEffect(isActive) { if (!isActive) userPaused = false }
        Box(Modifier.fillMaxSize()) {
            TikTokVideoPlayer(url = video.playUrl, isActive = isActive, paused = userPaused)

            // Tap-to-toggle pause layer (under the action rail/caption, which take their own taps).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { userPaused = !userPaused },
            )
            // Big play glyph while paused (TikTok-style).
            if (isActive && userPaused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }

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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Round 13: rail icons sit in scrim circles so they stay readable over bright video.
                @Composable
                fun RailButton(onClick: () -> Unit, content: @Composable () -> Unit) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(onClick = onClick) { content() }
                    }
                }

                val isFav = video.id in favoriteIds
                RailButton(onClick = { onToggleFavorite(video) }) {
                    Icon(
                        if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFav) Color(0xFFE53935) else Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                RailButton(onClick = { onDownload(video) }) {
                    Icon(Icons.Filled.Download, "Download", tint = Color.White, modifier = Modifier.size(26.dp))
                }
                val context = LocalContext.current
                RailButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, video.webUrl)
                    }
                    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) {
                    Icon(Icons.Filled.Share, "Share", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

@Composable
private fun TikTokVideoPlayer(url: String, isActive: Boolean, paused: Boolean) {
    val context = LocalContext.current
    // Round 12: shared engine (SharedLibVlc) — the pager keeps ~3 pages composed, and each page
    // booting its own LibVLC was a triple native-engine cost. TikTok's loop-forever behaviour moved
    // from an engine flag to the per-media ":input-repeat" option below.
    val libVLC = remember { SharedLibVlc.get(context) }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }
    // Round 15: yield to other apps' audio (see VlcAudioFocus) — only the ACTIVE page holds focus.
    val audioFocus = remember { com.nourtube.app.iptv.VlcAudioFocus(context) }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, true)
        onDispose {
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            audioFocus.release()
        }
    }

    // Only the on-screen page plays; others pause to save CPU/battery/data. Round 23: a user pause
    // (tap) keeps the active page loaded but paused.
    LaunchedEffect(isActive, url, paused) {
        if (isActive && !paused) {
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
            audioFocus.acquire(
                onLoss = {
                    if (mediaPlayer.isPlaying) {
                        runCatching { mediaPlayer.pause() }
                        true
                    } else {
                        false
                    }
                },
                onResume = { runCatching { if (!paused) mediaPlayer.play() } },
            )
        } else {
            if (mediaPlayer.isPlaying) mediaPlayer.pause()
            if (!isActive) audioFocus.release()
        }
    }

    // Round 26: horizontal swipe = seek (the owner's choice). Vertical drags are deliberately NOT
    // consumed, so the VerticalPager still pages between videos; a plain tap isn't consumed either,
    // so the pause overlay still works. Only the active page seeks.
    var seekChip by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { videoLayout },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isActive) {
                    if (!isActive) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var mode = 0 // 0 undecided · 1 horizontal-seek · 2 pass (vertical/tap)
                        var accDx = 0f
                        var accDy = 0f
                        var startTime = 0L
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val d = change.positionChange()
                            accDx += d.x; accDy += d.y
                            if (mode == 0 && (kotlin.math.abs(accDx) > 30f || kotlin.math.abs(accDy) > 30f)) {
                                // Require a clearly horizontal drag to claim seek; otherwise let the
                                // pager/pause handle it.
                                if (kotlin.math.abs(accDx) > kotlin.math.abs(accDy) * 1.3f) {
                                    mode = 1
                                    startTime = mediaPlayer.time
                                } else {
                                    mode = 2
                                }
                            }
                            if (mode == 1) {
                                change.consume()
                                val len = mediaPlayer.length
                                if (len > 0) {
                                    val span = if (len < 60_000L) len else 30_000L
                                    val delta = (accDx / size.width * span).toLong()
                                    val target = (startTime + delta).coerceIn(0L, len)
                                    mediaPlayer.time = target
                                    val secs = delta / 1000
                                    seekChip = (if (secs >= 0) "+" else "") + secs + "s"
                                }
                            }
                        }
                        if (mode == 1) seekChip = null
                    }
                },
        )
        seekChip?.let { chip ->
            Text(
                text = chip,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * Nova-style Live TV layout (Round 11/12, reference screenshots): a category selector with < >
 * arrows to move between quality-tier categories, a numbered channel list on the left (portal
 * `num` + logo + name + programme line), and a mini live PREVIEW player on the right. Tapping a
 * channel plays it in the preview; tapping the preview goes fullscreen.
 *
 * Round 12 (user feedback, photos 29-32): this screen is now the SECOND step of the Nova flow —
 * the home Live card opens the two-pane category browser first, and tapping a channel there lands
 * here with [initialCategoryId]/[initialStreamId] preselecting that channel's category and loading
 * it straight into the preview. Never defaults to the special __ALL bucket anymore (that produced
 * the junk "STATUS" list of photo 32).
 */
@Composable
fun IptvLiveScreen(
    onBack: () -> Unit,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onSearch: () -> Unit,
    initialCategoryId: String? = null,
    initialStreamId: String? = null,
) {
    val vm: IptvBrowseViewModel = hiltViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()

    // The channel currently loaded into the preview.
    var previewChannel by remember { mutableStateOf<IptvChannel?>(null) }
    // One-shot: apply the initial category/channel exactly once, on the first Content emission.
    var appliedInitialSelection by remember { mutableStateOf(false) }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            // Top bar.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.action_back),
                        tint = IptvPalette.TextPrimary,
                    )
                }
                NourTubeLogo()
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.iptv_live),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onSearch) {
                    Icon(Icons.Filled.Search, stringResource(R.string.action_search), tint = IptvPalette.TextPrimary)
                }
            }

            when (val s = state) {
                BrowseUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
                is BrowseUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(s.message, color = IptvPalette.TextPrimary)
                }
                is BrowseUiState.Content -> {
                    // Portal quality-tier categories only (the < > selector never includes the
                    // ALL/FAVOURITES/HISTORY specials — photo 32's junk list came from __ALL).
                    val categoryRows = s.rows.filterNot { it.id.startsWith("__") }

                    // First Content emission: land on the caller's category (channel tapped in the
                    // browser) or, with no initial hint, on the first real category — never __ALL.
                    LaunchedEffect(s.selectedRowId, categoryRows.firstOrNull()?.id) {
                        if (!appliedInitialSelection) {
                            val target = initialCategoryId?.takeIf { id -> categoryRows.any { it.id == id } }
                                ?: categoryRows.firstOrNull()?.id
                            if (target != null && target != s.selectedRowId) vm.selectRow(target)
                            if (target == s.selectedRowId || target == null) appliedInitialSelection = true
                        }
                    }

                    val selectedIndex = categoryRows.indexOfFirst { it.id == s.selectedRowId }
                    val currentCategory = categoryRows.getOrNull(selectedIndex)

                    // Pick the preview when the visible channel list changes: the tapped initial
                    // channel first, else keep the current one if still listed, else the first.
                    LaunchedEffect(s.selectedRowId, s.channels.firstOrNull()?.streamId) {
                        val initial = initialStreamId?.let { id -> s.channels.firstOrNull { it.streamId == id } }
                        previewChannel = when {
                            initial != null && previewChannel == null -> initial
                            previewChannel != null && s.channels.any { it.streamId == previewChannel?.streamId } ->
                                previewChannel
                            else -> s.channels.firstOrNull()
                        }
                    }

                    Column(Modifier.fillMaxSize()) {
                        // Category selector with < > arrows (frosted bar, like Nova's).
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.35f)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { categoryRows.getOrNull(selectedIndex - 1)?.let { vm.selectRow(it.id) } },
                                enabled = selectedIndex > 0,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    stringResource(R.string.iptv_previous_category),
                                    tint = if (selectedIndex > 0) IptvPalette.TextPrimary else IptvPalette.TextSecondary,
                                )
                            }
                            // Round 14: the selected tier reads as the hall's gold marquee sign.
                            Text(
                                text = currentCategory?.name ?: "",
                                color = IptvPalette.AccentGold,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { categoryRows.getOrNull(selectedIndex + 1)?.let { vm.selectRow(it.id) } },
                                enabled = selectedIndex >= 0 && selectedIndex < categoryRows.lastIndex,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    stringResource(R.string.iptv_next_category),
                                    tint = if (selectedIndex < categoryRows.lastIndex) IptvPalette.TextPrimary else IptvPalette.TextSecondary,
                                )
                            }
                        }

                        Row(Modifier.fillMaxSize()) {
                            // Left: numbered channel list. Scroll the tapped/selected channel into view.
                            val listState = rememberLazyListState()
                            LaunchedEffect(previewChannel?.streamId, s.channels.size) {
                                val idx = s.channels.indexOfFirst { it.streamId == previewChannel?.streamId }
                                if (idx >= 0) listState.scrollToItem(idx)
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.weight(1.2f).fillMaxHeight().padding(horizontal = 6.dp),
                            ) {
                                itemsIndexed(s.channels, key = { _, c -> c.streamId }) { index, channel ->
                                    val isSelected = channel.streamId == previewChannel?.streamId
                                    LiveChannelRow(
                                        channel = channel,
                                        number = if (channel.num > 0) channel.num else index + 1,
                                        isSelected = isSelected,
                                        onClick = { previewChannel = channel },
                                    )
                                }
                            }

                            // Right: mini preview player + fullscreen + guide box.
                            Column(Modifier.weight(1f).fillMaxHeight().padding(8.dp)) {
                                val channel = previewChannel
                                if (channel != null) {
                                    LivePreview(
                                        channel = channel,
                                        onFullscreen = {
                                            vm.recordChannelPlayed(channel)
                                            onPlayChannel(channel.streamId, channel.name)
                                        },
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        stringResource(R.string.iptv_section_live_tv),
                                        color = IptvPalette.AccentRed,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        channel.name,
                                        color = IptvPalette.TextPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    // Nova shows a TV-guide box here; this portal ships no EPG, so
                                    // say so honestly instead of a fake "downloading..." spinner.
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.Black.copy(alpha = 0.35f))
                                            .padding(12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Filled.Schedule,
                                                contentDescription = null,
                                                tint = IptvPalette.TextSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                stringResource(R.string.iptv_no_epg_for_channel),
                                                color = IptvPalette.TextSecondary,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveChannelRow(
    channel: IptvChannel,
    number: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .background(if (isSelected) IptvPalette.AccentRed.copy(alpha = 0.85f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Channel number in a subtle chip (Round 13).
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (isSelected) Color.Black.copy(alpha = 0.3f) else IptvPalette.CardWhite),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                color = if (isSelected) IptvPalette.TextPrimary else IptvPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(IptvPalette.CardWhite),
        ) {
            AsyncImage(
                model = channel.iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The reference screenshots literally show "No Program Found" for every channel (this
            // portal has no EPG provisioned) — a faithful, honest placeholder.
            Text(
                text = stringResource(R.string.iptv_no_program_found),
                color = if (isSelected) IptvPalette.TextPrimary.copy(alpha = 0.8f) else IptvPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Add this channel to the play queue.
        val qContext = androidx.compose.ui.platform.LocalContext.current
        val qStore = remember { IptvQueueStore(qContext) }
        var qed by remember(channel.streamId) { mutableStateOf(qStore.contains("live", channel.streamId)) }
        androidx.compose.material3.IconButton(
            onClick = {
                qStore.add(IptvQueueItem("live", channel.streamId, "ts", channel.name))
                qed = true
            },
        ) {
            androidx.compose.material3.Icon(
                if (qed) Icons.Filled.Check else Icons.Filled.Add,
                contentDescription = stringResource(if (qed) R.string.iptv_in_queue else R.string.iptv_add_to_queue),
                tint = if (qed) IptvPalette.AccentRed else IptvPalette.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun LivePreview(channel: IptvChannel, onFullscreen: () -> Unit) {
    val vm: IptvLivePreviewViewModel = hiltViewModel()
    // Reactive: recomputes when the DataStore credentials load, instead of snapshotting null on
    // first composition (the Round 11 black-preview bug).
    val credentials by vm.credentials.collectAsStateWithLifecycle()
    val streamUrl = credentials?.let { xtreamLiveStreamUrl(it, channel.streamId) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(10.dp))
            // Round 14: red "on-air" edge — the little screen reads as a live monitor.
            .border(1.dp, IptvPalette.AccentRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .background(Color.Black)
            .clickable(onClick = onFullscreen),
    ) {
        if (streamUrl != null) {
            LivePreviewPlayer(url = streamUrl)
        } else {
            CircularProgressIndicator(
                color = IptvPalette.AccentRed,
                modifier = Modifier.align(Alignment.Center).size(28.dp),
            )
        }
        // "● LIVE" chip inside the preview (Round 13).
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(IptvPalette.AccentRed))
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.iptv_badge_live),
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        // Fullscreen affordance in a scrim chip.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Fullscreen,
                contentDescription = stringResource(R.string.iptv_fullscreen),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun LivePreviewPlayer(url: String) {
    val context = LocalContext.current
    // Round 12: shared engine (see SharedLibVlc) — the preview no longer boots its own libVLC.
    val libVLC = remember { SharedLibVlc.get(context) }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }
    // v1.15.2: same blocking-libVLC-on-main defect the fullscreen player had (see VlcWorkQueue).
    // The preview is on the Live TV list, so a channel whose portal has gone quiet used to freeze
    // the whole list on scroll-away rather than just fail to show a picture.
    val vlcQueue = remember { VlcWorkQueue.forPlayer("LivePreviewPlayer") }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, true)
        onDispose {
            // detachViews first and on this thread: it is a view call, and it has to happen before
            // Compose takes videoLayout away, or the framework's surface teardown is what ends up
            // waiting for libVLC. stop/release then block off-thread instead of here.
            runCatching { mediaPlayer.detachViews() }
            vlcQueue.post("dispose") {
                mediaPlayer.stop()
                mediaPlayer.release()
            }
        }
    }
    // Round 12 (performance): the preview stops while the app is backgrounded — a hidden live
    // stream decoding forever is exactly the "app feels heavy" battery/CPU drain.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> vlcQueue.post("background-stop") { mediaPlayer.stop() }
                Lifecycle.Event.ON_START -> vlcQueue.post("foreground-play") {
                    if (mediaPlayer.media != null) mediaPlayer.play()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(url) {
        // Queued, like the teardown: assigning media tears the previous channel down first, so
        // switching away from a stalled preview blocked the list's main thread.
        vlcQueue.post("open") {
            val media = Media(libVLC, Uri.parse(url)).apply {
                setHWDecoderEnabled(true, false)
                // The preview is always a live channel. Options come from the one definition all three
                // players now share (see iptvMediaOptions) -- this preview is the player that was
                // ALWAYS right, and the fullscreen one that drifted.
                iptvMediaOptions(isLiveChannel = true).forEach { addOption(it) }
            }
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
        }
    }
    androidx.compose.ui.viewinterop.AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())
}

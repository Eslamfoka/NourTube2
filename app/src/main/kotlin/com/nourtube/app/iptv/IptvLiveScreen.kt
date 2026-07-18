package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Fullscreen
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Nova-style Live TV layout (Round 11, reference screenshots): a category selector with < >
 * arrows to move between quality-tier categories (BEIN SPORT MINI 512K / LOW 1M / SD 2M / ...), a
 * channel list on the left (logo + name + programme line), and a mini live PREVIEW player on the
 * right. Tapping a channel plays it in the preview; tapping the preview goes fullscreen (opens the
 * full player). Reuses [IptvBrowseViewModel] (defaults to the Live section) for the catalog.
 */
@Composable
fun IptvLiveScreen(
    onBack: () -> Unit,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onSearch: () -> Unit,
) {
    val vm: IptvBrowseViewModel = hiltViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()

    // The channel currently loaded into the preview (defaults to the first in the category).
    var previewChannel by remember { mutableStateOf<IptvChannel?>(null) }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            // Top bar.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = IptvPalette.TextPrimary)
                }
                NourTubeLogo()
                Spacer(Modifier.width(8.dp))
                Text("Live", color = IptvPalette.TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onSearch) {
                    Icon(Icons.Filled.Search, "Search", tint = IptvPalette.TextPrimary)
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
                    // Portal quality-tier categories only (skip the ALL/FAVOURITES/HISTORY specials
                    // for the < > selector, which the screenshots don't include).
                    val categoryRows = s.rows.filterNot { it.id.startsWith("__") }
                    val selectedIndex = categoryRows.indexOfFirst { it.id == s.selectedRowId }
                    val currentCategory = categoryRows.getOrNull(selectedIndex)

                    // Default the preview to the first channel whenever the category changes.
                    LaunchedEffect(s.selectedRowId, s.channels.firstOrNull()?.streamId) {
                        if (previewChannel == null || previewChannel !in s.channels) {
                            previewChannel = s.channels.firstOrNull()
                        }
                    }

                    Column(Modifier.fillMaxSize()) {
                        // Category selector with < > arrows.
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { categoryRows.getOrNull(selectedIndex - 1)?.let { vm.selectRow(it.id) } },
                                enabled = selectedIndex > 0,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    "Previous category",
                                    tint = if (selectedIndex > 0) IptvPalette.TextPrimary else IptvPalette.TextSecondary,
                                )
                            }
                            Text(
                                text = currentCategory?.name ?: "",
                                color = IptvPalette.TextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { categoryRows.getOrNull(selectedIndex + 1)?.let { vm.selectRow(it.id) } },
                                enabled = selectedIndex < categoryRows.lastIndex,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    "Next category",
                                    tint = if (selectedIndex < categoryRows.lastIndex) IptvPalette.TextPrimary else IptvPalette.TextSecondary,
                                )
                            }
                        }

                        Row(Modifier.fillMaxSize()) {
                            // Left: channel list.
                            LazyColumn(Modifier.weight(1.2f).fillMaxHeight().padding(horizontal = 6.dp)) {
                                items(s.channels, key = { it.streamId }) { channel ->
                                    val isSelected = channel.streamId == previewChannel?.streamId
                                    LiveChannelRow(
                                        channel = channel,
                                        isSelected = isSelected,
                                        onClick = { previewChannel = channel },
                                    )
                                }
                            }

                            // Right: mini preview player + fullscreen.
                            Column(Modifier.weight(1f).fillMaxHeight().padding(8.dp)) {
                                val channel = previewChannel
                                if (channel != null) {
                                    LivePreview(
                                        channel = channel,
                                        onFullscreen = { onPlayChannel(channel.streamId, channel.name) },
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "LIVE TV",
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
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (isSelected) IptvPalette.AccentRed.copy(alpha = 0.85f) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).background(IptvPalette.CardWhite),
        ) {
            AsyncImage(
                model = channel.iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The screenshots literally show "No Program Found" for every channel (this portal has
            // no EPG provisioned) — a faithful, honest placeholder.
            Text(
                text = "No Program Found",
                color = IptvPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LivePreview(channel: IptvChannel, onFullscreen: () -> Unit) {
    val vm: IptvLivePreviewViewModel = hiltViewModel()
    val streamUrl = remember(channel.streamId) { vm.streamUrlFor(channel.streamId) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black)
            .clickable(onClick = onFullscreen),
    ) {
        if (streamUrl != null) {
            LivePreviewPlayer(url = streamUrl)
        }
        // Fullscreen affordance.
        Icon(
            Icons.Filled.Fullscreen,
            contentDescription = "Fullscreen",
            tint = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp),
        )
    }
}

@Composable
private fun LivePreviewPlayer(url: String) {
    val context = LocalContext.current
    val libVLC = remember {
        LibVLC(context, arrayListOf("--network-caching=1500", "--drop-late-frames", "--skip-frames"))
    }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, true)
        onDispose {
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            libVLC.release()
        }
    }
    LaunchedEffect(url) {
        val media = Media(libVLC, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            addOption(":http-user-agent=IPTVSmartersPro")
        }
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
    }
    androidx.compose.ui.viewinterop.AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())
}

package com.nourtube.app.nourtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.iptv.CategoryVisual
import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.IptvFrostedCard
import com.nourtube.app.iptv.IptvGradientBackground
import com.nourtube.app.iptv.IptvMarqueeHeader
import com.nourtube.app.iptv.IptvPalette
import com.nourtube.app.iptv.IptvPrimaryButton
import com.nourtube.app.iptv.categoryVisual

/**
 * Round 16 "Nour TV": free open live TV — a wall of section doors (iptv-org playlists + local
 * Favorites/Recents), a channel grid per section, and the existing IPTV player behind every tap.
 * No login, no accounts, no subscription. Full theatre design language (Round 14).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NourTvScreen(
    onPlayChannel: (channel: IptvChannel) -> Unit,
) {
    val vm: NourTvViewModel = hiltViewModel()
    val openSectionId by vm.openSectionId.collectAsStateWithLifecycle()
    val channelsState by vm.channelsState.collectAsStateWithLifecycle()
    val favoriteUrls by vm.favoriteUrls.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()

    IptvGradientBackground {
        val sectionId = openSectionId
        if (sectionId == null) {
            SectionWall(
                sections = vm.sections,
                favoritesCount = favorites.size,
                recentsCount = recents.size,
                onOpenSection = vm::openSection,
            )
        } else {
            BackHandler { vm.closeSection() }
            ChannelPane(
                title = when (sectionId) {
                    NOUR_TV_FAVORITES_ID -> "Favorites"
                    NOUR_TV_RECENTS_ID -> "Recently watched"
                    else -> vm.sections.firstOrNull { it.id == sectionId }?.name.orEmpty()
                },
                state = channelsState,
                favoriteUrls = favoriteUrls,
                isRefreshing = isRefreshing,
                onRefresh = vm::refresh,
                onRetry = vm::retry,
                onBack = vm::closeSection,
                onToggleFavorite = vm::toggleFavorite,
                onPlay = { channel ->
                    vm.recordWatched(channel)
                    onPlayChannel(channel)
                },
            )
        }
    }
}

/** The section wall: marquee header + free-TV note + a 2-column grid of glowing door tiles. */
@Composable
private fun SectionWall(
    sections: List<NourTvSection>,
    favoritesCount: Int,
    recentsCount: Int,
    onOpenSection: (String) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "__header__", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                IptvMarqueeHeader("Nour TV", modifier = Modifier.padding(top = 8.dp))
                Text(
                    text = "Free & open live TV — no account, no subscription. Community " +
                        "playlists: some channels may be offline or geo-blocked.",
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                )
            }
        }
        item(key = NOUR_TV_FAVORITES_ID) {
            NourTvDoorTile(
                name = "Favorites",
                count = favoritesCount,
                visual = CategoryVisual(Icons.Filled.Star, IptvPalette.AccentGold),
                onClick = { onOpenSection(NOUR_TV_FAVORITES_ID) },
            )
        }
        item(key = NOUR_TV_RECENTS_ID) {
            NourTvDoorTile(
                name = "Recently watched",
                count = recentsCount,
                visual = CategoryVisual(Icons.Filled.History, Color(0xFF29B6F6)),
                onClick = { onOpenSection(NOUR_TV_RECENTS_ID) },
            )
        }
        items(sections, key = { it.id }) { section ->
            NourTvDoorTile(
                name = section.name,
                count = null,
                visual = categoryVisual(section.id, section.name),
                onClick = { onOpenSection(section.id) },
            )
        }
    }
}

/** One glowing "screening-room door" (Round 14 language), count chip optional. */
@Composable
private fun NourTvDoorTile(
    name: String,
    count: Int?,
    visual: CategoryVisual,
    onClick: () -> Unit,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.aspectRatio(1.45f)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(visual.tint.copy(alpha = 0.12f)),
                )
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(visual.tint.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.tint,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (count != null) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(IptvPalette.CardWhite)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = count.toString(),
                        color = IptvPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/** One open section: back + marquee title + search, then the channel grid (pull-to-refresh). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelPane(
    title: String,
    state: NourTvChannelsState,
    favoriteUrls: Set<String>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: (IptvChannel) -> Unit,
    onPlay: (IptvChannel) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        var query by rememberSaveable { mutableStateOf("") }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = IptvPalette.TextPrimary)
            }
            IptvMarqueeHeader(title, modifier = Modifier.weight(1f).padding(end = 48.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search channels", color = IptvPalette.TextSecondary) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = IptvPalette.TextSecondary) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = IptvPalette.TextPrimary,
                unfocusedTextColor = IptvPalette.TextPrimary,
                cursorColor = IptvPalette.AccentRed,
                focusedBorderColor = IptvPalette.AccentRed,
                unfocusedBorderColor = IptvPalette.CardWhite,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        )

        when (state) {
            is NourTvChannelsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IptvPalette.AccentRed)
            }
            is NourTvChannelsState.Error -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    state.message,
                    color = IptvPalette.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                IptvPrimaryButton("Retry", onClick = onRetry)
            }
            is NourTvChannelsState.Content -> {
                val visible = state.channels.filter {
                    query.isBlank() || it.name.contains(query.trim(), ignoreCase = true)
                }
                if (visible.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (query.isBlank()) "Nothing here yet" else "No channels match \"$query\"",
                            color = IptvPalette.TextSecondary,
                        )
                    }
                } else {
                    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 110.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(visible, key = { it.streamId }) { channel ->
                                NourTvChannelTile(
                                    channel = channel,
                                    isFavorite = channel.streamId in favoriteUrls,
                                    onClick = { onPlay(channel) },
                                    onToggleFavorite = { onToggleFavorite(channel) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A free live channel tile: frosted card, centered logo, ● LIVE chip, name bar, heart toggle. */
@Composable
private fun NourTvChannelTile(
    channel: IptvChannel,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.aspectRatio(16f / 10f)) {
        AsyncImage(
            model = channel.iconUrl,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        )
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
                "LIVE",
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (isFavorite) IptvPalette.AccentRed else IptvPalette.TextPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))),
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
}

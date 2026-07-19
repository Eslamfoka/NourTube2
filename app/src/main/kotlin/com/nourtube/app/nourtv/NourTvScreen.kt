package com.nourtube.app.nourtv

import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Round 17: Nour TV in Yacine's shape — a flat bold category list under LIVE TV / LIVE EVENT tabs,
 * "Add your own playlist" so the owner can plug in a working source, and the existing IPTV player
 * behind every channel. Rendered in our cinema design language (Round 14). No login, ever.
 */
@Composable
fun NourTvScreen(
    onPlayChannel: (channel: IptvChannel) -> Unit,
) {
    val vm: NourTvViewModel = hiltViewModel()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val openSectionId by vm.openSectionId.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Hoisted so both LIVE TV ("Add playlist" row) and LIVE EVENT ("add your sports playlist to
    // watch" banner) open the same dialog.
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    // One-shot import result → Android toast.
    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.consumeToast()
        }
    }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            val sectionId = openSectionId
            if (sectionId != null) {
                OpenSectionPane(vm = vm, sectionId = sectionId, onPlayChannel = onPlayChannel)
            } else {
                NourTvTopBar(tab = tab, onSelectTab = vm::selectTab)
                when (tab) {
                    NourTvTab.LiveTv -> LiveTvList(
                        vm = vm,
                        onAddPlaylist = { showAddDialog = true },
                        onImportSubscription = vm::importFromSubscription,
                    )
                    NourTvTab.LiveEvent -> LiveEventList(
                        vm = vm,
                        onOpenSports = vm::openSportsFromEvent,
                        onAddPlaylist = { showAddDialog = true },
                        onImportSubscription = vm::importFromSubscription,
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddPlaylistDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, url ->
                vm.addCustomPlaylist(name, url)
                showAddDialog = false
            },
        )
    }
}

/** Yacine's top chrome: the "Nour TV" title, and LIVE TV / LIVE EVENT segmented tabs. */
@Composable
private fun NourTvTopBar(tab: NourTvTab, onSelectTab: (NourTvTab) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        IptvMarqueeHeader("Nour TV", modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NourTvTabChip(
                label = "LIVE TV",
                icon = Icons.Filled.LiveTv,
                selected = tab == NourTvTab.LiveTv,
                onClick = { onSelectTab(NourTvTab.LiveTv) },
                modifier = Modifier.weight(1f),
            )
            NourTvTabChip(
                label = "LIVE EVENT",
                icon = Icons.Filled.SportsSoccer,
                selected = tab == NourTvTab.LiveEvent,
                onClick = { onSelectTab(NourTvTab.LiveEvent) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NourTvTabChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.horizontalGradient(listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep)),
                    )
                } else {
                    Modifier.background(IptvPalette.CardWhite)
                },
            )
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = IptvPalette.TextPrimary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
        }
    }
}

/** The flat Yacine-style category list: Favorites/Recents, built-in playlists, the user's own, + Add. */
@Composable
private fun LiveTvList(
    vm: NourTvViewModel,
    onAddPlaylist: () -> Unit,
    onImportSubscription: () -> Unit,
) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val customSections by vm.customSections.collectAsStateWithLifecycle()

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "note") {
            Text(
                "Free & open live TV — no account. For your paid channels (beIN, sports…), import " +
                    "your own IPTV subscription below — no typing.",
                color = IptvPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        item(key = "import") {
            ImportSubscriptionRow(onClick = onImportSubscription)
        }
        item(key = NOUR_TV_FAVORITES_ID) {
            CategoryRow(
                name = "Favorites",
                visual = CategoryVisual(Icons.Filled.Star, IptvPalette.AccentGold),
                trailing = favorites.size.toString(),
                onClick = { vm.openSection(NOUR_TV_FAVORITES_ID) },
            )
        }
        item(key = NOUR_TV_RECENTS_ID) {
            CategoryRow(
                name = "Recently watched",
                visual = CategoryVisual(Icons.Filled.History, Color(0xFF29B6F6)),
                trailing = recents.size.toString(),
                onClick = { vm.openSection(NOUR_TV_RECENTS_ID) },
            )
        }
        if (customSections.isNotEmpty()) {
            item(key = "my_header") {
                IptvMarqueeHeader("My playlists", modifier = Modifier.padding(vertical = 6.dp))
            }
            items(customSections, key = { it.id }) { section ->
                CategoryRow(
                    name = section.name,
                    visual = categoryVisual(section.id, section.name),
                    onClick = { vm.openSection(section.id) },
                    onDelete = { vm.removeCustomPlaylist(section.id) },
                )
            }
        }
        item(key = "add") {
            AddPlaylistRow(onClick = onAddPlaylist)
        }
        item(key = "channels_header") {
            IptvMarqueeHeader("Channels", modifier = Modifier.padding(vertical = 6.dp))
        }
        items(vm.builtInSections, key = { it.id }) { section ->
            CategoryRow(
                name = section.name,
                visual = categoryVisual(section.id, section.name),
                onClick = { vm.openSection(section.id) },
            )
        }
    }
}

/** A full-width bold category button (Yacine's flat list, in our frosted cinema style). */
@Composable
private fun CategoryRow(
    name: String,
    visual: CategoryVisual,
    onClick: () -> Unit,
    trailing: String? = null,
    onDelete: (() -> Unit)? = null,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(visual.tint.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(visual.icon, null, tint = visual.tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(IptvPalette.CardWhite)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(trailing, color = IptvPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.width(6.dp))
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Remove playlist",
                        tint = IptvPalette.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = IptvPalette.TextSecondary,
                )
            }
        }
    }
}

/** One-tap: pull the user's own paid IPTV subscription in (nv2egy) — the legit path to beIN. */
@Composable
private fun ImportSubscriptionRow(onClick: () -> Unit) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(IptvPalette.AccentGold.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.CloudDownload, null, tint = IptvPalette.AccentGold, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Import my channels from my subscription",
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Uses your saved IPTV login — one tap, no URL",
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun AddPlaylistRow(onClick: () -> Unit) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(IptvPalette.AccentRed.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Add, null, tint = IptvPalette.AccentRed, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = "Add your own playlist (M3U URL)",
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPlaylistDialog(onDismiss: () -> Unit, onAdd: (name: String, url: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add playlist") },
        text = {
            Column {
                Text(
                    "Paste any M3U/M3U8 playlist URL you're entitled to — a free-to-air provider, " +
                        "or an M3U export from your own IPTV subscription.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Playlist URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(name, url) }, enabled = url.isNotBlank()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One open section: back + title + search, then the channel grid (pull-to-refresh). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenSectionPane(
    vm: NourTvViewModel,
    sectionId: String,
    onPlayChannel: (IptvChannel) -> Unit,
) {
    val channelsState by vm.channelsState.collectAsStateWithLifecycle()
    val favoriteUrls by vm.favoriteUrls.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }

    BackHandler { vm.closeSection() }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = vm::closeSection) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = IptvPalette.TextPrimary)
            }
            IptvMarqueeHeader(vm.sectionName(sectionId), modifier = Modifier.weight(1f).padding(end = 48.dp))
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

        when (val state = channelsState) {
            is NourTvChannelsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IptvPalette.AccentRed)
            }
            is NourTvChannelsState.Error -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(state.message, color = IptvPalette.TextPrimary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                IptvPrimaryButton("Retry", onClick = vm::retry)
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
                    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = vm::refresh) {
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
                                    onClick = {
                                        vm.recordWatched(channel)
                                        onPlayChannel(channel)
                                    },
                                    onToggleFavorite = { vm.toggleFavorite(channel) },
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

/** The LIVE EVENT tab: today's football fixtures as Yacine-style match cards. */
@Composable
private fun LiveEventList(
    vm: NourTvViewModel,
    onOpenSports: () -> Unit,
    onAddPlaylist: () -> Unit,
    onImportSubscription: () -> Unit,
) {
    val eventsState by vm.eventsState.collectAsStateWithLifecycle()
    when (val state = eventsState) {
        is NourTvEventsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = IptvPalette.AccentRed)
        }
        is NourTvEventsState.Empty -> Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Filled.SportsSoccer,
                null,
                tint = IptvPalette.TextSecondary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "No football matches listed right now (or the free schedule is rate-limited). " +
                    "Check back later.",
                color = IptvPalette.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            IptvPrimaryButton("Refresh", onClick = vm::loadEvents)
        }
        is NourTvEventsState.Content -> LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Honest banner: matches are a schedule; watching needs a channel source the user
            // is entitled to (free lists don't carry beIN).
            item(key = "watch_note") {
                WatchNoteBanner(onAddPlaylist = onAddPlaylist, onImportSubscription = onImportSubscription)
            }
            items(state.events, key = { it.id }) { event ->
                MatchCard(event, onClick = onOpenSports)
            }
        }
    }
}

/** Explains — honestly — how to actually WATCH the listed matches. */
@Composable
private fun WatchNoteBanner(onAddPlaylist: () -> Unit, onImportSubscription: () -> Unit) {
    IptvFrostedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                "Today's matches. beIN and premium sports aren't in free lists — import your own " +
                    "IPTV subscription (one tap, uses your saved login) to watch them, or tap a " +
                    "match to browse the free Sports channels.",
                color = IptvPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IptvPrimaryButton("Import my subscription", onClick = onImportSubscription)
                IptvPrimaryButton("Add URL", onClick = onAddPlaylist)
            }
        }
    }
}

/** Yacine's LIVE EVENT card: home badge/name — status/time — away badge/name, league + broadcaster. */
@Composable
private fun MatchCard(event: NourTvEvent, onClick: () -> Unit) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamColumn(event.homeTeam, event.homeBadgeUrl, Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(IptvPalette.CardWhite)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        event.timeLabel.ifBlank { "vs" },
                        color = IptvPalette.AccentGold,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TeamColumn(event.awayTeam, event.awayBadgeUrl, Modifier.weight(1f))
            }
            if (event.league.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    event.league,
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (event.broadcaster.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.LiveTv,
                        null,
                        tint = IptvPalette.AccentRed,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        event.broadcaster,
                        color = IptvPalette.TextPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamColumn(name: String, badgeUrl: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (badgeUrl != null) {
            AsyncImage(
                model = badgeUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            name,
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

package com.nourtube.app.iptv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.feature.downloads.DownloadStatus

@Composable
fun IptvScreen(
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onPlayMovie: (id: String, ext: String, title: String) -> Unit,
    onOpenSeries: (seriesId: String, name: String) -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit = { _, _, _, _ -> },
) {
    val vm: IptvViewModel = hiltViewModel()
    val credentials by vm.credentials.collectAsStateWithLifecycle()

    if (credentials == null) {
        IptvLoginForm(vm)
    } else {
        IptvLoggedInBrowser(vm, onPlayChannel, onPlayMovie, onOpenSeries, onPlayCatchup)
    }
}

@Composable
private fun IptvLoggedInBrowser(
    vm: IptvViewModel,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onPlayMovie: (id: String, ext: String, title: String) -> Unit,
    onOpenSeries: (seriesId: String, name: String) -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
) {
    val selectedTab by vm.selectedTab.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        // Shared header (visible on every sub-tab) so Log out is reachable from Movies/Series too.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Live TV", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                ParentalLockButton(vm)
                TextButton(onClick = vm::logout) { Text("Log out") }
            }
        }
        TabRow(selectedTabIndex = selectedTab.ordinal) {
            Tab(
                selected = selectedTab == IptvTab.Live,
                onClick = { vm.selectTab(IptvTab.Live) },
                text = { Text("Live") },
            )
            Tab(
                selected = selectedTab == IptvTab.Movies,
                onClick = { vm.selectTab(IptvTab.Movies) },
                text = { Text("Movies") },
            )
            Tab(
                selected = selectedTab == IptvTab.Series,
                onClick = { vm.selectTab(IptvTab.Series) },
                text = { Text("Series") },
            )
        }
        when (selectedTab) {
            IptvTab.Live -> IptvChannelBrowser(vm, onPlayChannel, onPlayCatchup)
            IptvTab.Movies -> IptvMovieBrowser(vm, onPlayMovie)
            IptvTab.Series -> IptvSeriesBrowser(vm, onOpenSeries)
        }
    }
}

/**
 * Parental lock icon + its PIN dialog (Phase 6 slice). Three states, one icon: no PIN configured yet
 * (tap to set one up), PIN set and locked (tap to enter it, reveals is_adult movies for this session),
 * PIN set and unlocked (tap to immediately re-lock, no dialog needed).
 */
@Composable
private fun ParentalLockButton(vm: IptvViewModel) {
    val pin by vm.parentalPin.collectAsStateWithLifecycle()
    val unlocked by vm.isAdultContentUnlocked.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    IconButton(
        onClick = {
            if (pin != null && unlocked) vm.lockAdultContent() else showDialog = true
        },
    ) {
        Icon(
            if (pin != null && unlocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
            contentDescription = when {
                pin == null -> "Set up parental lock"
                unlocked -> "Lock adult content"
                else -> "Unlock adult content"
            },
        )
    }

    if (showDialog) {
        ParentalPinDialog(vm = vm, isSettingUp = pin == null, onDismiss = { showDialog = false })
    }
}

@Composable
private fun ParentalPinDialog(vm: IptvViewModel, isSettingUp: Boolean, onDismiss: () -> Unit) {
    var pinInput by remember { mutableStateOf("") }
    val error by vm.parentalError.collectAsStateWithLifecycle()
    val unlocked by vm.isAdultContentUnlocked.collectAsStateWithLifecycle()

    // Close automatically once an unlock attempt actually succeeds.
    if (!isSettingUp && unlocked) {
        onDismiss()
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isSettingUp) "Set a parental-lock PIN" else "Enter parental-lock PIN") },
        text = {
            Column {
                Text(
                    if (isSettingUp) {
                        "Movies/series marked adult-only will be hidden until this PIN is entered."
                    } else {
                        "Enter the PIN to reveal adult-only content for this session."
                    },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                    label = { Text("PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = !isSettingUp && error != null,
                    supportingText = if (!isSettingUp && error != null) {
                        { Text(error ?: "") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isSettingUp) {
                        vm.setParentalPin(pinInput)
                        onDismiss()
                    } else {
                        vm.unlockAdultContent(pinInput)
                    }
                },
                enabled = pinInput.length >= 4,
            ) { Text(if (isSettingUp) "Set PIN" else "Unlock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun IptvLoginForm(vm: IptvViewModel) {
    val isLoggingIn by vm.isLoggingIn.collectAsStateWithLifecycle()
    val loginError by vm.loginError.collectAsStateWithLifecycle()
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Live TV", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = server, onValueChange = { server = it },
            label = { Text("Server URL (e.g. http://host:8080)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = username, onValueChange = { username = it },
            label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { vm.login(server, username, password) },
            enabled = !isLoggingIn, modifier = Modifier.fillMaxWidth(),
        ) {
            if (isLoggingIn) CircularProgressIndicator(Modifier.size(20.dp)) else Text("Log in")
        }
        loginError?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun IptvChannelBrowser(
    vm: IptvViewModel,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedCategoryId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val channelState by vm.channelState.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val showFavorites by vm.showFavorites.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // A "★ Favorites" pseudo-category at the front, toggling the favorites-only view.
            item {
                FilterChip(
                    selected = showFavorites,
                    onClick = { vm.setShowFavorites(!showFavorites) },
                    label = { Text("★ Favorites") },
                )
            }
            items(categories, key = { it.id }) { category ->
                FilterChip(
                    selected = !showFavorites && category.id == selectedCategoryId,
                    onClick = {
                        vm.setShowFavorites(false)
                        vm.selectCategory(category.id)
                    },
                    label = { Text(category.name) },
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            if (showFavorites) {
                if (favorites.isEmpty()) {
                    Text("No favorites yet — tap the star on a channel.", Modifier.align(Alignment.Center))
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(favorites, key = { it.streamId }) { channel ->
                            ChannelRow(
                                channel = channel,
                                isFavorite = channel.streamId in favoriteIds,
                                onToggleFavorite = { vm.toggleFavorite(channel) },
                                onClick = { onPlayChannel(channel.streamId, channel.name) },
                                onWatchCatchup = { start, duration ->
                                    onPlayCatchup(channel.streamId, start, duration, "${channel.name} (catch-up)")
                                },
                            )
                        }
                    }
                }
            } else {
                when (val state = channelState) {
                    IptvListState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    IptvListState.Empty -> Text("No channels here.", Modifier.align(Alignment.Center))
                    is IptvListState.Error -> Column(Modifier.align(Alignment.Center)) {
                        Text(state.message)
                        TextButton(onClick = vm::retryChannels) { Text("Retry") }
                    }
                    is IptvListState.Content -> LazyColumn(Modifier.fillMaxSize()) {
                        items(state.channels, key = { it.streamId }) { channel ->
                            ChannelRow(
                                channel = channel,
                                isFavorite = channel.streamId in favoriteIds,
                                onToggleFavorite = { vm.toggleFavorite(channel) },
                                onClick = { onPlayChannel(channel.streamId, channel.name) },
                                onWatchCatchup = { start, duration ->
                                    onPlayCatchup(channel.streamId, start, duration, "${channel.name} (catch-up)")
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A catch-up time-offset preset: "watch from [offsetMinutes] minutes ago". */
private data class CatchupPreset(val label: String, val offsetMinutes: Int)

private val CATCHUP_PRESETS = listOf(
    CatchupPreset("30 min ago", 30),
    CatchupPreset("1 hour ago", 60),
    CatchupPreset("3 hours ago", 3 * 60),
    CatchupPreset("6 hours ago", 6 * 60),
    CatchupPreset("Yesterday, this time", 24 * 60),
)

/** Generous fixed playback window so catch-up isn't cut off early (no EPG program-boundary data is wired up yet). */
private const val CATCHUP_PLAYBACK_DURATION_MINUTES = 120

/** Only offer presets within the channel's actual archive retention window ([IptvChannel.tvArchiveDurationDays]). */
private fun catchupPresetsFor(retentionDays: Int): List<CatchupPreset> =
    CATCHUP_PRESETS.filter { it.offsetMinutes <= retentionDays * 24 * 60 }

@Composable
private fun ChannelRow(
    channel: IptvChannel,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    onWatchCatchup: (startUnixSeconds: Long, durationMinutes: Int) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.98f else 1f, label = "channelRowPressScale")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Rounded thumbnail + placeholder background, matching MovieCard/SeriesCard's convention
        // below -- a broken/missing channel logo (common on real portals) shows a plain tinted
        // square instead of empty space, same as the grid cards already do for posters.
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AsyncImage(
                model = channel.iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.size(12.dp))
        Text(channel.name, modifier = Modifier.weight(1f))
        if (channel.tvArchive && channel.tvArchiveDurationDays > 0) {
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.History, contentDescription = "Watch from earlier (catch-up)")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    catchupPresetsFor(channel.tvArchiveDurationDays).forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.label) },
                            onClick = {
                                menuExpanded = false
                                val startUnixSeconds = System.currentTimeMillis() / 1000 - preset.offsetMinutes * 60L
                                onWatchCatchup(startUnixSeconds, CATCHUP_PLAYBACK_DURATION_MINUTES)
                            },
                        )
                    }
                }
            }
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                tint = if (isFavorite) Color(0xFFFFC107) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun IptvMovieBrowser(
    vm: IptvViewModel,
    onPlayMovie: (id: String, ext: String, title: String) -> Unit,
) {
    val categories by vm.vodCategories.collectAsStateWithLifecycle()
    val selectedCategoryId by vm.selectedVodCategoryId.collectAsStateWithLifecycle()
    val movieState by vm.movieState.collectAsStateWithLifecycle()
    val downloadStatusByMovieId by vm.movieDownloadStatusByMovieId.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(categories, key = { it.id }) { category ->
                FilterChip(
                    selected = category.id == selectedCategoryId,
                    onClick = { vm.selectVodCategory(category.id) },
                    label = { Text(category.name) },
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            when (val state = movieState) {
                MovieGridState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                MovieGridState.Empty -> Text("No movies here.", Modifier.align(Alignment.Center))
                is MovieGridState.Error -> Column(Modifier.align(Alignment.Center)) {
                    Text(state.message)
                    TextButton(onClick = vm::retryMovies) { Text("Retry") }
                }
                is MovieGridState.Content -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.movies, key = { it.streamId }) { movie ->
                        MovieCard(
                            movie = movie,
                            downloadStatus = downloadStatusByMovieId[movie.streamId],
                            onDownload = { vm.downloadMovie(movie) },
                            onClick = { onPlayMovie(movie.streamId, movie.containerExtension, movie.name) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IptvSeriesBrowser(
    vm: IptvViewModel,
    onOpenSeries: (seriesId: String, name: String) -> Unit,
) {
    val categories by vm.seriesCategories.collectAsStateWithLifecycle()
    val selectedCategoryId by vm.selectedSeriesCategoryId.collectAsStateWithLifecycle()
    val seriesState by vm.seriesState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(categories, key = { it.id }) { category ->
                FilterChip(
                    selected = category.id == selectedCategoryId,
                    onClick = { vm.selectSeriesCategory(category.id) },
                    label = { Text(category.name) },
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            when (val state = seriesState) {
                SeriesGridState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                SeriesGridState.Empty -> Text("No series here.", Modifier.align(Alignment.Center))
                is SeriesGridState.Error -> Column(Modifier.align(Alignment.Center)) {
                    Text(state.message)
                    TextButton(onClick = vm::retrySeries) { Text("Retry") }
                }
                is SeriesGridState.Content -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.series, key = { it.seriesId }) { series ->
                        SeriesCard(series) { onOpenSeries(series.seriesId, series.name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesCard(series: IptvSeries, onClick: () -> Unit) {
    // A series itself isn't one playable/downloadable stream -- only its episodes are (download
    // lives on EpisodeRow in the series detail screen instead).
    PosterCard(imageUrl = series.coverUrl, title = series.name, onClick = onClick)
}

@Composable
private fun MovieCard(
    movie: IptvMovie,
    downloadStatus: DownloadStatus?,
    onDownload: () -> Unit,
    onClick: () -> Unit,
) {
    PosterCard(
        imageUrl = movie.iconUrl,
        title = movie.name,
        onClick = onClick,
        downloadStatus = downloadStatus,
        onDownload = onDownload,
    )
}

/**
 * A poster tile with the title overlaid on a bottom gradient scrim, not captioned below it -- the
 * signature OTT-app motif (Netflix/Prime-style) so a title reads clearly over any poster art without
 * a separate text row eating vertical space in the grid. A subtle press-scale (in addition to the
 * platform ripple) adds tactile feedback matching the design system's "Motion-Driven" pairing with
 * Dark Mode (OLED).
 *
 * [downloadStatus]/[onDownload] are optional (a series poster isn't itself one downloadable stream --
 * only its episodes are, see [SeriesCard]'s call site): when [onDownload] is non-null, a small status
 * button appears in the top-right corner.
 */
@Composable
private fun PosterCard(
    imageUrl: String?,
    title: String,
    onClick: () -> Unit,
    downloadStatus: DownloadStatus? = null,
    onDownload: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.96f else 1f, label = "posterPressScale")

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick),
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .align(Alignment.BottomStart)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
        )
        Text(
            title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        )
        if (onDownload != null) {
            // Slightly wider than a plain icon badge so a 3-digit "100%" fits comfortably once a
            // Running download reports a known fraction.
            IconButton(
                onClick = onDownload,
                // Queued/Running stays clickable (harmless re-tap just re-enqueues), matching the
                // main :player's own download button not disabling mid-flight either.
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                when {
                    downloadStatus == null || downloadStatus is DownloadStatus.Failed ->
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = if (downloadStatus is DownloadStatus.Failed) {
                                "Download failed, tap to retry"
                            } else {
                                "Download"
                            },
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    downloadStatus is DownloadStatus.Running && downloadStatus.fractionComplete != null ->
                        // fractionComplete is declared in :feature-downloads, so Kotlin won't smart-cast
                        // it to non-null across the module boundary even after the != null check above --
                        // !! is safe here regardless (we just checked it).
                        Text(
                            "${(downloadStatus.fractionComplete!! * 100).toInt()}%",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    downloadStatus == DownloadStatus.Queued || downloadStatus is DownloadStatus.Running ->
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    downloadStatus == DownloadStatus.Succeeded ->
                        Icon(
                            Icons.Filled.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                }
            }
        }
    }
}

package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the Catch Up screen (redesign T16): the live catalog filtered to channels advertising
 * archive/replay support (`tv_archive`).
 */
@HiltViewModel
class IptvCatchUpViewModel @Inject constructor(
    private val repository: IptvCatalogRepository,
) : ViewModel() {

    private val _archiveChannels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val archiveChannels: StateFlow<List<IptvChannel>> = _archiveChannels.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        load()
    }

    fun retry() = load()

    /** Pull-to-refresh: force-reloads the catalog so newly-archive-enabled channels appear. */
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            runCatching { repository.liveCatalog(force = true) }.fold(
                onSuccess = { catalog ->
                    _archiveChannels.value = catalog.channels.filter { it.tvArchive && it.tvArchiveDurationDays > 0 }
                    _error.value = null
                },
                onFailure = { /* keep current list on a refresh failure */ },
            )
            _isRefreshing.value = false
        }
    }

    private fun load() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            runCatching { repository.liveCatalog() }.fold(
                onSuccess = { catalog ->
                    _archiveChannels.value =
                        catalog.channels.filter { it.tvArchive && it.tvArchiveDurationDays > 0 }
                },
                onFailure = { _error.value = "Couldn't load channels. Tap to retry." },
            )
            _isLoading.value = false
        }
    }
}

/** Catch Up (redesign T16): channels with replay support → preset picker → catch-up playback. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvCatchUpScreen(
    onBack: () -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
) {
    val vm: IptvCatchUpViewModel = hiltViewModel()
    val channels by vm.archiveChannels.collectAsStateWithLifecycle()
    val isLoading by vm.isLoading.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = IptvPalette.TextPrimary)
                }
                NourTubeLogo()
                Spacer(Modifier.width(8.dp))
                Text(
                    "Catch Up",
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            when {
                isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
                error != null -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Text(error.orEmpty(), color = IptvPalette.TextPrimary)
                    Spacer(Modifier.height(12.dp))
                    IptvPrimaryButton("Retry", onClick = vm::retry)
                }
                channels.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Your portal doesn't advertise catch-up on any channel.",
                        color = IptvPalette.TextSecondary,
                    )
                }
                else -> PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = vm::refresh) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(channels, key = { it.streamId }) { channel ->
                            CatchUpChannelRow(
                                channel = channel,
                                onPick = { start, duration ->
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

@Composable
private fun CatchUpChannelRow(
    channel: IptvChannel,
    onPick: (startUnixSeconds: Long, durationMinutes: Int) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { menuExpanded = true }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(IptvPalette.CardWhite),
            ) {
                AsyncImage(
                    model = channel.iconUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = channel.name,
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${channel.tvArchiveDurationDays} days available",
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        CatchupPresetMenu(
            expanded = menuExpanded,
            retentionDays = channel.tvArchiveDurationDays,
            onDismiss = { menuExpanded = false },
            onPick = onPick,
        )
    }
}

package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import javax.inject.Inject

/**
 * Pure multi-screen slot state (redesign T15): 4 fixed slots (null = empty) and which one owns the
 * audio. Removing the focused slot moves focus to the first remaining channel (or slot 0).
 */
data class MultiScreenSlots(
    val slots: List<IptvChannel?> = listOf(null, null, null, null),
    val focusedIndex: Int = 0,
) {
    fun withChannel(index: Int, channel: IptvChannel): MultiScreenSlots {
        if (index !in slots.indices) return this
        return copy(slots = slots.toMutableList().also { it[index] = channel })
    }

    fun without(index: Int): MultiScreenSlots {
        if (index !in slots.indices) return this
        val newSlots = slots.toMutableList().also { it[index] = null }
        val newFocus = if (index == focusedIndex) {
            newSlots.indexOfFirst { it != null }.takeIf { it >= 0 } ?: 0
        } else {
            focusedIndex
        }
        return MultiScreenSlots(newSlots, newFocus)
    }

    fun focused(index: Int): MultiScreenSlots =
        if (index in slots.indices && slots[index] != null) copy(focusedIndex = index) else this
}

/** Backs the multi-screen grid: slot assignment, audio focus, and the channel picker's list. */
@HiltViewModel
class IptvMultiScreenViewModel @Inject constructor(
    repository: IptvCatalogRepository,
    credentialStore: IptvCredentialStore,
) : ViewModel() {

    private val _slots = MutableStateFlow(MultiScreenSlots())
    val slots: StateFlow<MultiScreenSlots> = _slots.asStateFlow()

    private val _pickerChannels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val pickerChannels: StateFlow<List<IptvChannel>> = _pickerChannels.asStateFlow()

    private val credentials: StateFlow<IptvCredentials?> = credentialStore.credentials
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            _pickerChannels.value = runCatching { repository.liveCatalog().channels }.getOrDefault(emptyList())
        }
    }

    fun assign(index: Int, channel: IptvChannel) {
        _slots.value = _slots.value.withChannel(index, channel).focused(index)
    }

    fun remove(index: Int) {
        _slots.value = _slots.value.without(index)
    }

    fun focus(index: Int) {
        _slots.value = _slots.value.focused(index)
    }

    /** The playable URL for [channel], or null before credentials load. */
    fun streamUrl(channel: IptvChannel): String? =
        credentials.value?.let { xtreamLiveStreamUrl(it, channel.streamId) }
}

/**
 * Multi-Screen (redesign T15): up to 4 live channels at once — 2×2 in landscape, stacked in
 * portrait. Tap a cell = audio focus (red border, others muted); long-press = remove; empty cell =
 * "+" opens a searchable channel picker. Each cell owns an independent libVLC player, created and
 * released with the cell.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvMultiScreen(onBack: () -> Unit) {
    val vm: IptvMultiScreenViewModel = hiltViewModel()
    val slots by vm.slots.collectAsStateWithLifecycle()
    val pickerChannels by vm.pickerChannels.collectAsStateWithLifecycle()
    var pickerForSlot by remember { mutableStateOf<Int?>(null) }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = IptvPalette.TextPrimary)
                }
                NourTubeLogo()
                Spacer(Modifier.width(8.dp))
                Text(
                    "Multi-Screen",
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "Playing many streams is heavy on your device",
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
                val isWide = maxWidth > maxHeight
                @Composable
                fun cell(index: Int, modifier: Modifier) {
                    MultiScreenCell(
                        vm = vm,
                        channel = slots.slots[index],
                        isFocused = slots.focusedIndex == index && slots.slots[index] != null,
                        onTap = {
                            if (slots.slots[index] == null) pickerForSlot = index else vm.focus(index)
                        },
                        onLongPress = { vm.remove(index) },
                        modifier = modifier,
                    )
                }
                if (isWide) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.weight(1f)) {
                            cell(0, Modifier.weight(1f).fillMaxSize().padding(3.dp))
                            cell(1, Modifier.weight(1f).fillMaxSize().padding(3.dp))
                        }
                        Row(Modifier.weight(1f)) {
                            cell(2, Modifier.weight(1f).fillMaxSize().padding(3.dp))
                            cell(3, Modifier.weight(1f).fillMaxSize().padding(3.dp))
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        cell(0, Modifier.weight(1f).fillMaxWidth().padding(3.dp))
                        cell(1, Modifier.weight(1f).fillMaxWidth().padding(3.dp))
                        cell(2, Modifier.weight(1f).fillMaxWidth().padding(3.dp))
                        cell(3, Modifier.weight(1f).fillMaxWidth().padding(3.dp))
                    }
                }
            }
        }
    }

    pickerForSlot?.let { slotIndex ->
        var pickerQuery by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { pickerForSlot = null }) {
            OutlinedTextField(
                value = pickerQuery,
                onValueChange = { pickerQuery = it },
                placeholder = { Text("Search channels") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            LazyColumn {
                items(filterByQuery(pickerChannels, pickerQuery) { it.name }, key = { it.streamId }) { channel ->
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vm.assign(slotIndex, channel)
                                pickerForSlot = null
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

/** libVLC state of one grid cell, kept tiny: buffering spinner, error retry, playing. */
private enum class CellStatus { Buffering, Playing, Error }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MultiScreenCell(
    vm: IptvMultiScreenViewModel,
    channel: IptvChannel?,
    isFocused: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black)
            .border(
                width = 2.dp,
                color = if (isFocused) IptvPalette.AccentRed else IptvPalette.CardWhite,
                shape = RoundedCornerShape(10.dp),
            )
            .combinedClickable(onClick = onTap, onLongClick = onLongPress),
    ) {
        if (channel == null) {
            Icon(
                Icons.Filled.Add,
                contentDescription = "Add a channel",
                tint = IptvPalette.TextSecondary,
                modifier = Modifier.align(Alignment.Center).size(36.dp),
            )
        } else {
            // key() so swapping the channel disposes the old player and builds a fresh one.
            key(channel.streamId) {
                CellPlayer(vm = vm, channel = channel, isFocused = isFocused)
            }
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CellPlayer(
    vm: IptvMultiScreenViewModel,
    channel: IptvChannel,
    isFocused: Boolean,
) {
    val context = LocalContext.current
    val libVLC = remember {
        LibVLC(context, arrayListOf("--network-caching=1500", "--drop-late-frames", "--skip-frames"))
    }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }
    var status by remember { mutableStateOf(CellStatus.Buffering) }
    var retryToken by remember { mutableStateOf(0) }

    // Focus drives audio: only the focused cell is audible. Re-applied on every Playing event too,
    // because libVLC can reset the volume when new media opens.
    fun applyVolume() {
        mediaPlayer.volume = if (isFocused) 100 else 0
    }

    DisposableEffect(Unit) {
        // TextureView rendering, same rationale as IptvPlayerScreen's record fix — and multiple
        // SurfaceViews in one window stack/z-fight badly, which a 4-cell grid would hit head-on.
        mediaPlayer.attachViews(videoLayout, null, false, true)
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    status = CellStatus.Playing
                    applyVolume()
                }
                MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached ->
                    status = CellStatus.Error
            }
        }
        onDispose {
            mediaPlayer.setEventListener(null)
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            libVLC.release()
        }
    }

    LaunchedEffect(channel.streamId, retryToken) {
        val url = vm.streamUrl(channel) ?: return@LaunchedEffect
        status = CellStatus.Buffering
        val media = Media(libVLC, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            addOption(":http-user-agent=IPTVSmartersPro")
        }
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
    }

    // Re-apply audio focus whenever it changes (not only on Playing).
    DisposableEffect(isFocused) {
        applyVolume()
        onDispose { }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())
        when (status) {
            CellStatus.Buffering -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(24.dp),
                color = IptvPalette.AccentRed,
                strokeWidth = 2.dp,
            )
            CellStatus.Error -> IconButton(
                onClick = { retryToken++ },
                modifier = Modifier.align(Alignment.Center),
            ) {
                Icon(Icons.Filled.Refresh, "Retry this channel", tint = IptvPalette.AccentRed)
            }
            CellStatus.Playing -> Unit
        }
    }
}

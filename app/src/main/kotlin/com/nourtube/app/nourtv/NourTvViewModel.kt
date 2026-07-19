package com.nourtube.app.nourtv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvChannel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The channel pane's state for the currently open section. */
sealed interface NourTvChannelsState {
    data object Loading : NourTvChannelsState
    data class Content(val channels: List<IptvChannel>) : NourTvChannelsState
    data class Error(val message: String) : NourTvChannelsState
}

/** Special section ids for the two local walls (not iptv-org playlists). */
const val NOUR_TV_FAVORITES_ID = "__favorites__"
const val NOUR_TV_RECENTS_ID = "__recents__"

/**
 * Backs the Nour TV tab (Round 16): a wall of free-playlist section doors → a channel grid per
 * section → the existing IPTV player (direct-URL kind). No login anywhere.
 */
@HiltViewModel
class NourTvViewModel @Inject constructor(
    private val repository: NourTvRepository,
    private val store: NourTvStore,
) : ViewModel() {

    val sections: List<NourTvSection> = repository.sections

    val favoriteUrls: StateFlow<Set<String>> = store.favoriteUrls
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val favorites: StateFlow<List<IptvChannel>> = store.favorites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recents: StateFlow<List<IptvChannel>> = store.recents
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The open section's id, or null while on the section wall. */
    private val _openSectionId = MutableStateFlow<String?>(null)
    val openSectionId: StateFlow<String?> = _openSectionId.asStateFlow()

    private val _channelsState = MutableStateFlow<NourTvChannelsState>(NourTvChannelsState.Loading)
    val channelsState: StateFlow<NourTvChannelsState> = _channelsState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private var loadJob: Job? = null

    fun openSection(sectionId: String) {
        _openSectionId.value = sectionId
        load(sectionId, force = false)
    }

    fun closeSection() {
        loadJob?.cancel()
        _openSectionId.value = null
    }

    fun refresh() {
        val id = _openSectionId.value ?: return
        _isRefreshing.value = true
        load(id, force = true)
    }

    fun retry() {
        val id = _openSectionId.value ?: return
        load(id, force = true)
    }

    private fun load(sectionId: String, force: Boolean) {
        loadJob?.cancel()
        // The local walls are instant reads of the stores — no network, no Loading flash needed
        // beyond the first frame.
        loadJob = viewModelScope.launch {
            if (sectionId == NOUR_TV_FAVORITES_ID || sectionId == NOUR_TV_RECENTS_ID) {
                val flow = if (sectionId == NOUR_TV_FAVORITES_ID) store.favorites else store.recents
                flow.collect { list ->
                    _isRefreshing.value = false
                    _channelsState.value = NourTvChannelsState.Content(list)
                }
            } else {
                if (!force) _channelsState.value = NourTvChannelsState.Loading
                val channels = runCatching { repository.channels(sectionId, force) }.getOrDefault(emptyList())
                _isRefreshing.value = false
                _channelsState.value = if (channels.isEmpty()) {
                    NourTvChannelsState.Error(
                        "Couldn't load this list. Free public playlists come and go — check your " +
                            "connection and try again.",
                    )
                } else {
                    NourTvChannelsState.Content(channels)
                }
            }
        }
    }

    fun toggleFavorite(channel: IptvChannel) {
        viewModelScope.launch { store.toggleFavorite(channel) }
    }

    /** Remember the channel on the Recents wall; called when the user opens it in the player. */
    fun recordWatched(channel: IptvChannel) {
        viewModelScope.launch { store.recordWatched(channel) }
    }
}

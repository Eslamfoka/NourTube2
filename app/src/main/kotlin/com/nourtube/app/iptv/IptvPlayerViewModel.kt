package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Backs the dedicated libVLC IPTV player (Phase 1, generalized in Phase 2 to live/movie/series). It
 * does not hold the native player (that lives in the composable, tied to composition) — it only
 * rebuilds the stream's playable URL from the persisted credentials + the `kind`/`id`/`ext` nav args,
 * so the full URL never has to be passed through the navigation route.
 */
@HiltViewModel
class IptvPlayerViewModel @Inject constructor(
    credentialStore: IptvCredentialStore,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** One of "live" | "movie" | "series" -- see [iptvPlayerRoute][com.nourtube.app.iptvPlayerRoute]. */
    private val kind: String = checkNotNull(savedStateHandle["kind"]) { "kind nav arg missing" }
    private val id: String = checkNotNull(savedStateHandle["id"]) { "id nav arg missing" }
    private val ext: String = savedStateHandle["ext"] ?: "ts"

    // AndroidX Navigation already URI-decodes route args before they reach SavedStateHandle
    // (see ChannelViewModel), so decoding again would corrupt a title with a literal '+' and
    // throw on a literal '%'. Read it as-is.
    val title: String = savedStateHandle["title"] ?: ""

    /** The playable URL for this [kind] of content, or null until (or unless) credentials are available. */
    val streamUrl: StateFlow<String?> = credentialStore.credentials
        .map { creds ->
            creds?.let {
                when (kind) {
                    "movie" -> xtreamMovieUrl(it, id, ext)
                    "series" -> xtreamSeriesEpisodeUrl(it, id, ext)
                    else -> xtreamLiveStreamUrl(it, id) // "live"
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

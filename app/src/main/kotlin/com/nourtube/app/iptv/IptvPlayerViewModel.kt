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

    /** One of "live" | "movie" | "series" | "catchup" -- see [iptvPlayerRoute][com.nourtube.app.iptvPlayerRoute]. */
    private val kind: String = checkNotNull(savedStateHandle["kind"]) { "kind nav arg missing" }
    private val id: String = checkNotNull(savedStateHandle["id"]) { "id nav arg missing" }
    private val ext: String = savedStateHandle["ext"] ?: "ts"

    // AndroidX Navigation already URI-decodes route args before they reach SavedStateHandle
    // (see ChannelViewModel), so decoding again would corrupt a title with a literal '+' and
    // throw on a literal '%'. Read it as-is.
    val title: String = savedStateHandle["title"] ?: ""

    /**
     * Only a genuinely live channel reaching [org.videolan.libvlc.MediaPlayer.Event.EndReached]
     * unexpectedly is a failure -- a movie, episode, or catch-up window finishing is normal completion
     * (see [IptvPlayerScreen][com.nourtube.app.iptv.IptvPlayerScreen]'s handling of that event).
     */
    val isLiveChannel: Boolean = kind == "live"

    /** The playable URL for this [kind] of content, or null until (or unless) credentials are available. */
    val streamUrl: StateFlow<String?> = credentialStore.credentials
        .map { creds ->
            creds?.let {
                when (kind) {
                    "movie" -> xtreamMovieUrl(it, id, ext)
                    "series" -> xtreamSeriesEpisodeUrl(it, id, ext)
                    "catchup" -> catchupUrlFromEncodedId(it)
                    else -> xtreamLiveStreamUrl(it, id) // "live"
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Catch-up's `id` nav arg packs `streamId_startUnixSeconds_durationMinutes` (rather than adding
     * new route path/query segments every other kind would have to carry too -- see
     * [iptvPlayerRoute][com.nourtube.app.iptvPlayerRoute]'s KDoc).
     */
    private fun catchupUrlFromEncodedId(creds: IptvCredentials): String {
        val parts = id.split("_")
        val streamId = parts.getOrNull(0) ?: id
        val start = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val durationMinutes = parts.getOrNull(2)?.toIntOrNull() ?: 60
        return xtreamCatchupUrl(creds, streamId, start, durationMinutes, ext)
    }
}

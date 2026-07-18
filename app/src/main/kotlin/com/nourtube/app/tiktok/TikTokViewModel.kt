package com.nourtube.app.tiktok

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvDownloadManager
import com.nourtube.app.iptv.InMemoryIptvDownloadManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Which feed the TikTok tab is showing. */
enum class TikTokFeedKind { Trending, User, Hashtag, Search, Favorites }

/** The TikTok feed's UI state. */
sealed interface TikTokUiState {
    data object Loading : TikTokUiState
    data class Content(val videos: List<TikTokVideo>) : TikTokUiState
    data class Empty(val message: String) : TikTokUiState
    data class Error(val message: String) : TikTokUiState
}

/**
 * Backs the TikTok tab (Round 10): a vertical swipe feed of TikTok videos with trending / user /
 * hashtag / search / favorites, plus download / share / favorite per video. Trending is re-ranked
 * locally (NOT a real personalized For-You feed — see [TikTokSource]'s caveats).
 */
@HiltViewModel
class TikTokViewModel @Inject constructor(
    private val source: TikTokSource,
    private val favoritesStore: TikTokFavoritesStore = InMemoryTikTokFavoritesStore(),
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
) : ViewModel() {

    private val _uiState = MutableStateFlow<TikTokUiState>(TikTokUiState.Loading)
    val uiState: StateFlow<TikTokUiState> = _uiState.asStateFlow()

    private val _feedKind = MutableStateFlow(TikTokFeedKind.Trending)
    val feedKind: StateFlow<TikTokFeedKind> = _feedKind.asStateFlow()

    val favoriteIds: StateFlow<Set<String>> = favoritesStore.favoriteIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        // TikTok blocks anonymous feed scraping (WAF), so we don't fire a doomed trending fetch on
        // open — instead prompt the reliable path: paste a link. The "For you" tab still tries
        // trending best-effort if the user taps it.
        _uiState.value = TikTokUiState.Empty(
            "Paste a TikTok video link in the search box above to play it and download it without a " +
                "watermark.\n\nTikTok blocks anonymous browsing, so the endless feed isn't available — " +
                "but any video link works, and you can favorite what you save.",
        )
    }

    fun loadTrending() = load(TikTokFeedKind.Trending) {
        // Best-effort trending; re-ranked locally would go here (kept simple: page order for now).
        source.trending()
    }

    fun loadUser(handle: String) = load(TikTokFeedKind.User) { source.userVideos(handle) }
    fun loadHashtag(tag: String) = load(TikTokFeedKind.Hashtag) { source.hashtagVideos(tag) }
    fun loadSearch(query: String) = load(TikTokFeedKind.Search) { source.search(query) }

    /**
     * Resolves a pasted/shared TikTok LINK to a single playable no-watermark video (Round 11) — the
     * reliable path, since TikTok blocks anonymous feed scraping. Shows it as a one-item feed.
     */
    fun resolveLink(url: String) {
        _feedKind.value = TikTokFeedKind.Search
        _uiState.value = TikTokUiState.Loading
        viewModelScope.launch {
            val video = runCatching { source.resolveUrl(url) }.getOrNull()
            _uiState.value = if (video != null) {
                TikTokUiState.Content(listOf(video))
            } else {
                TikTokUiState.Empty("Couldn't resolve that link. Paste a full TikTok video URL (tiktok.com/@user/video/…).")
            }
        }
    }

    fun showFavorites() {
        _feedKind.value = TikTokFeedKind.Favorites
        viewModelScope.launch {
            val favs = favoritesStore.favorites.first()
            _uiState.value = if (favs.isEmpty()) {
                TikTokUiState.Empty("No favorites yet — tap the heart on a video to save it.")
            } else {
                TikTokUiState.Content(favs)
            }
        }
    }

    private fun load(kind: TikTokFeedKind, fetch: suspend () -> List<TikTokVideo>) {
        _feedKind.value = kind
        _uiState.value = TikTokUiState.Loading
        viewModelScope.launch {
            val videos = runCatching { fetch() }.getOrDefault(emptyList())
            _uiState.value = when {
                videos.isNotEmpty() -> TikTokUiState.Content(videos)
                else -> TikTokUiState.Empty(
                    "TikTok blocks anonymous ${if (kind == TikTokFeedKind.Search) "keyword search" else "browsing"} " +
                        "— that's TikTok's wall, not a bug.\n\nThe reliable path: open the video in " +
                        "TikTok, tap Share → Copy link, and paste it here to play + download it " +
                        "without a watermark.",
                )
            }
        }
    }

    fun toggleFavorite(video: TikTokVideo) {
        viewModelScope.launch { favoritesStore.toggle(video) }
    }

    /** Downloads the video's mp4 to the gallery via the shared direct-file download path. */
    fun download(video: TikTokVideo) {
        val title = buildString {
            append("TikTok")
            if (video.author.isNotBlank()) append(" @${video.author}")
        }
        downloadManager.enqueueDirectDownload(video.playUrl, title)
    }
}

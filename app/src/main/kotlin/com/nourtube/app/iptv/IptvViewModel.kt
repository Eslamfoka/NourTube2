package com.nourtube.app.iptv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.feature.downloads.DownloadStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The channel-list UI state for the currently selected category. */
sealed interface IptvListState {
    data object Loading : IptvListState
    data class Content(val channels: List<IptvChannel>) : IptvListState
    data object Empty : IptvListState
    data class Error(val message: String) : IptvListState
}

/** The movie-grid UI state for the currently selected VOD category. Mirrors [IptvListState]. */
sealed interface MovieGridState {
    data object Loading : MovieGridState
    data class Content(val movies: List<IptvMovie>) : MovieGridState
    data object Empty : MovieGridState
    data class Error(val message: String) : MovieGridState
}

/** The series-grid UI state for the currently selected Series category. Mirrors [MovieGridState]. */
sealed interface SeriesGridState {
    data object Loading : SeriesGridState
    data class Content(val series: List<IptvSeries>) : SeriesGridState
    data object Empty : SeriesGridState
    data class Error(val message: String) : SeriesGridState
}

/** The IPTV tab's top-level switcher: Live TV, Movies (VOD), or Series. */
enum class IptvTab { Live, Movies, Series }

/**
 * Backs the Live TV tab (Phase 1). Owns the Xtream login flow, the persisted [IptvCredentials], and
 * the live category/channel listings. A selected channel is played by navigating to the dedicated
 * libVLC player route (the UI passes the channel's streamId + name); this ViewModel no longer routes
 * playback through the ExoPlayer path.
 *
 * Phase 2 adds the Movies (VOD) tab: [vodCategories]/[selectedVodCategoryId]/[movieState] mirror the
 * live category/channel flow above, lazily loaded the first time the Movies tab becomes active.
 */
@HiltViewModel
class IptvViewModel @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    private val credentialStore: IptvCredentialStore,
    private val favoritesStore: IptvFavoritesStore = InMemoryIptvFavoritesStore(),
    private val parentalStore: IptvParentalStore = InMemoryIptvParentalStore(),
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
) : ViewModel() {

    val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The favorited live channels (persisted), shown across categories when [showFavorites] is on. */
    val favorites: StateFlow<List<IptvChannel>> =
        favoritesStore.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Favorite stream ids, for the star toggle state on each channel row. */
    val favoriteIds: StateFlow<Set<String>> = favorites
        .map { list -> list.map { it.streamId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _showFavorites = MutableStateFlow(false)
    val showFavorites: StateFlow<Boolean> = _showFavorites.asStateFlow()

    fun setShowFavorites(show: Boolean) { _showFavorites.value = show }

    /** Add/remove [channel] from favorites (persisted). */
    fun toggleFavorite(channel: IptvChannel) {
        viewModelScope.launch { favoritesStore.toggle(channel) }
    }

    /** The configured parental-lock PIN (device-wide), or null if parental lock isn't set up. */
    val parentalPin: StateFlow<String?> =
        parentalStore.pin.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True once the correct PIN has been entered this session (resets on [logout] and process death). */
    private val _adultContentUnlocked = MutableStateFlow(false)
    val isAdultContentUnlocked: StateFlow<Boolean> = _adultContentUnlocked.asStateFlow()

    /** Set by a failed [unlockAdultContent] attempt, for the PIN dialog to surface; cleared on success. */
    private val _parentalError = MutableStateFlow<String?>(null)
    val parentalError: StateFlow<String?> = _parentalError.asStateFlow()

    /** Configures (or replaces) the device's parental-lock PIN. */
    fun setParentalPin(pin: String) {
        viewModelScope.launch { parentalStore.setPin(pin) }
    }

    /** Turns parental lock back off entirely (no more PIN configured -> nothing gets hidden). */
    fun clearParentalPin() {
        viewModelScope.launch {
            parentalStore.clearPin()
            _adultContentUnlocked.value = false
            reapplyMovieFilter()
        }
    }

    /** Checks [pin] against the configured PIN; on success, reveals is_adult movies for this session. */
    fun unlockAdultContent(pin: String) {
        viewModelScope.launch {
            if (parentalStore.pin.first() == pin) {
                _adultContentUnlocked.value = true
                _parentalError.value = null
                reapplyMovieFilter()
            } else {
                _parentalError.value = "Incorrect PIN"
            }
        }
    }

    /** Re-hides is_adult movies for the rest of this session (until [unlockAdultContent] again). */
    fun lockAdultContent() {
        _adultContentUnlocked.value = false
        reapplyMovieFilter()
    }

    private val _isLoggingIn = MutableStateFlow(false)
    val isLoggingIn: StateFlow<Boolean> = _isLoggingIn.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _categories = MutableStateFlow<List<IptvCategory>>(emptyList())
    val categories: StateFlow<List<IptvCategory>> = _categories.asStateFlow()

    private val _selectedCategoryId = MutableStateFlow<String?>(null)
    val selectedCategoryId: StateFlow<String?> = _selectedCategoryId.asStateFlow()

    private val _channelState = MutableStateFlow<IptvListState>(IptvListState.Loading)
    val channelState: StateFlow<IptvListState> = _channelState.asStateFlow()

    private var channelLoadJob: Job? = null

    private val _selectedTab = MutableStateFlow(IptvTab.Live)
    val selectedTab: StateFlow<IptvTab> = _selectedTab.asStateFlow()

    private val _vodCategories = MutableStateFlow<List<IptvCategory>>(emptyList())
    val vodCategories: StateFlow<List<IptvCategory>> = _vodCategories.asStateFlow()

    private val _selectedVodCategoryId = MutableStateFlow<String?>(null)
    val selectedVodCategoryId: StateFlow<String?> = _selectedVodCategoryId.asStateFlow()

    private val _movieState = MutableStateFlow<MovieGridState>(MovieGridState.Loading)
    val movieState: StateFlow<MovieGridState> = _movieState.asStateFlow()

    private var movieLoadJob: Job? = null

    private val _seriesCategories = MutableStateFlow<List<IptvCategory>>(emptyList())
    val seriesCategories: StateFlow<List<IptvCategory>> = _seriesCategories.asStateFlow()

    private val _selectedSeriesCategoryId = MutableStateFlow<String?>(null)
    val selectedSeriesCategoryId: StateFlow<String?> = _selectedSeriesCategoryId.asStateFlow()

    private val _seriesState = MutableStateFlow<SeriesGridState>(SeriesGridState.Loading)
    val seriesState: StateFlow<SeriesGridState> = _seriesState.asStateFlow()

    private var seriesLoadJob: Job? = null

    init {
        // Load categories once whenever we become logged in (launch with saved creds, or right after
        // a successful login persists them). The collect is itself the subscriber that starts the
        // WhileSubscribed credentials flow.
        viewModelScope.launch {
            credentials.collect { creds ->
                if (creds != null && _categories.value.isEmpty()) loadCategories(creds)
            }
        }
    }

    fun login(server: String, username: String, password: String) {
        if (_isLoggingIn.value) return
        val normalizedServer = normalizeIptvServerUrl(server)
        if (normalizedServer.isBlank() || username.isBlank() || password.isBlank()) {
            _loginError.value = "Enter your server URL, username and password."
            return
        }
        val creds = IptvCredentials(normalizedServer, username.trim(), password)
        viewModelScope.launch {
            _isLoggingIn.value = true
            _loginError.value = null
            val workingCreds = attemptLoginWithHttpFallback(creds)
            if (workingCreds != null) {
                credentialStore.save(workingCreds) // credentials flow re-emits; init loads categories
                // Best-effort: the home footer's expiration/username. A failure here must never
                // fail an otherwise-successful login.
                runCatching { sourceFactory.create(workingCreds).accountInfo() }.getOrNull()
                    ?.let { credentialStore.saveAccountInfo(it) }
            } else {
                _loginError.value = "Login failed — check the server URL, username and password."
            }
            _isLoggingIn.value = false
        }
    }

    /**
     * Tries [creds] as given; if that fails and the server URL is `https://`, retries once against
     * the `http://` equivalent before giving up. Many Xtream portals never terminate TLS at all, so a
     * user typing `https://` against an HTTP-only portal is a common trap, not a rare edge case
     * (confirmed on-device: a valid, active account failed login purely because of this). Returns the
     * credentials that actually worked -- possibly the http:// fallback, so it's what gets persisted
     * and the user never has to retype -- or null if both attempts failed.
     */
    private suspend fun attemptLoginWithHttpFallback(creds: IptvCredentials): IptvCredentials? {
        if (runCatching { sourceFactory.create(creds).login() }.getOrDefault(false)) return creds
        if (!creds.serverUrl.startsWith("https://")) return null
        val httpCreds = creds.copy(serverUrl = "http://" + creds.serverUrl.removePrefix("https://"))
        return if (runCatching { sourceFactory.create(httpCreds).login() }.getOrDefault(false)) httpCreds else null
    }

    fun logout() {
        viewModelScope.launch {
            channelLoadJob?.cancel()
            movieLoadJob?.cancel()
            credentialStore.clear()
            _categories.value = emptyList()
            _channelState.value = IptvListState.Loading
            _selectedCategoryId.value = null
            _loginError.value = null
            _selectedTab.value = IptvTab.Live
            _vodCategories.value = emptyList()
            _movieState.value = MovieGridState.Loading
            _selectedVodCategoryId.value = null
            seriesLoadJob?.cancel()
            _seriesCategories.value = emptyList()
            _seriesState.value = SeriesGridState.Loading
            _selectedSeriesCategoryId.value = null
            _showFavorites.value = false
            // Re-lock for the next session; the PIN itself is a device setting, not per-account, so it
            // stays configured across logout (matches how the PIN survives an app restart too).
            _adultContentUnlocked.value = false
            lastRawMovies = emptyList()
        }
    }

    /** Switch the active sub-tab; lazily kicks off the VOD/Series category loads the first time each is selected. */
    fun selectTab(tab: IptvTab) {
        _selectedTab.value = tab
        val creds = credentials.value ?: return
        if (tab == IptvTab.Movies && _vodCategories.value.isEmpty()) loadVodCategories(creds)
        if (tab == IptvTab.Series && _seriesCategories.value.isEmpty()) loadSeriesCategories(creds)
    }

    /** Load the channels for [categoryId] (null = all live channels). */
    fun selectCategory(categoryId: String?) {
        _selectedCategoryId.value = categoryId
        val creds = credentials.value ?: return
        loadChannels(creds, categoryId)
    }

    /** Re-run the current category's channel load (from the Error state's retry affordance). */
    fun retryChannels() {
        val creds = credentials.value ?: return
        loadChannels(creds, _selectedCategoryId.value)
    }

    private fun loadChannels(creds: IptvCredentials, categoryId: String?) {
        channelLoadJob?.cancel()
        channelLoadJob = viewModelScope.launch {
            _channelState.value = IptvListState.Loading
            _channelState.value = runCatching { sourceFactory.create(creds).liveStreams(categoryId) }.fold(
                onSuccess = { if (it.isEmpty()) IptvListState.Empty else IptvListState.Content(it) },
                onFailure = { IptvListState.Error("Couldn't load channels. Tap to retry.") },
            )
        }
    }

    private fun loadCategories(creds: IptvCredentials) {
        viewModelScope.launch {
            val cats = runCatching { sourceFactory.create(creds).liveCategories() }.getOrDefault(emptyList())
            _categories.value = cats
            selectCategory(cats.firstOrNull()?.id) // null → all channels if the portal has no categories
        }
    }

    /** Load the movies for [categoryId] (null = all VOD streams). */
    fun selectVodCategory(categoryId: String?) {
        _selectedVodCategoryId.value = categoryId
        val creds = credentials.value ?: return
        loadMovies(creds, categoryId)
    }

    /** Re-run the current VOD category's movie load (from the Error state's retry affordance). */
    fun retryMovies() {
        val creds = credentials.value ?: return
        loadMovies(creds, _selectedVodCategoryId.value)
    }

    /** The last raw (unfiltered) movie fetch, kept so lock/unlock can re-filter without a network refetch. */
    private var lastRawMovies: List<IptvMovie> = emptyList()

    private fun loadMovies(creds: IptvCredentials, categoryId: String?) {
        movieLoadJob?.cancel()
        movieLoadJob = viewModelScope.launch {
            _movieState.value = MovieGridState.Loading
            _movieState.value = runCatching { sourceFactory.create(creds).vodStreams(categoryId) }.fold(
                onSuccess = { movies -> lastRawMovies = movies; visibleMovieGridState(movies) },
                onFailure = { MovieGridState.Error("Couldn't load movies. Tap to retry.") },
            )
        }
    }

    /**
     * Hides is_adult movies when a parental PIN is configured and hasn't been unlocked this session.
     * A device with no PIN set behaves exactly as before this feature existed (nothing hidden).
     */
    private suspend fun visibleMovieGridState(movies: List<IptvMovie>): MovieGridState {
        val hasPinConfigured = parentalStore.pin.first() != null
        val visible = if (hasPinConfigured && !_adultContentUnlocked.value) movies.filterNot { it.isAdult } else movies
        return if (visible.isEmpty()) MovieGridState.Empty else MovieGridState.Content(visible)
    }

    /** Re-applies the current lock state to the already-fetched movie list, without a network refetch. */
    private fun reapplyMovieFilter() {
        viewModelScope.launch {
            if (_movieState.value is MovieGridState.Content || _movieState.value is MovieGridState.Empty) {
                _movieState.value = visibleMovieGridState(lastRawMovies)
            }
        }
    }

    /** Keyed by [IptvMovie.streamId], so each movie's own download job status is tracked independently. */
    private val _movieDownloadStatusByMovieId = MutableStateFlow<Map<String, DownloadStatus>>(emptyMap())
    val movieDownloadStatusByMovieId: StateFlow<Map<String, DownloadStatus>> = _movieDownloadStatusByMovieId.asStateFlow()

    /**
     * Downloads [movie] via [IptvDownloadWorker] (fetches its HLS stream, concatenates segments,
     * saves into Movies/NourTubeDownloads). Mirrors
     * [com.nourtube.app.feature.downloads.DownloadsViewModel.startDownload]'s exact shape.
     */
    fun downloadMovie(movie: IptvMovie) {
        val creds = credentials.value ?: return
        val url = sourceFactory.create(creds).movieUrl(movie)
        _movieDownloadStatusByMovieId.value = _movieDownloadStatusByMovieId.value + (movie.streamId to DownloadStatus.Queued)
        val workId = downloadManager.enqueueDownload(url, movie.name)
        viewModelScope.launch {
            downloadManager.observeDownload(workId).collect { status ->
                _movieDownloadStatusByMovieId.value = _movieDownloadStatusByMovieId.value + (movie.streamId to status)
            }
        }
    }

    private fun loadVodCategories(creds: IptvCredentials) {
        viewModelScope.launch {
            val cats = runCatching { sourceFactory.create(creds).vodCategories() }.getOrDefault(emptyList())
            _vodCategories.value = cats
            selectVodCategory(cats.firstOrNull()?.id) // null → all movies if the portal has no categories
        }
    }

    /** Load the series for [categoryId] (null = all series). */
    fun selectSeriesCategory(categoryId: String?) {
        _selectedSeriesCategoryId.value = categoryId
        val creds = credentials.value ?: return
        loadSeries(creds, categoryId)
    }

    /** Re-run the current Series category's load (from the Error state's retry affordance). */
    fun retrySeries() {
        val creds = credentials.value ?: return
        loadSeries(creds, _selectedSeriesCategoryId.value)
    }

    private fun loadSeries(creds: IptvCredentials, categoryId: String?) {
        seriesLoadJob?.cancel()
        seriesLoadJob = viewModelScope.launch {
            _seriesState.value = SeriesGridState.Loading
            _seriesState.value = runCatching { sourceFactory.create(creds).seriesList(categoryId) }.fold(
                onSuccess = { if (it.isEmpty()) SeriesGridState.Empty else SeriesGridState.Content(it) },
                onFailure = { SeriesGridState.Error("Couldn't load series. Tap to retry.") },
            )
        }
    }

    private fun loadSeriesCategories(creds: IptvCredentials) {
        viewModelScope.launch {
            val cats = runCatching { sourceFactory.create(creds).seriesCategories() }.getOrDefault(emptyList())
            _seriesCategories.value = cats
            selectSeriesCategory(cats.firstOrNull()?.id) // null → all series if the portal has no categories
        }
    }
}

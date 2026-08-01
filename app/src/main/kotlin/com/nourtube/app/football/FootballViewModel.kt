package com.nourtube.app.football

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvCatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** Which slice of the schedule is showing. */
enum class MatchFilter { Live, Today, Upcoming }

sealed interface FootballUiState {
    data object Loading : FootballUiState

    /** [reason] is shown to the user — an empty screen with no explanation reads as broken. */
    data class Empty(val reason: String) : FootballUiState
    data class Content(val matches: List<FootballMatch>) : FootballUiState
}

/** How often live scores refresh while the user is actually looking at the Live tab. */
private const val LIVE_REFRESH_MS = 30_000L

/** How many days ahead "Upcoming" covers. */
private const val UPCOMING_DAYS = 7

/**
 * Backs the football schedule + live scores screen.
 *
 * Live polling runs ONLY while [filter] is [MatchFilter.Live] and the screen is on — started by
 * [startLivePolling] and cancelled by [stopLivePolling] from the composable's lifecycle. The API key
 * is baked into a sideloaded APK, so every install shares one quota; a poll that keeps running in
 * the background, or across all three tabs, would spend it on nothing anyone is reading.
 */
@HiltViewModel
class FootballViewModel @Inject constructor(
    private val repository: FootballRepository,
    private val followStore: FootballFollowStore,
    private val catalogRepository: IptvCatalogRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<FootballUiState>(FootballUiState.Loading)
    val uiState: StateFlow<FootballUiState> = _uiState.asStateFlow()

    private val _filter = MutableStateFlow(MatchFilter.Today)
    val filter: StateFlow<MatchFilter> = _filter.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /** Null until a match is tapped; then the ranked channels to watch it on (possibly empty). */
    private val _channelPicker = MutableStateFlow<ChannelPicker?>(null)
    val channelPicker: StateFlow<ChannelPicker?> = _channelPicker.asStateFlow()

    data class ChannelPicker(val match: FootballMatch, val suggestions: List<ChannelSuggestion>)

    /** Whether live scores are possible at all — the UI says so plainly rather than showing nothing. */
    val hasLiveScoreKey: Boolean get() = repository.hasLiveScoreKey()

    val followedTeams: Set<String> get() = followStore.followedTeams
    val followedCompetitions: Set<String> get() = followStore.followedCompetitions

    private var allMatches: List<FootballMatch> = emptyList()
    private var loadJob: Job? = null
    private var livePollJob: Job? = null

    init {
        refresh()
    }

    fun selectFilter(filter: MatchFilter) {
        _filter.value = filter
        applyFilter()
        if (filter == MatchFilter.Live) startLivePolling() else stopLivePolling()
    }

    fun refresh() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _isRefreshing.value = true
            allMatches = runCatching { repository.upcoming(UPCOMING_DAYS, followStore) }.getOrDefault(emptyList())
            _isRefreshing.value = false
            applyFilter()
        }
    }

    fun toggleTeam(team: String) {
        followStore.toggleTeam(team)
        refresh()
    }

    fun toggleCompetition(id: String) {
        followStore.toggleCompetition(id)
        refresh()
    }

    /**
     * Refreshes live scores on a timer while the Live tab is open. Cancels any previous loop so
     * flipping tabs can't leave two running.
     */
    fun startLivePolling() {
        if (!repository.hasLiveScoreKey()) return
        livePollJob?.cancel()
        livePollJob = viewModelScope.launch {
            while (true) {
                delay(LIVE_REFRESH_MS)
                val live = runCatching { repository.liveScores() }.getOrDefault(emptyList())
                if (live.isNotEmpty()) {
                    allMatches = mergeLive(allMatches, live)
                    applyFilter()
                }
            }
        }
    }

    fun stopLivePolling() {
        livePollJob?.cancel()
        livePollJob = null
    }

    /**
     * Tapping a match asks "where can I watch this?" and ranks the user's own live channels. The
     * suggestion list can legitimately be empty — the sheet then says so instead of guessing.
     */
    fun onMatchTapped(match: FootballMatch) {
        viewModelScope.launch {
            val channels = runCatching { catalogRepository.liveCatalog().channels }.getOrDefault(emptyList())
            val suggestions = findMatchChannels(
                match,
                channels.map { ChannelCandidate(it.streamId, it.name) },
            )
            _channelPicker.value = ChannelPicker(match, suggestions)
        }
    }

    fun dismissChannelPicker() {
        _channelPicker.value = null
    }

    private fun applyFilter() {
        val today = LocalDate.now()
        val filtered = when (_filter.value) {
            MatchFilter.Live -> allMatches.filter {
                it.status == MatchStatus.Live || it.status == MatchStatus.HalfTime
            }
            MatchFilter.Today -> allMatches.filter { it.localDate() == today }
            MatchFilter.Upcoming -> allMatches.filter {
                val date = it.localDate()
                date != null && date.isAfter(today)
            }
        }
        _uiState.value = if (filtered.isEmpty()) {
            FootballUiState.Empty(emptyReason(_filter.value))
        } else {
            FootballUiState.Content(filtered)
        }
    }

    /**
     * Why the list is empty, in the user's terms. "No live matches" and "live scores need a key" are
     * completely different problems and must not look the same.
     */
    private fun emptyReason(filter: MatchFilter): String = when {
        filter == MatchFilter.Live && !repository.hasLiveScoreKey() ->
            "Live scores need a TheSportsDB Patreon key. Add it in Settings ▸ Live scores. " +
                "Fixtures and kick-off times work without it."
        filter == MatchFilter.Live -> "No matches being played right now."
        filter == MatchFilter.Today -> "No matches today for the teams and competitions you follow."
        else -> "Nothing scheduled in the next $UPCOMING_DAYS days for what you follow."
    }

    override fun onCleared() {
        stopLivePolling()
    }
}

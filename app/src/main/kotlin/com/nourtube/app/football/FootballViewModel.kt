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

    /** Everything the feed returned, followed or not — needed to explain an empty screen honestly. */
    private var feedTotal: Int = 0
    private var loadJob: Job? = null
    private var livePollJob: Job? = null

    /**
     * "Show everything the feed has, not just what I follow." Off by default, but the escape hatch
     * matters on the free key, where the feed carries so little that the follow filter legitimately
     * leaves nothing — an empty screen with no way to look behind it reads as a broken feature.
     */
    private val _showAll = MutableStateFlow(false)
    val showAll: StateFlow<Boolean> = _showAll.asStateFlow()

    fun toggleShowAll() {
        _showAll.value = !_showAll.value
        applyFilter()
    }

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
            val result = runCatching { repository.upcoming(UPCOMING_DAYS, followStore) }
                .getOrDefault(FootballRepository.FixtureResult(emptyList(), emptyList()))
            allMatches = result.all
            feedTotal = result.all.size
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
        val teams = followStore.followedTeams
        val competitions = followStore.followedCompetitions
        val source = if (_showAll.value) {
            allMatches
        } else {
            allMatches.filter {
                matchesFollow(it.homeTeam, it.awayTeam, it.league, teams, competitions, it.leagueId)
            }
        }
        val filtered = when (_filter.value) {
            MatchFilter.Live -> source.filter {
                it.status == MatchStatus.Live || it.status == MatchStatus.HalfTime
            }
            MatchFilter.Today -> source.filter { it.localDate() == today }
            MatchFilter.Upcoming -> source.filter {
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
     * Why the list is empty, in the user's terms.
     *
     * The distinction that matters most (v1.9.7, after measuring the free tier): when the feed
     * itself returned almost nothing, say THAT. The earlier wording — "no matches for the teams and
     * competitions you follow" — blamed the user's follow list for a data-source limit, sending
     * them to fiddle with a setting that was never the problem. The free key returns roughly three
     * events a DAY worldwide; on it, an empty screen is the normal case, not a misconfiguration.
     */
    private fun emptyReason(filter: MatchFilter): String {
        val starved = feedTotal <= FREE_TIER_SUSPICIOUS_TOTAL && !repository.hasLiveScoreKey()
        return when {
            starved ->
                "The free schedule only returns a couple of matches a day worldwide — that's a limit " +
                    "of the free TheSportsDB key, not your follow list. A Patreon key in " +
                    "Settings ▸ Live scores unlocks the real schedule and live scores."
            filter == MatchFilter.Live && !repository.hasLiveScoreKey() ->
                "Live in-play scores need a TheSportsDB Patreon key. Add it in Settings ▸ Live scores."
            filter == MatchFilter.Live -> "No matches being played right now."
            _showAll.value && filter == MatchFilter.Today -> "The schedule has no matches listed today."
            filter == MatchFilter.Today ->
                "No matches today for what you follow. Tap \"Show all\" to see everything the " +
                    "schedule has."
            _showAll.value -> "Nothing scheduled in the next $UPCOMING_DAYS days."
            else ->
                "Nothing in the next $UPCOMING_DAYS days for what you follow. Tap \"Show all\" to " +
                    "see everything the schedule has."
        }
    }

    private companion object {
        /**
         * Below this many fixtures across a whole week, the feed — not the filter — is the problem.
         * The free key measured at 3 events/day worldwide, so a real week should be far above this.
         */
        const val FREE_TIER_SUSPICIOUS_TOTAL = 40
    }

    override fun onCleared() {
        stopLivePolling()
    }
}

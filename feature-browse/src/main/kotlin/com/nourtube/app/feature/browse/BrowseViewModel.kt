package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.SearchHistoryRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchProgressStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Max number of most-recently-subscribed channels whose uploads feed the "From your subscriptions"
 * section. Round 23: widened 8 -> 15 so newer uploads from more of the user's channels reach Home
 * (they were only appearing on the Subscriptions page before).
 */
private const val MAX_SUBSCRIBED_CHANNELS = 15

/**
 * Round 23: the recency-sorted POOL the shown feed is drawn from. Home displays a random
 * [MAX_SUBSCRIPTIONS_SECTION_VIDEOS] out of this freshest pool and reshuffles on every refresh — so
 * the feed visibly changes each pull (the owner's "fixed even on refresh" complaint) while staying
 * recent. The newest-upload timestamp for the bell-dot cache is taken from the full pool, not the
 * shuffled subset, so a new upload is never missed just because the shuffle didn't surface it.
 */
private const val SUBSCRIPTIONS_RECENT_POOL = 45

/** How many videos the "From your subscriptions" section shows at once (a random draw from the pool). */
private const val MAX_SUBSCRIPTIONS_SECTION_VIDEOS = 15

/** Cap on how many interest keywords drive the "For you" ranking (Round 6 Task 8) -- enough to cover a user's top topics without long-tail noise. */
private const val MAX_INTEREST_KEYWORDS = 15

/**
 * Round 24: the YouTube-style filter chips on Home. ALL is the default two-section feed; NEW shows
 * the newest subscription uploads; DOWNLOADS is handled by the screen (navigates to the Downloads
 * page); the rest run a category search and re-rank it by the user's interests + subscriptions.
 */
enum class HomeFilter { ALL, CONTINUE, NEW, LIVE, PODCASTS, FOOTBALL, RELIGIOUS, DOWNLOADS }

/** The search query each category chip runs (bilingual terms so it works for Arabic + English content). */
internal fun homeFilterQuery(filter: HomeFilter): String = when (filter) {
    HomeFilter.LIVE -> "بث مباشر live"
    HomeFilter.PODCASTS -> "بودكاست podcast"
    HomeFilter.FOOTBALL -> "كرة القدم مباراة football"
    HomeFilter.RELIGIOUS -> "قرآن خطبة محاضرة اسلامية"
    else -> ""
}

/**
 * Home tab's view model: a personalized, two-section feed.
 *
 * "From your subscriptions" is built from the [MAX_SUBSCRIBED_CHANNELS] most-recently-subscribed
 * channels ([SubscriptionsRepository.subscriptions] is already newest-subscribed first), whose
 * uploads are fetched concurrently via [ContentSource.fetchChannel] -- the same
 * async/[awaitAll] concurrent-fetch, per-item-failure-tolerant shape as
 * `NewPipeContentSource.fetchHome`'s kiosk fetch, just applied to channels instead of kiosks. A
 * channel that fails to resolve is silently dropped from the section rather than failing the
 * whole feed -- one dead/rate-limited channel shouldn't blank out every other subscription's
 * videos. "Trending" is the existing [ContentSource.fetchHome] feed, which *can* fail outright
 * (all of its categories failing) -- that's still surfaced via [errorMessage], preserving this
 * screen's original loading/error convention (a plain nullable message, no dedicated loading
 * state -- see the original single-section version this replaces).
 *
 * Both sections drop any video whose id is in [HiddenContentRepository.hiddenVideoIds] or whose
 * [Video.channelId] is in [HiddenContentRepository.hiddenChannelIds] -- applied as a final filter
 * over each section's already-assembled/capped list, not baked into the assembly itself, so a
 * hidden video never "frees up a slot" for another one to replace it within, e.g., a channel's
 * per-channel cap.
 *
 * Every "From your subscriptions" fetch also records its newest upload timestamp into
 * [subscriptionsFeedCache] -- one of the three feed assemblies (alongside [SubscriptionsViewModel]
 * and [NotificationsViewModel]) that feed the app-level `InboxViewModel`'s bell-dot decision.
 */
@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val hiddenContentRepository: HiddenContentRepository,
    private val subscriptionsFeedCache: SubscriptionsFeedCache,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val watchProgressStore: WatchProgressStore,
) : ViewModel() {

    private val _subscriptionsVideos = MutableStateFlow<List<Video>>(emptyList())
    val subscriptionsVideos: StateFlow<List<Video>> = _subscriptionsVideos.asStateFlow()

    private val _trendingVideos = MutableStateFlow<List<Video>>(emptyList())
    val trendingVideos: StateFlow<List<Video>> = _trendingVideos.asStateFlow()

    /**
     * Whether the "Trending" section is currently being re-ranked by the user's interests (Round 6
     * Task 8) -- `true` once there's any watch/search/subscription signal to personalize by, which
     * [BrowseScreen] uses to relabel the section "For you" (and `false`, showing "Trending", for a
     * brand-new user with no signals yet). See [ForYouRanking].
     */
    private val _isTrendingPersonalized = MutableStateFlow(false)
    val isTrendingPersonalized: StateFlow<Boolean> = _isTrendingPersonalized.asStateFlow()

    /**
     * Set to a user-facing message when [ContentSource.fetchHome] fails outright (no internet,
     * YouTube extraction breaking, rate-limiting, etc.), `null` otherwise. A per-channel failure
     * in the subscriptions section never sets this -- see the class-level doc.
     */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * True from the moment [refresh] is called (a pull-to-refresh gesture on [BrowseScreen])
     * until the re-fetch it triggers lands -- drives that screen's `PullToRefreshBox` spinner.
     * Never true for the automatic initial load, only for an explicit [refresh] call.
     */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Round 24: the selected Home filter chip + the videos it produces (for non-ALL/DOWNLOADS chips).
    private val _selectedFilter = MutableStateFlow(HomeFilter.ALL)
    val selectedFilter: StateFlow<HomeFilter> = _selectedFilter.asStateFlow()

    private val _filterVideos = MutableStateFlow<List<Video>>(emptyList())
    val filterVideos: StateFlow<List<Video>> = _filterVideos.asStateFlow()

    private val _isFilterLoading = MutableStateFlow(false)
    val isFilterLoading: StateFlow<Boolean> = _isFilterLoading.asStateFlow()

    /** Latest personalization signals, snapshotted from the main combine so [selectFilter] can rank. */
    @Volatile
    private var latestSignals = ForYouSignals(emptyList(), emptySet(), emptySet())
    private var filterJob: Job? = null

    /**
     * Bumped by [refresh] to force both [homeResultFlow] and the subscriptions feed below to
     * re-fetch. `combine()`'s other upstream flows only emit reactively on a genuine change
     * (`hiddenContentRepository`'s flows) or when the subscription list itself changes -- neither
     * of which a pull-to-refresh gesture causes on its own, so this is what actually retriggers
     * the fetch. Also serves as the initial-load trigger (its starting value 0), replacing the
     * previous single-shot `flow { emit(...) }` wrapper.
     */
    private val refreshSignal = MutableStateFlow(0)

    init {
        val homeResultFlow = refreshSignal.map { contentSource.fetchHome() }
        // Re-fetched every time the subscription list changes (subscribe/unsubscribe) or
        // [refresh] is called, not just once on init.
        val subscriptionsFeedFlow = combine(subscriptionsRepository.subscriptions, refreshSignal) { subscriptions, _ -> subscriptions }
            .map { subscriptions ->
                // Fetch the recency-sorted pool, record its newest upload for the bell dot, then show
                // a fresh random draw (Round 23) so Home varies on every refresh.
                val pool = fetchSubscriptionsFeed(subscriptions)
                subscriptionsFeedCache.recordFeed(pool)
                recencyShuffledFeed(pool)
            }

        // The "For you" signals (interest keywords + subscribed-channel ids), recomputed whenever any
        // signal source changes (a new watch, a new search, a subscribe/unsubscribe). No network --
        // all local repos -- so it re-ranks reactively without a refresh. Empty for a brand-new user.
        val forYouSignalsFlow = combine(
            watchHistoryRepository.history,
            searchHistoryRepository.history,
            subscriptionsRepository.subscriptions,
        ) { watchHistory, searchQueries, subscriptions ->
            ForYouSignals(
                keywords = extractInterestKeywords(
                    watchTitles = watchHistory.map { it.video.title },
                    watchChannels = watchHistory.map { it.video.channelName },
                    searchQueries = searchQueries,
                    subscribedChannelNames = subscriptions.map { it.name },
                    max = MAX_INTEREST_KEYWORDS,
                ),
                subscribedChannelIds = subscriptions.map { it.channelId }.toSet(),
                // Already-watched videos are sunk to the bottom of "For you" (A1/A5) so Home stops
                // replaying videos the user has already seen many times.
                watchedVideoIds = watchHistory.map { it.video.id }.toSet(),
            )
        }

        viewModelScope.launch {
            combine(
                homeResultFlow,
                subscriptionsFeedFlow,
                hiddenContentRepository.hiddenVideoIds,
                hiddenContentRepository.hiddenChannelIds,
                forYouSignalsFlow,
            ) { homeResult, subscriptionsFeed, hiddenVideoIds, hiddenChannelIds, signals ->
                latestSignals = signals // Round 24: keep for the filter-chip ranking.
                fun isVisible(video: Video) =
                    video.id !in hiddenVideoIds && (video.channelId == null || video.channelId !in hiddenChannelIds)

                // Top block: newest uploads from subscribed channels (A1) -- already newest-first.
                val subscriptionsVideos = subscriptionsFeed.filter(::isVisible)
                _subscriptionsVideos.value = subscriptionsVideos
                val subscriptionsFeedIds = subscriptionsVideos.mapTo(HashSet()) { it.id }
                when (homeResult) {
                    is AppResult.Success -> {
                        // "For you" (A1 + Round 6 Task 8): drop hidden content and anything already
                        // shown in the subscriptions block above (no duplicates), then rank with
                        // subscribed channels prioritized and interest keywords floating matches up.
                        // A no-op when there are no signals, so a fresh user still sees plain trending.
                        val forYouCandidates = homeResult.value
                            .filter(::isVisible)
                            .filter { it.id !in subscriptionsFeedIds }
                        _trendingVideos.value = rankByInterest(forYouCandidates, signals.keywords, signals.subscribedChannelIds, signals.watchedVideoIds)
                        _isTrendingPersonalized.value = signals.keywords.isNotEmpty() || signals.subscribedChannelIds.isNotEmpty()
                        _errorMessage.value = null
                    }
                    is AppResult.Failure -> {
                        _trendingVideos.value = emptyList()
                        _isTrendingPersonalized.value = false
                        _errorMessage.value = homeResult.error.message
                    }
                }
                _isRefreshing.value = false
            }.collect {}
        }
    }

    /**
     * Round 24: switch the Home filter chip. ALL/DOWNLOADS produce no filter list here (ALL shows
     * the normal two-section feed; DOWNLOADS is a navigation the screen handles). NEW mirrors the
     * newest-subscriptions block; the category chips run a search re-ranked by the user's interests
     * + subscriptions, so the results lean toward channels/topics the user cares about.
     */
    fun selectFilter(filter: HomeFilter) {
        _selectedFilter.value = filter
        filterJob?.cancel()
        _isFilterLoading.value = false
        when (filter) {
            HomeFilter.ALL, HomeFilter.DOWNLOADS -> _filterVideos.value = emptyList()
            HomeFilter.NEW -> _filterVideos.value = _subscriptionsVideos.value
            // Round 21: "Continue watching" — videos the user started but hasn't finished. Purely
            // local: watch-history videos (newest first) whose id still has a saved resume position
            // (finished videos are cleared from the store, so every remaining id is resumable).
            HomeFilter.CONTINUE -> {
                _isFilterLoading.value = true
                filterJob = viewModelScope.launch {
                    val positions = watchProgressStore.progress.first()
                    val history = watchHistoryRepository.history.first()
                    _filterVideos.value = history.map { it.video }.filter { it.id in positions.keys }
                    _isFilterLoading.value = false
                }
            }
            else -> {
                _isFilterLoading.value = true
                filterJob = viewModelScope.launch {
                    val result = runCatching { contentSource.search(homeFilterQuery(filter)) }.getOrNull()
                    val videos = (result as? AppResult.Success)?.value.orEmpty()
                    val signals = latestSignals
                    _filterVideos.value = rankByInterest(
                        videos, signals.keywords, signals.subscribedChannelIds, signals.watchedVideoIds,
                    )
                    _isFilterLoading.value = false
                }
            }
        }
    }

    /** Pull-to-refresh: re-fetches both sections from scratch, with the spinner. See [refreshSignal]'s doc. */
    fun refresh() {
        _isRefreshing.value = true
        refreshSignal.value += 1
    }

    /**
     * Silent re-fetch + re-rank (no pull spinner) -- called every time Home is entered/resumed (N4:
     * returning from another tab, coming back to the app), so the feed (especially new subscribed-
     * channel uploads) is always fresh and re-ranked, never a stale cached list.
     */
    fun autoRefresh() {
        refreshSignal.value += 1
    }

    /**
     * Builds the "From your subscriptions" section (before hidden-content filtering, applied by
     * the caller): the [MAX_SUBSCRIBED_CHANNELS] newest [subscriptions] have their uploads fetched
     * concurrently, each contributing up to its [MAX_VIDEOS_PER_CHANNEL] newest uploads (by
     * [Video.uploadedAtMillis] descending, nulls last); the combined result is then globally
     * re-sorted the same way (so the section reads as one interleaved-by-recency feed, not
     * grouped channel-by-channel) and capped at [MAX_SUBSCRIPTIONS_SECTION_VIDEOS].
     */
    private suspend fun fetchSubscriptionsFeed(subscriptions: List<SubscribedChannel>): List<Video> = coroutineScope {
        val channelResults = subscriptions.take(MAX_SUBSCRIBED_CHANNELS).map { subscription ->
            async { contentSource.fetchChannel(subscription.channelId) }
        }.awaitAll()

        channelResults
            .filterIsInstance<AppResult.Success<ChannelContent>>()
            .flatMap { success -> success.value.videos.sortedByUploadDateDescNullsLast().take(MAX_VIDEOS_PER_CHANNEL) }
            .sortedByUploadDateDescNullsLast()
            .take(SUBSCRIPTIONS_RECENT_POOL)
    }
}

/**
 * The shown "From your subscriptions" list: the [MAX_SUBSCRIPTIONS_SECTION_VIDEOS] **newest** videos
 * from [pool], newest first.
 *
 * **0.20.2 — this used to shuffle.** Round 23 randomised the order on every refresh so the section
 * would visibly change, drawing at random from a pool of recent uploads. The cost is that the newest
 * upload was rarely at the top and could be missing from the section entirely — the owner asked for
 * "the latest video posted from my subscribed channel" and reasonably expected it first. Recency is
 * the ordering people can reason about; a feed that reorders itself for novelty is one you can't
 * check for new uploads. Nulls (upload date unknown) sort last so a video with no date can't
 * displace a real one.
 *
 * Pure, so the ordering is directly testable. The [random] parameter is retained only so existing
 * callers/tests compile; it is deliberately unused.
 */
internal fun recencyShuffledFeed(
    pool: List<Video>,
    @Suppress("UNUSED_PARAMETER") random: kotlin.random.Random = kotlin.random.Random.Default,
): List<Video> = pool.sortedByUploadDateDescNullsLast().take(MAX_SUBSCRIPTIONS_SECTION_VIDEOS)

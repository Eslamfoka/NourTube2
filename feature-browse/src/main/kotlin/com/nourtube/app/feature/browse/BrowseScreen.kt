package com.nourtube.app.feature.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard

/**
 * Home tab. Round 24: a YouTube-style filter-chip row (All / New / Live / Podcasts / Football /
 * Religious / Downloads) tops the feed. "All" shows the usual two sections ("From your
 * subscriptions" + "For you"); the category chips run a search re-ranked by the user's interests +
 * subscriptions; "Downloads" opens the Downloads page. Pull-to-refresh re-fetches the "All" feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onOpenDownloads: () -> Unit = {},
    /** NourTube2: the full Subscriptions screen, shown under the Subscriptions chip. */
    subscriptionsContent: @Composable () -> Unit = {},
    /** NourTube2: the full Library screen, shown under the Library chip. */
    libraryContent: @Composable () -> Unit = {},
) {
    val subscriptionsVideos by viewModel.subscriptionsVideos.collectAsStateWithLifecycle()
    val trendingVideos by viewModel.trendingVideos.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isTrendingPersonalized by viewModel.isTrendingPersonalized.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val filterVideos by viewModel.filterVideos.collectAsStateWithLifecycle()
    val isFilterLoading by viewModel.isFilterLoading.collectAsStateWithLifecycle()
    // v1.14.0: Home in Kids Mode. The subscriptions block is already filtered upstream and the
    // general Trending feed is not fetched at all -- what is left here is hiding the controls that
    // reach outside the mode.
    val kidsMode by viewModel.kidsMode.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.autoRefresh() }

    val chips = homeChips(kidsMode)
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = chips.indexOf(selectedFilter).coerceAtLeast(0),
    ) { chips.size }
    // Swiping settles on a page -> select that chip. Selecting a chip -> scroll to its page.
    androidx.compose.runtime.LaunchedEffect(pagerState, chips) {
        androidx.compose.runtime.snapshotFlow { pagerState.settledPage }.collect { page ->
            val f = chips.getOrNull(page)
            if (f != null && f != viewModel.selectedFilter.value) viewModel.selectFilter(f)
        }
    }
    androidx.compose.runtime.LaunchedEffect(selectedFilter, chips) {
        val idx = chips.indexOf(selectedFilter)
        if (idx >= 0 && idx != pagerState.currentPage) pagerState.animateScrollToPage(idx)
    }

    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        if (kidsMode) {
            Text(
                text = stringResource(R.string.kids_mode_banner),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        FilterChipRow(
            selected = selectedFilter,
            onSelect = viewModel::selectFilter,
            onOpenDownloads = onOpenDownloads,
            kidsMode = kidsMode,
        )
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val pageFilter = chips.getOrNull(page)
            // Only the selected page is composed with content; neighbours stay empty while swiping.
            if (pageFilter != selectedFilter) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize())
            } else when (pageFilter) {
                HomeFilter.SUBS -> subscriptionsContent()
                HomeFilter.LIBRARY -> libraryContent()
                else -> PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = viewModel::refresh) {
                    LazyColumn {
                if (selectedFilter == HomeFilter.ALL) {
                    val message = errorMessage
                    if (message != null) {
                        item {
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    if (subscriptionsVideos.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.browse_from_your_subscriptions)) }
                        items(subscriptionsVideos) { video -> HomeVideoCard(video, onVideoClick, onVideoOptions) }
                    }
                    item {
                        SectionHeader(
                            stringResource(
                                if (isTrendingPersonalized) R.string.browse_for_you else R.string.browse_trending,
                            ),
                        )
                    }
                    items(trendingVideos) { video -> HomeVideoCard(video, onVideoClick, onVideoOptions) }
                } else {
                    if (isFilterLoading) {
                        item {
                            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                        }
                    } else if (filterVideos.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.browse_nothing_found),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    items(filterVideos) { video -> HomeVideoCard(video, onVideoClick, onVideoOptions) }
                }
                    }
                }
            }
        }
    }
}

/** NourTube2: Home chips. Library replaces Continue; Subscriptions follows it; all swipe. */
private fun homeChips(kidsMode: Boolean): List<HomeFilter> =
    if (kidsMode) {
        listOf(HomeFilter.ALL, HomeFilter.LIBRARY, HomeFilter.SUBS, HomeFilter.NEW)
    } else {
        listOf(
            HomeFilter.ALL, HomeFilter.LIBRARY, HomeFilter.SUBS, HomeFilter.NEW,
            HomeFilter.LIVE, HomeFilter.PODCASTS, HomeFilter.FOOTBALL, HomeFilter.RELIGIOUS,
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterChipRow(
    selected: HomeFilter,
    onSelect: (HomeFilter) -> Unit,
    onOpenDownloads: () -> Unit,
    kidsMode: Boolean = false,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The category chips run open-ended `contentSource.search` calls, so in Kids Mode they are
        // not offered. BrowseViewModel.selectFilter refuses them anyway -- this is the visible half,
        // so a child is not shown controls that would do nothing, and the view model is the half
        // that a restored state or a future caller cannot get around.
        // Resource IDS, not resolved strings: this lambda is a LazyListScope, which is not
        // composable, so stringResource cannot be called here. The label is resolved inside the
        // `items` block below, which is.
        val chips = homeChips(kidsMode).map { f ->
            f to when (f) {
                HomeFilter.ALL -> R.string.browse_filter_all
                HomeFilter.LIBRARY -> R.string.browse_filter_library
                HomeFilter.SUBS -> R.string.browse_filter_subs
                HomeFilter.NEW -> R.string.browse_filter_new
                HomeFilter.LIVE -> R.string.browse_filter_live
                HomeFilter.PODCASTS -> R.string.browse_filter_podcasts
                HomeFilter.FOOTBALL -> R.string.browse_filter_football
                HomeFilter.RELIGIOUS -> R.string.browse_filter_religious
                else -> R.string.browse_filter_all
            }
        }
        items(chips) { (filter, labelRes) ->
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = { Text(stringResource(labelRes)) },
            )
        }
        // Downloads is hidden in Kids Mode: it NAVIGATES rather than filtering, so it never
        // passes through selectFilter's guard, and the Downloads library holds files saved before
        // the mode existed that no channel allowlist governs.
        if (!kidsMode) item {
            // Downloads opens the Downloads page rather than filtering the feed in place.
            FilterChip(
                selected = false,
                onClick = onOpenDownloads,
                label = { Text(stringResource(R.string.browse_downloads)) },
            )
        }
    }
}

@Composable
private fun HomeVideoCard(video: Video, onVideoClick: (String) -> Unit, onVideoOptions: (Video) -> Unit) {
    VideoCard(
        video = video,
        onClick = { onVideoClick(video.id) },
        onLongPress = { onVideoOptions(video) },
        onOptionsClick = { onVideoOptions(video) },
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(16.dp),
    )
}

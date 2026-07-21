package com.nourtube.app.feature.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
) {
    val subscriptionsVideos by viewModel.subscriptionsVideos.collectAsStateWithLifecycle()
    val trendingVideos by viewModel.trendingVideos.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isTrendingPersonalized by viewModel.isTrendingPersonalized.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val filterVideos by viewModel.filterVideos.collectAsStateWithLifecycle()
    val isFilterLoading by viewModel.isFilterLoading.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.autoRefresh() }

    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = viewModel::refresh) {
        LazyColumn {
            item {
                FilterChipRow(
                    selected = selectedFilter,
                    onSelect = viewModel::selectFilter,
                    onOpenDownloads = onOpenDownloads,
                )
            }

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
                    item { SectionHeader("From your subscriptions") }
                    items(subscriptionsVideos) { video -> HomeVideoCard(video, onVideoClick, onVideoOptions) }
                }
                item { SectionHeader(if (isTrendingPersonalized) "For you" else "Trending") }
                items(trendingVideos) { video -> HomeVideoCard(video, onVideoClick, onVideoOptions) }
            } else {
                if (isFilterLoading) {
                    item {
                        CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                    }
                } else if (filterVideos.isEmpty()) {
                    item {
                        Text(
                            text = "Nothing found for this section.",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterChipRow(
    selected: HomeFilter,
    onSelect: (HomeFilter) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val chips = listOf(
            HomeFilter.ALL to "All",
            HomeFilter.CONTINUE to "Continue",
            HomeFilter.NEW to "New",
            HomeFilter.LIVE to "Live",
            HomeFilter.PODCASTS to "Podcasts",
            HomeFilter.FOOTBALL to "Football",
            HomeFilter.RELIGIOUS to "Religious",
        )
        items(chips) { (filter, label) ->
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = { Text(label) },
            )
        }
        item {
            // Downloads opens the Downloads page rather than filtering the feed in place.
            FilterChip(
                selected = false,
                onClick = onOpenDownloads,
                label = { Text("Downloads") },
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

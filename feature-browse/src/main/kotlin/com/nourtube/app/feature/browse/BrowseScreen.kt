package com.nourtube.app.feature.browse

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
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
 * Home tab: a single [LazyColumn] with two sections -- "From your subscriptions" (hidden entirely
 * when empty, e.g. no subscriptions yet or every candidate video got filtered out) followed by
 * "Trending". Every row is a [VideoCard]; tapping it opens the video ([onVideoClick]), and either
 * long-pressing it or tapping its 3-dot button opens the shared video-options sheet
 * ([onVideoOptions] -- a no-op from the caller until Task 10 wires the global sheet, same as
 * [SearchScreen]'s). Wrapped in a [PullToRefreshBox] (Round 6 Task 1) driven by
 * [BrowseViewModel.isRefreshing]/[BrowseViewModel.refresh] -- pulling down re-fetches both
 * sections from scratch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
) {
    val subscriptionsVideos by viewModel.subscriptionsVideos.collectAsStateWithLifecycle()
    val trendingVideos by viewModel.trendingVideos.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    // "For you" once there's any interest signal to rank by (Round 6 Task 8), else plain "Trending".
    val isTrendingPersonalized by viewModel.isTrendingPersonalized.collectAsStateWithLifecycle()

    // N4: reload + re-rank every time Home becomes current -- returning from another tab, or coming
    // back to the app (the NavBackStackEntry / Activity resumes) -- so the feed is never a stale list.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.autoRefresh() }

    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = viewModel::refresh) {
        LazyColumn {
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
                items(subscriptionsVideos) { video ->
                    VideoCard(
                        video = video,
                        onClick = { onVideoClick(video.id) },
                        onLongPress = { onVideoOptions(video) },
                        onOptionsClick = { onVideoOptions(video) },
                    )
                }
            }
            item { SectionHeader(if (isTrendingPersonalized) "For you" else "Trending") }
            items(trendingVideos) { video ->
                VideoCard(
                    video = video,
                    onClick = { onVideoClick(video.id) },
                    onLongPress = { onVideoOptions(video) },
                    onOptionsClick = { onVideoOptions(video) },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(16.dp),
    )
}

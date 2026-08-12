package com.nourtube.app.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video

/**
 * Library ▸ Watched (v1.11.8): [VideoListScreen] backed by [WatchedViewModel].
 *
 * The per-item action is **Mark as unwatched**, which returns the video to the subscriptions feed --
 * it is not a delete. [maintenanceNotice] carries the weekly cycle's trimming report when there is
 * one, so a list the owner was promised would not silently lose entries says when it has.
 */
@Composable
fun WatchedScreen(
    viewModel: WatchedViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onBack: () -> Unit,
    maintenanceNotice: String? = null,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxWidth()) {
        if (!maintenanceNotice.isNullOrBlank()) {
            Text(
                text = maintenanceNotice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        VideoListScreen(
            title = "Watched",
            videos = videos,
            onVideoClick = onVideoClick,
            onVideoOptions = onVideoOptions,
            onRemove = viewModel::markUnwatched,
            onBack = onBack,
        )
    }
}

package com.nourtube.app.feature.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.core.ui.components.formatVideoDuration

@Composable
fun BrowseScreen(viewModel: BrowseViewModel = hiltViewModel(), onVideoClick: (String) -> Unit) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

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
        items(videos) { video ->
            ListItem(
                headlineContent = { Text(video.title) },
                supportingContent = { Text(video.channelName) },
                leadingContent = {
                    // A fixed 16:9 thumbnail size typical of a video-list row. `AsyncImage`
                    // already renders nothing for a blank/invalid `thumbnailUrl` (the defensive
                    // fallback value for a video with no usable thumbnail), so no custom
                    // placeholder image is needed here.
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(width = 120.dp, height = 68.dp),
                    )
                },
                trailingContent = { Text(formatVideoDuration(video.durationSeconds)) },
                modifier = Modifier.clickable { onVideoClick(video.id) },
            )
        }
    }
}

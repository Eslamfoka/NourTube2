package com.nourtube.app.feature.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun BrowseScreen(viewModel: BrowseViewModel = hiltViewModel(), onVideoClick: (String) -> Unit) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()

    LazyColumn {
        items(videos) { video ->
            ListItem(
                headlineContent = { Text(video.title) },
                supportingContent = { Text(video.channelName) },
                modifier = Modifier.clickable { onVideoClick(video.id) },
            )
        }
    }
}

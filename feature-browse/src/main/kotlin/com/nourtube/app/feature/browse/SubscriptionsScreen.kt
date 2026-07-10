package com.nourtube.app.feature.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard
import com.nourtube.app.library.api.SubscribedChannel

/**
 * Subscriptions tab: a horizontal row of subscribed-channel avatars (tapping one opens its
 * [ChannelScreen] via [onChannelClick]) above the combined "latest uploads across all
 * subscriptions" feed ([SubscriptionsViewModel.feedVideos]), rendered as [VideoCard]s the same way
 * every other feed screen does. When there are no subscriptions at all, shows a single centered
 * empty-state message instead.
 */
@Composable
fun SubscriptionsScreen(
    viewModel: SubscriptionsViewModel = hiltViewModel(),
    onChannelClick: (String) -> Unit,
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val feedVideos by viewModel.feedVideos.collectAsStateWithLifecycle()

    if (channels.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Subscribe to channels to see their videos here")
        }
        return
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item { SubscribedChannelRow(channels = channels, onChannelClick = onChannelClick) }
        items(feedVideos) { video ->
            VideoCard(
                video = video,
                onClick = { onVideoClick(video.id) },
                onLongPress = { onVideoOptions(video) },
                onOptionsClick = { onVideoOptions(video) },
            )
        }
    }
}

@Composable
private fun SubscribedChannelRow(channels: List<SubscribedChannel>, onChannelClick: (String) -> Unit) {
    LazyRow(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        items(channels) { channel ->
            Column(
                modifier = Modifier
                    .width(72.dp)
                    .padding(horizontal = 8.dp)
                    .clickable { onChannelClick(channel.channelId) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = channel.avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                )
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

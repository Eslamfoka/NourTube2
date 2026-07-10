package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Subscriptions tab's view model: the subscribed-channel list (feeding the top avatar row) plus
 * the combined "latest uploads across all subscriptions" feed below it (see
 * [fetchCombinedSubscriptionsFeed]'s KDoc for the assembly rules -- every subscription is fetched,
 * unlike [BrowseViewModel]'s Home-feed section which only considers the 5 newest).
 *
 * Both are re-derived every time [SubscriptionsRepository.subscriptions] changes (subscribing to
 * or unsubscribing from a channel), not just once on init. Each fetch also records its newest
 * upload timestamp into [subscriptionsFeedCache], one of the three feed assemblies feeding the
 * app-level `InboxViewModel`'s bell-dot decision.
 *
 * No hidden-content filtering here: unlike Home/Music (general-purpose discovery feeds where a
 * user might want to silence a specific disliked video/channel), Subscriptions is an explicit,
 * curated list the user already opted into -- Task 8's brief doesn't call for it, and Tasks 6/7's
 * hidden-content feature is scoped to the browse/discovery surfaces.
 */
@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val subscriptionsFeedCache: SubscriptionsFeedCache,
) : ViewModel() {

    private val _channels = MutableStateFlow<List<SubscribedChannel>>(emptyList())
    val channels: StateFlow<List<SubscribedChannel>> = _channels.asStateFlow()

    private val _feedVideos = MutableStateFlow<List<Video>>(emptyList())
    val feedVideos: StateFlow<List<Video>> = _feedVideos.asStateFlow()

    init {
        viewModelScope.launch {
            subscriptionsRepository.subscriptions.collect { subscriptions ->
                _channels.value = subscriptions
                val feed = fetchCombinedSubscriptionsFeed(contentSource, subscriptions)
                _feedVideos.value = feed
                subscriptionsFeedCache.recordFeed(feed)
            }
        }
    }
}

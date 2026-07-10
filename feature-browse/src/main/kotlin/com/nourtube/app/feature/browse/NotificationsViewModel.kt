package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.InboxStateRepository
import com.nourtube.app.library.api.SubscriptionsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One entry in the notifications inbox: a video plus whether it's "new" (uploaded since the inbox was last opened). */
data class NotificationItem(val video: Video, val isNew: Boolean)

/**
 * Notifications screen's view model: the exact same combined feed [SubscriptionsViewModel] shows
 * (see [fetchCombinedSubscriptionsFeed]'s KDoc), with each entry additionally annotated against
 * [InboxStateRepository.lastOpenedMillis] -- an entry is "new" ([NotificationItem.isNew]) when its
 * [Video.uploadedAtMillis] is strictly greater than the last-opened timestamp *as of before this
 * visit* (an unknown upload date, i.e. `null`, is treated as never-new).
 *
 * A one-shot fetch on init, not a reactive re-fetch on every subscription-list change like
 * [SubscriptionsViewModel]/[BrowseViewModel] -- this matches the screen's "on screen open" framing
 * in the Task 8 brief: the inbox is a snapshot of what's new *this visit*, not a live feed users
 * are expected to leave open and watch update.
 *
 * [InboxStateRepository.markOpened] is called with the current time only *after* [items] has been
 * computed against the *old* [InboxStateRepository.lastOpenedMillis] -- reading it first, then
 * marking opened, is what makes this visit's dots reflect what was unseen coming in, rather than
 * immediately clearing themselves.
 */
@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val inboxStateRepository: InboxStateRepository,
    private val subscriptionsFeedCache: SubscriptionsFeedCache,
) : ViewModel() {

    private val _items = MutableStateFlow<List<NotificationItem>>(emptyList())
    val items: StateFlow<List<NotificationItem>> = _items.asStateFlow()

    init {
        viewModelScope.launch {
            val lastOpenedMillis = inboxStateRepository.lastOpenedMillis.first()
            val subscriptions = subscriptionsRepository.subscriptions.first()
            val feed = fetchCombinedSubscriptionsFeed(contentSource, subscriptions)

            subscriptionsFeedCache.recordFeed(feed)
            _items.value = feed.map { video ->
                NotificationItem(video = video, isNew = (video.uploadedAtMillis ?: Long.MIN_VALUE) > lastOpenedMillis)
            }

            inboxStateRepository.markOpened(System.currentTimeMillis())
        }
    }
}

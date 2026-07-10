package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Max videos taken from a single subscribed channel's uploads when assembling a "combined latest
 * uploads across subscribed channels" feed -- shared by [BrowseViewModel]'s "From your
 * subscriptions" home-feed section and [fetchCombinedSubscriptionsFeed] (used by both
 * [SubscriptionsViewModel] and [NotificationsViewModel]).
 */
internal const val MAX_VIDEOS_PER_CHANNEL = 3

/**
 * Overall cap on [fetchCombinedSubscriptionsFeed]'s result -- per the Task 8 brief ("ALL
 * subscriptions, cap 50"), as opposed to [BrowseViewModel]'s Home-feed section, which only
 * considers the 5 most-recently-subscribed channels and caps at 15.
 */
internal const val MAX_SUBSCRIPTIONS_FEED_VIDEOS = 50

/**
 * Sorts by [Video.uploadedAtMillis] descending, with `null` (unknown upload date) always last
 * regardless of direction -- substituting [Long.MIN_VALUE] for `null` achieves that in a
 * descending sort without a custom nulls-aware [Comparator], and can never collide with a real
 * epoch-millis timestamp.
 */
internal fun List<Video>.sortedByUploadDateDescNullsLast(): List<Video> =
    sortedByDescending { it.uploadedAtMillis ?: Long.MIN_VALUE }

/**
 * Builds the Subscriptions tab's / Notifications screen's combined "latest uploads across all
 * subscriptions" feed (they're documented as showing the exact same feed -- Notifications just
 * additionally annotates each entry against `lastOpenedMillis`): every one of [subscriptions]'
 * uploads is fetched concurrently via [ContentSource.fetchChannel] (async/[awaitAll], the same
 * per-channel-failure-tolerant shape as [BrowseViewModel]'s Home-feed assembly -- a channel that
 * fails to resolve is silently dropped rather than failing the whole feed), each contributing up
 * to its [MAX_VIDEOS_PER_CHANNEL] newest uploads; the combined result is then globally re-sorted
 * newest-first (nulls last) and capped at [MAX_SUBSCRIPTIONS_FEED_VIDEOS].
 *
 * Unlike [BrowseViewModel]'s Home-feed section, *every* subscription is fetched here, not just
 * the 5 most-recently-subscribed -- per the Task 8 brief.
 */
internal suspend fun fetchCombinedSubscriptionsFeed(
    contentSource: ContentSource,
    subscriptions: List<SubscribedChannel>,
): List<Video> = coroutineScope {
    subscriptions.map { subscription ->
        async { contentSource.fetchChannel(subscription.channelId) }
    }.awaitAll()
        .filterIsInstance<AppResult.Success<ChannelContent>>()
        .flatMap { success -> success.value.videos.sortedByUploadDateDescNullsLast().take(MAX_VIDEOS_PER_CHANNEL) }
        .sortedByUploadDateDescNullsLast()
        .take(MAX_SUBSCRIPTIONS_FEED_VIDEOS)
}

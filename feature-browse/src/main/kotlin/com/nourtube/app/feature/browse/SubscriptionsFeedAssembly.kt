package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.FeedBadge
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * How far back the subscriptions feed reaches (v1.11.8). The owner asked for "everything my
 * channels published in the last 48 hours" -- all of it, however many that is.
 */
const val FEED_WINDOW_HOURS = 48

internal const val FEED_WINDOW_MS = FEED_WINDOW_HOURS * 60L * 60L * 1000L

/** Uploads newer than this are badged NEW; the rest of the window is badged UNWATCHED. */
const val FEED_NEW_BADGE_HOURS = 24

internal const val FEED_NEW_BADGE_MS = FEED_NEW_BADGE_HOURS * 60L * 60L * 1000L

/**
 * Sorts by [Video.uploadedAtMillis] descending, with `null` (unknown upload date) always last
 * regardless of direction -- substituting [Long.MIN_VALUE] for `null` achieves that in a
 * descending sort without a custom nulls-aware [Comparator], and can never collide with a real
 * epoch-millis timestamp.
 */
internal fun List<Video>.sortedByUploadDateDescNullsLast(): List<Video> =
    sortedByDescending { it.uploadedAtMillis ?: Long.MIN_VALUE }

/**
 * Keeps only uploads inside the [FEED_WINDOW_HOURS] window ending at [nowMillis].
 *
 * A video whose upload time is unknown (`uploadedAtMillis == null`) is **excluded**: we cannot
 * confirm it is recent, and the whole point of this feed is "what went up in the last two days".
 * That is the same call `recentUploadsWithin` already makes for upload notifications, kept
 * deliberately consistent -- a video that does not merit a notification does not merit a NEW badge.
 *
 * Note there is no per-channel or overall cap here, unlike the pre-v1.11.8 assembly this replaces
 * (which took 3 per channel and 50 overall). If three videos went up, three are shown; if a hundred
 * did, a hundred are.
 */
fun withinFeedWindow(videos: List<Video>, nowMillis: Long): List<Video> {
    val cutoff = nowMillis - FEED_WINDOW_MS
    return videos.filter { (it.uploadedAtMillis ?: return@filter false) >= cutoff }
}

/**
 * Orders the feed by the user's manual channel ordering first, then newest-upload-first within each
 * channel.
 *
 * The owner picked this over a plain newest-first merge precisely so the drag order is visible: a
 * merged feed sorted only by time would make reordering twenty channels change nothing anyone could
 * see. [channelOrder] holds canonical channel URLs (matching [Video.channelId]); a video whose
 * channel is not in [channelOrder] -- an unordered channel, or one whose id did not resolve -- sorts
 * after every ordered one, still newest-first among its peers.
 *
 * Deduped by [Video.id]: two channels can legitimately surface the same video (a collaboration
 * re-upload), and the same fetch can be folded in twice across a refresh.
 */
fun orderFeed(videos: List<Video>, channelOrder: List<String>): List<Video> {
    val rankByChannel = channelOrder.withIndex().associate { (index, id) -> id to index }
    val unordered = Int.MAX_VALUE
    return videos
        .distinctBy { it.id }
        .sortedWith(
            compareBy<Video> { rankByChannel[it.channelId] ?: unordered }
                .thenByDescending { it.uploadedAtMillis ?: Long.MIN_VALUE },
        )
}

/**
 * True when [channelVideos] (one channel's fetched uploads, newest first) may have been truncated
 * by the extractor's page size rather than by the window -- i.e. every video it returned is still
 * inside the window, so there is no older video proving we reached the end.
 *
 * `ContentSource.fetchChannel` returns roughly one page (~30 uploads), which covers 48 hours for
 * any ordinary channel. This is how the feed can say so honestly when it doesn't, instead of
 * implying it showed everything.
 */
fun mayHaveMoreInWindow(channelVideos: List<Video>, nowMillis: Long): Boolean =
    channelVideos.isNotEmpty() && withinFeedWindow(channelVideos, nowMillis).size == channelVideos.size

/**
 * Fetches every subscribed channel's uploads concurrently and assembles the [FEED_WINDOW_HOURS]
 * feed: window-filtered, deduped, and ordered by [orderFeed].
 *
 * Keeps the per-channel-failure-tolerant `async`/[awaitAll] shape of the assembly it replaces -- a
 * channel that fails to resolve is dropped rather than failing the whole feed, because one
 * rate-limited channel should not blank out the other nineteen.
 *
 * [subscriptions] arrives already in the user's manual order (see `orderSubscriptions`), so the
 * channel ranking is simply its index.
 */
suspend fun fetchSubscriptionsFeedWindow(
    contentSource: ContentSource,
    subscriptions: List<SubscribedChannel>,
    nowMillis: Long,
): List<Video> = coroutineScope {
    val fetched = subscriptions
        .map { subscription -> async { contentSource.fetchChannel(subscription.channelId) } }
        .awaitAll()
        .filterIsInstance<AppResult.Success<ChannelContent>>()
        .flatMap { success -> withinFeedWindow(success.value.videos, nowMillis) }

    orderFeed(fetched, subscriptions.map { it.channelId })
}

/**
 * Which badge a feed card shows (v1.11.8).
 *
 * Every video reaching the feed is unwatched -- watched ones leave it for Library ▸ Watched -- so
 * the badge distinguishes *how new* rather than whether it has been seen: NEW inside
 * [FEED_NEW_BADGE_HOURS], UNWATCHED for the rest of the window. An unknown upload time cannot be
 * placed on that scale, so it gets no badge rather than a guessed one (it also never reaches the
 * feed, since [withinFeedWindow] excludes it -- this is defence for other callers).
 */
fun feedBadgeFor(uploadedAtMillis: Long?, nowMillis: Long): FeedBadge {
    val uploaded = uploadedAtMillis ?: return FeedBadge.None
    if (uploaded < nowMillis - FEED_WINDOW_MS) return FeedBadge.None
    return if (uploaded >= nowMillis - FEED_NEW_BADGE_MS) FeedBadge.New else FeedBadge.Unwatched
}

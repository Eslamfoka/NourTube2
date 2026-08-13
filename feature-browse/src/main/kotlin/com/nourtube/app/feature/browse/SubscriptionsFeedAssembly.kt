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
 * How far back the feed **cache** reaches: the superset that is fetched from the network and
 * persisted. Unchanged at 48 hours since v1.11.8.
 *
 * v1.11.9 splits the two windows the user actually sees out of this one cache
 * ([SUBSCRIPTIONS_WINDOW_HOURS] and [NEW_CATEGORY_WINDOW_HOURS]) rather than fetching twice. One
 * fetch, one cache, two views: the New category costs no network of its own, and cache-first plus
 * stale-background-refresh apply to both surfaces for free because there is still only one thing
 * being refreshed.
 */
const val FEED_CACHE_WINDOW_HOURS = 48

internal const val FEED_WINDOW_MS = FEED_CACHE_WINDOW_HOURS * 60L * 60L * 1000L

/**
 * The main Subscriptions feed (and Home's "From your subscriptions" block): **the last 24 hours**.
 *
 * v1.11.9, at the owner's request. The 24-hour feed is the "what happened today" surface; anything
 * older but still recent lives in the New category below, so nothing is lost by narrowing this --
 * it moves one tab across rather than out of the app.
 */
const val SUBSCRIPTIONS_WINDOW_HOURS = 24

internal const val SUBSCRIPTIONS_WINDOW_MS = SUBSCRIPTIONS_WINDOW_HOURS * 60L * 60L * 1000L

/**
 * The **New** category: the last 48 hours, i.e. the whole cache window.
 *
 * Deliberately equal to [FEED_CACHE_WINDOW_HOURS] rather than defined in terms of it -- they answer
 * different questions (how far back we *fetch* versus how far back this *category shows*), and a
 * later change to one must not silently move the other.
 */
const val NEW_CATEGORY_WINDOW_HOURS = 48

internal const val NEW_CATEGORY_WINDOW_MS = NEW_CATEGORY_WINDOW_HOURS * 60L * 60L * 1000L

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
 * Keeps only uploads inside the [FEED_CACHE_WINDOW_HOURS] window ending at [nowMillis].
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
fun withinFeedWindow(videos: List<Video>, nowMillis: Long): List<Video> =
    withinWindow(videos, nowMillis, FEED_WINDOW_MS)

/**
 * Keeps only uploads inside a [windowMs] window ending at [nowMillis].
 *
 * The one window rule the whole feature shares, so the 24-hour feed, the 48-hour New category and
 * the 48-hour fetch filter cannot drift apart in how they treat a boundary or an unknown date. An
 * unknown upload time is excluded everywhere -- see [withinFeedWindow] for why.
 *
 * There is no cap of any kind here: if a channel published a hundred videos in the window, a
 * hundred come back.
 */
fun withinWindow(videos: List<Video>, nowMillis: Long, windowMs: Long): List<Video> {
    val cutoff = nowMillis - windowMs
    return videos.filter { (it.uploadedAtMillis ?: return@filter false) >= cutoff }
}

/**
 * The main Subscriptions feed's window: the last [SUBSCRIPTIONS_WINDOW_HOURS] hours of the cache.
 */
fun subscriptionsWindow(videos: List<Video>, nowMillis: Long): List<Video> =
    withinWindow(videos, nowMillis, SUBSCRIPTIONS_WINDOW_MS)

/**
 * The New category's window: the last [NEW_CATEGORY_WINDOW_HOURS] hours of the cache.
 *
 * A superset of [subscriptionsWindow] by construction, which is what makes "in the feed" and "in
 * New" a single consistent story: everything in the 24-hour feed is also in New, and New adds the
 * previous day on top.
 */
fun newCategoryWindow(videos: List<Video>, nowMillis: Long): List<Video> =
    withinWindow(videos, nowMillis, NEW_CATEGORY_WINDOW_MS)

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
 * Fetches every subscribed channel's uploads concurrently and assembles the [FEED_CACHE_WINDOW_HOURS]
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
    // v1.11.12: fetched in BOUNDED batches, not all at once.
    //
    // This previously started one extraction per subscribed channel simultaneously -- twenty-odd
    // concurrent YouTube extractions for one screen open. That is precisely the request burst
    // documented in v1.11.3 as having got the device's IP throttled, and a throttled channel fetch
    // FAILS, and a failed channel is dropped silently below. The visible result is exactly the
    // owner's report: the feed shows some subscribed channels and not others, differing run to run.
    //
    // Four at a time keeps a twenty-channel refresh quick while staying well under the burst that
    // triggers throttling.
    val fetched = subscriptions
        .chunked(FEED_FETCH_CONCURRENCY)
        .flatMap { batch ->
            batch.map { subscription -> async { contentSource.fetchChannel(subscription.channelId) } }.awaitAll()
        }
        .filterIsInstance<AppResult.Success<ChannelContent>>()
        .flatMap { success -> withinFeedWindow(success.value.videos, nowMillis) }

    orderFeed(fetched, subscriptions.map { it.channelId })
}

/**
 * How many channels are fetched at once. See [fetchSubscriptionsFeedWindow] for why this is bounded
 * rather than "all of them".
 */
const val FEED_FETCH_CONCURRENCY = 4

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

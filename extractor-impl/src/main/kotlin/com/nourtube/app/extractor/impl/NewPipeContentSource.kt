package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingGamingVideosLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingMoviesAndShowsTrailersLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingMusicLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingPodcastsEpisodesLinkHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import javax.inject.Inject

/**
 * Real [ContentSource] backed by NewPipeExtractor, talking to YouTube's own (undocumented, and --
 * for a third party -- against-ToS) internal API. That tradeoff is accepted app-wide for this
 * personal-use-only app; see the task brief for the full rationale, not re-litigated here.
 * Replaces `FakeContentSource`.
 *
 * As of the resolved NewPipeExtractor version (v0.26.3), YouTube's classic generic "Trending"
 * kiosk is deprecated (removed from YouTube's own interface since July 2025, per that
 * dependency's own source comments) and NewPipeExtractor's registered *default* kiosk for
 * YouTube is now "Live" -- i.e. currently-live streams. Neither of those is usable here: the
 * deprecated kiosk's underlying endpoint no longer exists, and live streams have no fixed
 * duration, which would make this app's clip-trimming/download features behave oddly, plus a
 * "Home" feed of only live streams doesn't read like a normal YouTube browsing experience.
 *
 * So [fetchHome] instead fetches four of YouTube's still-registered, non-deprecated
 * category-specific trending kiosks (music, gaming, movies & shows trailers, podcasts episodes)
 * concurrently and merges their results into one list. Surfacing genuine watchable-duration
 * videos across a few varied categories reads much closer to a real YouTube home feed than either
 * a single narrow category or live-only streams. Each category is fetched independently and a
 * failure in one (rate limiting, region restriction, a response shape NewPipeExtractor hasn't
 * caught up to) doesn't fail the whole call -- only every category failing does.
 *
 * [newPipeInitializer] is never called directly -- it's a constructor dependency purely so Hilt
 * constructs it (and thus runs `NewPipe.init(...)`) before this class does any extraction. See
 * [NewPipeInitializer].
 */
class NewPipeContentSource @Inject constructor(
    private val newPipeInitializer: NewPipeInitializer,
) : ContentSource {

    override suspend fun fetchHome(): AppResult<List<Video>> = withContext(Dispatchers.IO) {
        val service = ServiceList.YouTube
        // Fixed category order (music, gaming, movies & shows, podcasts) -- not shuffled or
        // interleaved. That would read slightly more "home feed"-like but is a nice-to-have, not
        // required for this to stop looking like a live-only feed.
        val kioskIds = listOf(
            YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID,
            YoutubeTrendingGamingVideosLinkHandlerFactory.KIOSK_ID,
            YoutubeTrendingMoviesAndShowsTrailersLinkHandlerFactory.KIOSK_ID,
            YoutubeTrendingPodcastsEpisodesLinkHandlerFactory.KIOSK_ID,
        )
        // Each category is an independent network call to YouTube's internal API, so fetch them
        // concurrently rather than sequentially -- there's no dependency between them.
        val results = kioskIds.map { kioskId ->
            async { fetchKiosk(service, kioskId) }
        }.awaitAll()

        if (results.all { it.isFailure }) {
            // Every category failed -- surface the first error rather than silently returning an
            // empty home feed.
            AppResult.Failure(AppError("Failed to fetch home feed", results.first().exceptionOrNull()))
        } else {
            AppResult.Success(results.mapNotNull { it.getOrNull() }.flatten())
        }
    }

    override suspend fun search(query: String): AppResult<List<Video>> = withContext(Dispatchers.IO) {
        try {
            val service = ServiceList.YouTube
            val searchQuery = service.searchQHFactory.fromQuery(query, emptyList(), "")
            val searchInfo = SearchInfo.getInfo(service, searchQuery)
            // Search results can include non-video items (channels, playlists); this app's Video
            // model has no representation for those, so they're filtered out and discarded here.
            val items = searchInfo.relatedItems
            AppResult.Success(items.filterIsInstance<StreamInfoItem>().mapNotNull(::toVideo))
        } catch (e: IOException) {
            AppResult.Failure(AppError("Search failed for query=\"$query\"", e))
        } catch (e: ExtractionException) {
            AppResult.Failure(AppError("Search failed for query=\"$query\"", e))
        }
    }

    /**
     * Fetches a single category kiosk's first page of videos, catching (rather than propagating)
     * [IOException]/[ExtractionException] so one bad category can't fail the whole [fetchHome]
     * call -- see the aggregation logic there.
     */
    private fun fetchKiosk(service: StreamingService, kioskId: String): Result<List<Video>> = try {
        val kioskExtractor = service.kioskList.getExtractorById(kioskId, null)
        kioskExtractor.fetchPage()
        // The concrete kiosk extractors are all `KioskExtractor<StreamInfoItem>`, but
        // `getExtractorById()` returns a raw (unparameterized) `KioskExtractor`, so filtering
        // defensively here (rather than trusting the erased/raw item type) is both necessary from
        // Kotlin's point of view and matches this app's `search` handling.
        val items = kioskExtractor.initialPage.items
        Result.success(items.filterIsInstance<StreamInfoItem>().mapNotNull(::toVideo))
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: ExtractionException) {
        Result.failure(e)
    }

    private fun toVideo(item: StreamInfoItem): Video? {
        val videoId = videoIdFromYoutubeUrl(item.url) ?: return null
        // item.name is a Java-interop platform type (nullability unknown to Kotlin). Assigning a
        // null straight into Video.title (a non-null String) triggers Kotlin's constructor
        // null-check intrinsic -> an uncaught crash, exactly for a degraded/partially-extractable
        // item (age/region-restricted, etc.) that this app's real-network path can surface. Drop
        // such an item rather than crash -- a video we can't even name isn't worth a blank row.
        val title = item.name ?: return null
        return Video(
            id = videoId,
            title = title,
            channelName = item.uploaderName ?: "",
            thumbnailUrl = bestThumbnailUrl(item.thumbnails),
            // NewPipeExtractor reports -1 for unknown/livestream durations; floor to 0 so it never
            // renders as a negative time now that BrowseScreen shows a mm:ss duration label.
            durationSeconds = item.duration.toInt().coerceAtLeast(0),
        )
    }
}

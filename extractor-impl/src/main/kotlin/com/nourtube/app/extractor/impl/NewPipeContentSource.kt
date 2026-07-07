package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import javax.inject.Inject

/**
 * Real [ContentSource] backed by NewPipeExtractor, talking to YouTube's own (undocumented, and --
 * for a third party -- against-ToS) internal API. That tradeoff is accepted app-wide for this
 * personal-use-only app; see the task brief for the full rationale, not re-litigated here.
 * Replaces `FakeContentSource`.
 *
 * As of the resolved NewPipeExtractor version (v0.26.3), YouTube's classic "Trending" kiosk is
 * deprecated (removed from YouTube's actual interface since July 2025, per that dependency's own
 * source comments) and NewPipeExtractor's registered default kiosk for YouTube is now "Live" --
 * so [fetchHome] surfaces currently-live YouTube streams rather than a classic trending list.
 * [org.schabi.newpipe.extractor.kiosk.KioskList.getDefaultKioskExtractor] is used rather than
 * hardcoding a specific kiosk id, so this adapts automatically if NewPipeExtractor's maintainers
 * change the default again.
 *
 * [newPipeInitializer] is never called directly -- it's a constructor dependency purely so Hilt
 * constructs it (and thus runs `NewPipe.init(...)`) before this class does any extraction. See
 * [NewPipeInitializer].
 */
class NewPipeContentSource @Inject constructor(
    private val newPipeInitializer: NewPipeInitializer,
) : ContentSource {

    override suspend fun fetchHome(): AppResult<List<Video>> = withContext(Dispatchers.IO) {
        try {
            val service = ServiceList.YouTube
            val kioskExtractor = service.kioskList.defaultKioskExtractor
            kioskExtractor.fetchPage()
            // The concrete kiosk extractors are all `KioskExtractor<StreamInfoItem>`, but
            // `getDefaultKioskExtractor()` returns a raw (unparameterized) `KioskExtractor`, so
            // filtering defensively here (rather than trusting the erased/raw item type) is both
            // necessary from Kotlin's point of view and matches this app's `search` handling.
            val items = kioskExtractor.initialPage.items
            AppResult.Success(items.filterIsInstance<StreamInfoItem>().mapNotNull(::toVideo))
        } catch (e: IOException) {
            AppResult.Failure(AppError("Failed to fetch home feed", e))
        } catch (e: ExtractionException) {
            AppResult.Failure(AppError("Failed to fetch home feed", e))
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

    private fun toVideo(item: StreamInfoItem): Video? {
        val videoId = videoIdFromYoutubeUrl(item.url) ?: return null
        return Video(
            id = videoId,
            title = item.name,
            channelName = item.uploaderName ?: "",
            thumbnailUrl = bestThumbnailUrl(item.thumbnails),
            durationSeconds = item.duration.toInt(),
        )
    }
}

package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.extractor.api.StreamResolver
import javax.inject.Inject

class FakeStreamResolver @Inject constructor() : StreamResolver {

    override suspend fun resolveStream(videoId: String): AppResult<Stream> {
        val streamUrl = SAMPLE_STREAM_URLS[videoId]
            ?: return AppResult.Failure(AppError("No sample stream for videoId=$videoId"))
        return AppResult.Success(Stream(videoId = videoId, streamUrl = streamUrl, mimeType = "video/mp4", isAudioOnly = false))
    }

    companion object {
        private const val SAMPLE_BUCKET = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample"
        private val SAMPLE_STREAM_URLS = mapOf(
            "big-buck-bunny" to "$SAMPLE_BUCKET/BigBuckBunny.mp4",
            "elephants-dream" to "$SAMPLE_BUCKET/ElephantsDream.mp4",
            "sintel" to "$SAMPLE_BUCKET/Sintel.mp4",
        )
    }
}

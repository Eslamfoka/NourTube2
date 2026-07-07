package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.extractor.api.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import javax.inject.Inject

/**
 * Real [StreamResolver] backed by NewPipeExtractor. Replaces `FakeStreamResolver`.
 *
 * Full-video resolution deliberately uses [StreamInfo.getVideoStreams] (progressive/muxed
 * video+audio-in-one-file streams), **not** `getVideoOnlyStreams()`: this app's player
 * (`:player`'s `PlayerConnection`) and downloader (`:feature-downloads`' `DownloadWorker`) both
 * play/save a single URL with no DASH adaptive-set video+audio merging, so a video-only stream
 * would produce picture with no sound. This caps real playback/download resolution to whatever
 * muxed/progressive formats YouTube still serves -- commonly up to 720p, since YouTube deprecated
 * higher-resolution progressive formats years ago. True 1080p+ is DASH-only and would require
 * separate video+audio stream merging, a materially bigger feature that is explicitly out of
 * scope for this task.
 *
 * [newPipeInitializer] is never called directly -- it's a constructor dependency purely so Hilt
 * constructs it (and thus runs `NewPipe.init(...)`) before this class does any extraction. See
 * [NewPipeInitializer].
 */
class NewPipeStreamResolver @Inject constructor(
    private val newPipeInitializer: NewPipeInitializer,
) : StreamResolver {

    override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
        withContext(Dispatchers.IO) {
            try {
                val watchUrl = "https://www.youtube.com/watch?v=$videoId"
                val streamInfo = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

                if (audioOnly) {
                    val audioStream = bestAudioStream(streamInfo.audioStreams)
                    if (audioStream == null) {
                        AppResult.Failure(AppError("No usable audio-only stream for videoId=$videoId"))
                    } else {
                        AppResult.Success(
                            Stream(
                                videoId = videoId,
                                streamUrl = audioStream.content,
                                mimeType = audioStream.format?.getMimeType() ?: "audio/mp4",
                                isAudioOnly = true,
                            ),
                        )
                    }
                } else {
                    val videoStream = bestVideoStream(streamInfo.videoStreams)
                    if (videoStream == null) {
                        AppResult.Failure(
                            AppError("No usable progressive (muxed) video stream for videoId=$videoId"),
                        )
                    } else {
                        AppResult.Success(
                            Stream(
                                videoId = videoId,
                                streamUrl = videoStream.content,
                                mimeType = videoStream.format?.getMimeType() ?: "video/mp4",
                                isAudioOnly = false,
                            ),
                        )
                    }
                }
            } catch (e: IOException) {
                AppResult.Failure(AppError("Failed to resolve stream for videoId=$videoId", e))
            } catch (e: ExtractionException) {
                AppResult.Failure(AppError("Failed to resolve stream for videoId=$videoId", e))
            }
        }
}

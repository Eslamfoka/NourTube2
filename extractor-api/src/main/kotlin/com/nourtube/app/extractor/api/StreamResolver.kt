package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions

interface StreamResolver {
    /**
     * Resolves playback/download info for [videoId].
     *
     * [audioOnly] requests the audio-only variant of the stream when the extractor can provide
     * one as a genuinely separate track. Defaults to `false` (full video+audio) so existing
     * callers (e.g. playback) are source- and binary-compatible with the single-arg signature.
     * An implementation without a real separate audio-only track (see `FakeStreamResolver`) may
     * honestly return the same underlying media while still setting `Stream.isAudioOnly` to
     * reflect what was requested, so downstream code (destination folder, file extension) can be
     * wired correctly ahead of a real extractor providing a genuinely distinct audio stream.
     */
    suspend fun resolveStream(videoId: String, audioOnly: Boolean = false): AppResult<Stream>

    /**
     * Resolves every progressive-muxed playback quality and every caption track available for
     * [videoId] -- the richer sibling of [resolveStream] that backs the player's quality/caption
     * selectors. A [AppResult.Success] always carries a non-empty
     * [StreamOptions.variants] list; a video with no usable progressive stream is a
     * [AppResult.Failure], mirroring [resolveStream]'s own "no usable stream" failure contract.
     * [StreamOptions.subtitles] is commonly empty -- most videos have no captions at all.
     */
    suspend fun resolveOptions(videoId: String): AppResult<StreamOptions>
}

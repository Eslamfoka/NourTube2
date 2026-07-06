package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream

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
}

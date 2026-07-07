package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * [VideoStream]/[AudioStream] are plain `Serializable` POJOs built via their own `Builder`, with
 * no Android or network dependency, so they're practical to construct directly in a plain JVM
 * test -- per the task brief's guidance to only unit-test this kind of "pick the best stream"
 * helper when the underlying dependency's classes are simple enough to construct standalone.
 */
class StreamSelectionTest {

    private fun videoStream(resolution: String, id: String = "video-$resolution"): VideoStream =
        VideoStream.Builder()
            .setId(id)
            .setContent("https://example.com/$id.mp4", true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setIsVideoOnly(false)
            .setResolution(resolution)
            .build()

    private fun audioStream(bitrate: Int, id: String = "audio-$bitrate"): AudioStream =
        AudioStream.Builder()
            .setId(id)
            .setContent("https://example.com/$id.m4a", true)
            .setMediaFormat(MediaFormat.M4A)
            .setAverageBitrate(bitrate)
            .build()

    @Test
    fun `parseVideoResolution parses plain resolutions`() {
        assertEquals(720, parseVideoResolution("720p"))
        assertEquals(1080, parseVideoResolution("1080p"))
        assertEquals(360, parseVideoResolution("360p"))
    }

    @Test
    fun `parseVideoResolution parses high-framerate resolutions just above the plain one`() {
        assertEquals(721, parseVideoResolution("720p60"))
        assertEquals(1081, parseVideoResolution("1080p60"))
    }

    @Test
    fun `parseVideoResolution returns null for unparseable input`() {
        assertNull(parseVideoResolution(VideoStream.RESOLUTION_UNKNOWN))
        assertNull(parseVideoResolution(""))
    }

    @Test
    fun `bestVideoStream picks the highest resolution`() {
        val streams = listOf(videoStream("360p"), videoStream("720p"), videoStream("480p"))

        val best = bestVideoStream(streams)

        assertEquals("720p", best?.getResolution())
    }

    @Test
    fun `bestVideoStream treats a higher framerate as better than the same plain resolution`() {
        val streams = listOf(videoStream("720p", id = "plain"), videoStream("720p60", id = "hfr"))

        val best = bestVideoStream(streams)

        assertEquals("hfr", best?.getId())
    }

    @Test
    fun `bestVideoStream prefers a known resolution over an unknown one`() {
        val streams = listOf(
            videoStream(VideoStream.RESOLUTION_UNKNOWN, id = "unknown"),
            videoStream("360p", id = "known"),
        )

        val best = bestVideoStream(streams)

        assertEquals("known", best?.getId())
    }

    @Test
    fun `bestVideoStream returns null for an empty list`() {
        assertNull(bestVideoStream(emptyList()))
    }

    @Test
    fun `bestAudioStream picks the highest average bitrate`() {
        val streams = listOf(audioStream(128_000), audioStream(256_000), audioStream(64_000))

        val best = bestAudioStream(streams)

        assertEquals(256_000, best?.averageBitrate)
    }

    @Test
    fun `bestAudioStream returns null for an empty list`() {
        assertNull(bestAudioStream(emptyList()))
    }
}

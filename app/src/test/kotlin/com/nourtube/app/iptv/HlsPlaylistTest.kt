package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistTest {

    @Test
    fun `detects a master playlist by EXT-X-STREAM-INF, a media playlist has none`() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nlow.m3u8\n"
        val media = "#EXTM3U\n#EXTINF:10.0,\nsegment0.ts\n"
        assertTrue(isHlsMasterPlaylist(master))
        assertFalse(isHlsMasterPlaylist(media))
    }

    @Test
    fun `resolves the first variant from a master playlist, relative to its own url`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            hi/index.m3u8
        """.trimIndent()
        assertEquals(
            "http://x.com/hls/low/index.m3u8",
            resolveHlsVariantPlaylistUrl(master, "http://x.com/hls/master.m3u8"),
        )
    }

    @Test
    fun `returns null for a media playlist (not a master)`() {
        val media = "#EXTM3U\n#EXTINF:10.0,\nsegment0.ts\n"
        assertNull(resolveHlsVariantPlaylistUrl(media, "http://x.com/hls/index.m3u8"))
    }

    @Test
    fun `resolves media playlist segments relative to the playlist's own url, in order`() {
        val media = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.0,
            segment0.ts
            #EXTINF:10.0,
            segment1.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        assertEquals(
            listOf("http://x.com/hls/segment0.ts", "http://x.com/hls/segment1.ts"),
            parseHlsMediaPlaylistSegments(media, "http://x.com/hls/index.m3u8"),
        )
    }

    @Test
    fun `handles absolute segment urls unchanged`() {
        val media = "#EXTM3U\n#EXTINF:10.0,\nhttp://cdn.example.com/seg0.ts\n"
        assertEquals(
            listOf("http://cdn.example.com/seg0.ts"),
            parseHlsMediaPlaylistSegments(media, "http://x.com/hls/index.m3u8"),
        )
    }

    @Test
    fun `handles root-relative segment urls against the playlist's own origin`() {
        val media = "#EXTM3U\n#EXTINF:10.0,\n/cdn/seg0.ts\n"
        assertEquals(
            listOf("http://x.com/cdn/seg0.ts"),
            parseHlsMediaPlaylistSegments(media, "http://x.com/hls/index.m3u8"),
        )
    }

    @Test
    fun `an empty or non-HLS playlist yields no segments rather than misparsing text`() {
        assertEquals(emptyList<String>(), parseHlsMediaPlaylistSegments("", "http://x.com/hls/index.m3u8"))
        assertEquals(
            emptyList<String>(),
            parseHlsMediaPlaylistSegments("not an hls playlist", "http://x.com/hls/index.m3u8"),
        )
    }
}

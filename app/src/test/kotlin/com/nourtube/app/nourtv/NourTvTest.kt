package com.nourtube.app.nourtv

import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.decodeDirectStreamId
import com.nourtube.app.iptv.encodeDirectStreamId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NourTvTest {

    private fun channel(url: String) = IptvChannel(
        streamId = url,
        name = "Channel $url",
        iconUrl = "https://logo/$url.png",
        categoryId = "News",
    )

    @Test
    fun `direct stream id round-trips a real HLS URL`() {
        val url = "https://example.com/live/stream_1.m3u8?token=a%20b&x=1"
        val encoded = encodeDirectStreamId(url)
        // Nav-path safe: no slashes, colons, question marks or percent signs survive encoding.
        assertTrue(encoded.matches(Regex("[A-Za-z0-9_-]+")))
        assertEquals(url, decodeDirectStreamId(encoded))
    }

    @Test
    fun `decoding garbage returns null instead of crashing`() {
        assertNull(decodeDirectStreamId("!!not-base64!!"))
    }

    @Test
    fun `store codec round-trips channels`() {
        val channels = listOf(channel("https://a.m3u8"), channel("https://b.m3u8"))
        val decoded = parseNourTvChannels(encodeNourTvChannels(channels))
        assertEquals(channels, decoded)
    }

    @Test
    fun `store codec survives corrupt json`() {
        assertTrue(parseNourTvChannels("<html>oops</html>").isEmpty())
    }

    @Test
    fun `sections carry unique ids and reachable urls`() {
        assertEquals(NOUR_TV_SECTIONS.size, NOUR_TV_SECTIONS.map { it.id }.toSet().size)
        NOUR_TV_SECTIONS.forEach { section ->
            assertTrue(section.playlistUrl.startsWith("https://iptv-org.github.io/iptv/"))
            assertTrue(section.playlistUrl.endsWith(".m3u"))
        }
    }
}

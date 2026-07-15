package com.nourtube.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalVideoUrlTest {

    @Test
    fun `youtubeVideoIdOrNull handles every YouTube url shape`() {
        assertEquals("dQw4w9WgXcQ", youtubeVideoIdOrNull("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoIdOrNull("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoIdOrNull("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=30s"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoIdOrNull("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoIdOrNull("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoIdOrNull("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `youtubeVideoIdOrNull rejects non-video and malformed urls`() {
        assertNull(youtubeVideoIdOrNull("https://www.youtube.com/"))
        assertNull(youtubeVideoIdOrNull("https://www.youtube.com/watch?v=tooShort"))
        assertNull(youtubeVideoIdOrNull("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertNull(youtubeVideoIdOrNull("not a url"))
    }

    @Test
    fun `detectVideo classifies youtube, direct media, and unsupported hosts`() {
        assertEquals(DetectedVideo.YouTube("dQw4w9WgXcQ"), detectVideo("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(DetectedVideo.DirectMedia("https://cdn.example.com/clip.mp4"), detectVideo("https://cdn.example.com/clip.mp4"))
        assertEquals(DetectedVideo.UnsupportedSite("Instagram"), detectVideo("https://www.instagram.com/reel/abc123/"))
        assertEquals(DetectedVideo.UnsupportedSite("TikTok"), detectVideo("https://www.tiktok.com/@user/video/123"))
        assertNull(detectVideo("https://en.wikipedia.org/wiki/Video"))
    }

    @Test
    fun `normalizeBrowserInput adds scheme, keeps urls, and searches plain text`() {
        assertEquals("https://youtube.com", normalizeBrowserInput("youtube.com"))
        assertEquals("https://youtu.be/dQw4w9WgXcQ", normalizeBrowserInput("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("https://www.google.com/search?q=funny+cats", normalizeBrowserInput("funny cats"))
        assertEquals("https://www.google.com/search?q=cats", normalizeBrowserInput("cats"))
    }
}

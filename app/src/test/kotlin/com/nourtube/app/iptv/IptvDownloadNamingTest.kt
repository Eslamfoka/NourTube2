package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class IptvDownloadNamingTest {

    @Test
    fun `builds a sanitized display name with a ts extension and timestamp`() {
        assertEquals("The Odyssey_1578916800000.ts", iptvDownloadFileName("The Odyssey", 1578916800000L))
    }

    @Test
    fun `sanitizes filesystem-unsafe characters, leaving spaces and parentheses alone`() {
        assertEquals("Fast_Furious_ (2003)__1.ts", iptvDownloadFileName("Fast/Furious: (2003)?", 1L))
    }

    @Test
    fun `blank title falls back to a default name`() {
        assertEquals("NourTube Download_1.ts", iptvDownloadFileName("   ", 1L))
    }

    @Test
    fun `caps a pathologically long title`() {
        val longTitle = "x".repeat(500)
        val name = iptvDownloadFileName(longTitle, 1L)
        // 200-char cap (mirrors ScreenshotSaver/ClipTrimming/downloadFileName's MAX_SANITIZED_TITLE_LENGTH) + "_1.ts"
        assertEquals(200 + "_1.ts".length, name.length)
    }
}

package com.nourtube.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenshotSaverTest {

    @Test
    fun `combines title and timestamp with a jpg extension`() {
        val result = screenshotFileName("big-buck-bunny", 1_700_000_000_000L)

        assertEquals("big-buck-bunny_1700000000000.jpg", result)
    }

    @Test
    fun `strips characters invalid in filenames`() {
        val result = screenshotFileName("""My*Video?"<Title>|Part\1/2""", 42L)

        assertEquals("My_Video___Title__Part_1_2_42.jpg", result)
    }

    @Test
    fun `trims surrounding whitespace before sanitizing`() {
        val result = screenshotFileName("  Spaced Title  ", 5L)

        assertEquals("Spaced Title_5.jpg", result)
    }

    @Test
    fun `falls back to a default name when the title is blank`() {
        val result = screenshotFileName("   ", 123L)

        assertEquals("screenshot_123.jpg", result)
    }

    @Test
    fun `falls back to a default name when the title is empty`() {
        val result = screenshotFileName("", 999L)

        assertEquals("screenshot_999.jpg", result)
    }
}

package com.nourtube.app.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ScreenRecordServiceTest {

    @Test
    fun `builds an mp4 filename from the timestamp`() {
        val result = screenRecordingFileName(1_700_000_000_000L)

        assertEquals("NourTube_1700000000000.mp4", result)
    }

    @Test
    fun `different timestamps produce different filenames`() {
        val first = screenRecordingFileName(1L)
        val second = screenRecordingFileName(2L)

        assertNotEquals(first, second)
    }
}

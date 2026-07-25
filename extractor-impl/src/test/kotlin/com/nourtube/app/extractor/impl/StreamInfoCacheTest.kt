package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import java.io.IOException

/**
 * The user-facing half of the "Failed to fetch video details" fix. The old message printed an
 * internal id and a verb (`Failed to fetch video details for videoId="kgaIClin81c"`) across the info
 * panel, which told the owner nothing about whether to wait, retry, or give up.
 */
class StreamInfoCacheTest {

    @Test
    fun `content YouTube refuses to serve says so, and does not invite a pointless retry`() {
        val message = videoDetailsErrorMessage(ContentNotAvailableException("private"))
        assertTrue(message, message.contains("private") || message.contains("removed") || message.contains("blocked"))
        assertFalse("a permanent failure shouldn't ask the user to retry: $message", message.contains("try again"))
    }

    @Test
    fun `a network failure points at the connection`() {
        val message = videoDetailsErrorMessage(IOException("timeout"))
        assertTrue(message, message.contains("connection"))
        assertTrue(message, message.contains("try again"))
    }

    @Test
    fun `a transient extraction failure invites a retry`() {
        val message = videoDetailsErrorMessage(ExtractionException("bad cipher"))
        assertTrue(message, message.contains("try again"))
    }

    @Test
    fun `an unexpected error still produces something a person can read`() {
        val message = videoDetailsErrorMessage(IllegalStateException("boom"))
        assertTrue(message, message.isNotBlank())
        assertTrue(message, message.contains("try again"))
    }

    @Test
    fun `no message leaks an internal identifier at the user`() {
        val errors = listOf(
            ContentNotAvailableException("x"),
            IOException("x"),
            ExtractionException("x"),
            IllegalStateException("x"),
        )
        errors.forEach { error ->
            val message = videoDetailsErrorMessage(error)
            assertFalse(message, message.contains("videoId"))
            assertFalse(message, message.contains("StreamInfo"))
        }
    }

    @Test
    fun `every branch produces a distinct message`() {
        val messages = listOf(
            videoDetailsErrorMessage(ContentNotAvailableException("x")),
            videoDetailsErrorMessage(IOException("x")),
            videoDetailsErrorMessage(ExtractionException("x")),
            videoDetailsErrorMessage(IllegalStateException("x")),
        )
        assertEquals(messages.size, messages.toSet().size)
    }
}

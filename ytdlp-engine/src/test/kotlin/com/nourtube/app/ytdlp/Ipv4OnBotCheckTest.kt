package com.nourtube.app.ytdlp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class Ipv4OnBotCheckTest {

    private val attempts = mutableListOf<Boolean>()

    @Test
    fun `a bot check is retried once over ipv4`() = runBlocking {
        val result = ipv4OnBotCheck { forceIpv4 ->
            attempts += forceIpv4
            if (!forceIpv4) throw YtDlpException(YtDlpFailure.BOT_CHECK, "not a bot", null)
            "file"
        }
        assertEquals("file", result)
        assertEquals(listOf(false, true), attempts)
    }

    @Test
    fun `another failure is not retried here`() = runBlocking {
        try {
            ipv4OnBotCheck { forceIpv4 ->
                attempts += forceIpv4
                throw YtDlpException(YtDlpFailure.FORBIDDEN, "403", null)
            }
            fail("expected a YtDlpException")
        } catch (e: YtDlpException) {
            assertEquals(YtDlpFailure.FORBIDDEN, e.failure)
        }
        assertEquals(listOf(false), attempts)
    }
}

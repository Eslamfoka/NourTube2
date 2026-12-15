package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

/** YouTube refused the phone's IPv6 address and accepted its IPv4 one, for the same video. */
class AddressFamilyPreferenceTest {

    private val v4a = InetAddress.getByName("192.0.2.1")
    private val v4b = InetAddress.getByName("192.0.2.2")
    private val v6a = InetAddress.getByName("2001:db8::1")
    private val v6b = InetAddress.getByName("2001:db8::2")

    private class Refused : Exception("not a bot")

    @Test
    fun `the preferred family goes first and the other stays as fallback`() {
        val system = listOf(v6a, v6b, v4a, v4b) // Android's order
        assertEquals(listOf(v4a, v4b, v6a, v6b), orderByFamily(system, AddressFamily.IPV4))
        assertEquals(system, orderByFamily(system, AddressFamily.IPV6))
    }

    @Test
    fun `a network with only one family keeps its addresses`() {
        assertEquals(listOf(v6a), orderByFamily(listOf(v6a), AddressFamily.IPV4))
        assertEquals(listOf(v4a), orderByFamily(listOf(v4a), AddressFamily.IPV6))
    }

    @Test
    fun `a refused address is retried from the other and the working one is remembered`() {
        val preference = AddressFamilyPreference(AddressFamily.IPV6)
        val tried = mutableListOf<AddressFamily>()
        val result = retryFromOtherAddress(preference, { it is Refused }) {
            tried += preference.current
            if (preference.current == AddressFamily.IPV6) Result.failure(Refused()) else Result.success("ok")
        }
        assertEquals("ok", result.getOrNull())
        assertEquals(listOf(AddressFamily.IPV6, AddressFamily.IPV4), tried)
        assertEquals(AddressFamily.IPV4, preference.current)
    }

    @Test
    fun `both refused asks twice and reports it`() {
        var calls = 0
        val result = retryFromOtherAddress<String>(AddressFamilyPreference(), { it is Refused }) {
            calls++
            Result.failure(Refused())
        }
        assertEquals(2, calls)
        assertTrue(result.exceptionOrNull() is Refused)
    }

    @Test
    fun `any other failure, and success, is asked once and changes nothing`() {
        val preference = AddressFamilyPreference()
        var calls = 0
        retryFromOtherAddress<String>(preference, { it is Refused }) { calls++; Result.failure(IOException()) }
        retryFromOtherAddress(preference, { it is Refused }) { calls++; Result.success("ok") }
        assertEquals(2, calls)
        assertEquals(AddressFamily.IPV4, preference.current)
    }

    @Test
    fun `two requests refused together switch only once`() {
        val preference = AddressFamilyPreference()
        preference.switchFrom(AddressFamily.IPV4)
        preference.switchFrom(AddressFamily.IPV4)
        assertEquals(AddressFamily.IPV6, preference.current)
    }
}

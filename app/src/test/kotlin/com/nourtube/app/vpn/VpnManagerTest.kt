package com.nourtube.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnManagerTest {

    @Test
    fun `connect enables and records the country, disconnect clears enabled but keeps the country`() {
        val manager = VpnManager()
        val egypt = VPN_COUNTRIES.first()
        assertFalse(manager.status.value.enabled)

        manager.connect(egypt)
        assertTrue(manager.status.value.enabled)
        assertEquals(egypt, manager.status.value.country)

        manager.disconnect()
        assertFalse(manager.status.value.enabled)
        assertEquals(egypt, manager.status.value.country) // last country retained for convenience
    }

    @Test
    fun `endpointFor returns null until real endpoints are provisioned (scaffold)`() {
        assertNull(VpnManager().endpointFor(VPN_COUNTRIES.first()))
    }

    @Test
    fun `country catalog is Egypt-first and covers every region`() {
        assertEquals("Egypt", VPN_COUNTRIES.first().name)
        assertEquals(VpnRegion.entries.toSet(), VPN_COUNTRIES.map { it.region }.toSet())
        assertEquals(VpnRegion.entries.size, VPN_COUNTRIES_BY_REGION.size)
    }
}

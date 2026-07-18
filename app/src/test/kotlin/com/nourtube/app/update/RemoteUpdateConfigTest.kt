package com.nourtube.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteUpdateConfigTest {

    @Test
    fun `parses a full config`() {
        val json = """{"min_version_code":5,"kill":false,"message":"Please update","download_url":"https://x/app.apk"}"""
        val config = parseRemoteUpdateConfig(json)!!
        assertEquals(5L, config.minVersionCode)
        assertFalse(config.kill)
        assertEquals("Please update", config.message)
        assertEquals("https://x/app.apk", config.downloadUrl)
    }

    @Test
    fun `missing fields fall back to safe defaults`() {
        val config = parseRemoteUpdateConfig("{}")!!
        assertEquals(0L, config.minVersionCode)
        assertFalse(config.kill)
        assertEquals("", config.downloadUrl)
    }

    @Test
    fun `garbage input parses to null so the caller can fail open`() {
        assertNull(parseRemoteUpdateConfig("not json"))
        assertNull(parseRemoteUpdateConfig(""))
        assertNull(parseRemoteUpdateConfig("[]"))
    }

    @Test
    fun `blocks an install older than the version floor`() {
        val config = RemoteUpdateConfig(minVersionCode = 5)
        assertTrue(config.blocks(installedVersionCode = 4))
        assertFalse(config.blocks(installedVersionCode = 5))
        assertFalse(config.blocks(installedVersionCode = 6))
    }

    @Test
    fun `kill blocks every install regardless of version`() {
        val config = RemoteUpdateConfig(minVersionCode = 0, kill = true)
        assertTrue(config.blocks(installedVersionCode = 999))
    }
}

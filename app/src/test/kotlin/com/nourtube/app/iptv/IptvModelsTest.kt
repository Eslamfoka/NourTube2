package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvModelsTest {

    private val creds = IptvCredentials("http://host:8080", "user", "pass")

    @Test
    fun `live stream url defaults to ts`() {
        assertEquals(
            "http://host:8080/live/user/pass/123.ts",
            xtreamLiveStreamUrl(creds, "123"),
        )
    }

    @Test
    fun `live stream url honors an explicit extension`() {
        assertEquals(
            "http://host:8080/live/user/pass/123.m3u8",
            xtreamLiveStreamUrl(creds, "123", extension = "m3u8"),
        )
    }

    @Test
    fun `normalize adds scheme and strips slash and player_api`() {
        assertEquals("http://host:8080", normalizeIptvServerUrl("host:8080/"))
        assertEquals("http://host:8080", normalizeIptvServerUrl("http://host:8080/player_api.php"))
        assertEquals("", normalizeIptvServerUrl("   "))
    }

    @Test
    fun `api url builds login and action urls`() {
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass",
            xtreamApiUrl(creds),
        )
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass&action=get_live_streams&category_id=5",
            xtreamApiUrl(creds, action = "get_live_streams", categoryId = "5"),
        )
    }

    @Test
    fun `auth success requires auth 1 and a non-blocked status`() {
        assertTrue(parseXtreamAuthSuccess("""{"user_info":{"auth":1,"status":"Active"}}"""))
        assertTrue(parseXtreamAuthSuccess("""{"user_info":{"auth":1}}"""))
        assertFalse(parseXtreamAuthSuccess("""{"user_info":{"auth":0}}"""))
        assertFalse(parseXtreamAuthSuccess("""{"user_info":{"auth":1,"status":"Banned"}}"""))
        assertFalse(parseXtreamAuthSuccess("not json"))
    }

    @Test
    fun `parses categories and drops blank entries`() {
        val json = """[{"category_id":"1","category_name":"News"},{"category_id":"","category_name":"X"}]"""
        assertEquals(listOf(IptvCategory("1", "News")), parseXtreamCategories(json))
    }

    @Test
    fun `parses live streams and drops entries with no stream id`() {
        val json = """[{"stream_id":123,"name":"CNN","stream_icon":"http://logo","category_id":"1"},{"name":"noid"}]"""
        assertEquals(
            listOf(IptvChannel("123", "CNN", "http://logo", "1")),
            parseXtreamLiveStreams(json),
        )
    }
}

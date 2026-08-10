package com.nourtube.app.tiktok

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule these tests protect: **no lookup may depend solely on an endpoint tikwm has walled off.**
 *
 * That is the exact defect this round fixed. Round 21 moved `@user` onto keyword search when
 * `/api/user/posts` started answering 403, and `#hashtag` fell back the same way. On 2026-08-10
 * keyword search itself went behind Cloudflare — so every one of those fallbacks pointed at a dead
 * endpoint and the whole TikTok tab failed at once, including the owner's Arabic searches.
 *
 * Measured the same day, from the owner's own network (403 bodies were Cloudflare "Just a
 * moment..." challenge pages, i.e. bot protection, NOT a blocked network):
 *
 * | endpoint               | result |
 * |------------------------|--------|
 * | `/api/?url=`           | 200    |
 * | `/api/feed/list`       | 200    |
 * | `/api/challenge/posts` | 200    |
 * | `/api/feed/search`     | 403    |
 * | `/api/user/posts`      | 403    |
 */
class TikTokLookupPlanTest {

    @Test
    fun `keyword search tries the working hashtag endpoint before the blocked search endpoint`() {
        val paths = tikwmLookupPaths(TikTokLookup.KEYWORD, "cat")
        assertTrue("hashtag endpoint should be first", paths.first().startsWith("/api/challenge/posts"))
        assertTrue("blocked search kept as a last resort", paths.last().startsWith("/api/feed/search"))
    }

    /**
     * The regression guard. Had this existed, Round 21's change could not have shipped a plan whose
     * every entry was a 403 — which is what made a single endpoint going dark break four features.
     */
    @Test
    fun `every lookup includes at least one endpoint that is not Cloudflare-walled`() {
        val blocked = listOf("/api/feed/search", "/api/user/posts")
        for (lookup in TikTokLookup.values()) {
            val paths = tikwmLookupPaths(lookup, "term")
            assertTrue("$lookup produced no endpoints at all", paths.isNotEmpty())
            assertTrue(
                "$lookup relies only on walled endpoints: $paths",
                paths.any { path -> blocked.none { path.startsWith(it) } },
            )
        }
    }

    @Test
    fun `user lookup falls back to the handle as a hashtag, not to keyword search`() {
        val paths = tikwmLookupPaths(TikTokLookup.USER, "tiktok")
        assertTrue("the correct endpoint stays first", paths.first().startsWith("/api/user/posts"))
        assertTrue(
            "fallback must be the working hashtag endpoint",
            paths.any { it.startsWith("/api/challenge/posts") && it.contains("tiktok") },
        )
    }

    @Test
    fun `trending falls back to a hashtag feed rather than the dead keyword search`() {
        val paths = tikwmLookupPaths(TikTokLookup.TRENDING, "")
        assertTrue("trending feed first", paths.first().startsWith("/api/feed/list"))
        assertTrue(
            "fallback must not be keyword search",
            paths.none { it.startsWith("/api/feed/search") },
        )
        assertTrue(paths.any { it.startsWith("/api/challenge/posts") })
    }

    /**
     * The owner searched "وكلي خراب" and "يا الله". A raw Arabic term in a query string is not just
     * untidy -- it is a malformed request, so this is on the path that actually failed for them.
     */
    @Test
    fun `terms are URL-encoded, including Arabic and spaces`() {
        val paths = tikwmLookupPaths(TikTokLookup.KEYWORD, "وكلي خراب")
        for (path in paths) {
            assertTrue("unencoded space in $path", !path.contains(" "))
            assertTrue("unencoded Arabic in $path", path.none { it.code > 127 })
        }
        assertTrue(paths.any { it.contains("%") })
    }

    @Test
    fun `a blank term yields no term-based lookups`() {
        for (lookup in listOf(TikTokLookup.KEYWORD, TikTokLookup.USER, TikTokLookup.HASHTAG)) {
            assertEquals("$lookup should not query on a blank term", emptyList<String>(), tikwmLookupPaths(lookup, "   "))
        }
    }

    @Test
    fun `leading at-sign and hash are stripped before querying`() {
        assertTrue(tikwmLookupPaths(TikTokLookup.USER, "@tiktok").first().contains("unique_id=tiktok"))
        assertTrue(tikwmLookupPaths(TikTokLookup.HASHTAG, "#fyp").first().contains("challenge_name=fyp"))
    }

    // ---- failure messages -----------------------------------------------------------------------

    /**
     * The owner saw "your network may block www.tikwm.com" on an HTTP 403 and went looking at their
     * phone and their connection. A 403 is the opposite of unreachable: the server answered.
     */
    @Test
    fun `a 403 is not reported as a network problem`() {
        val message = tikTokFailureMessage("HTTP 403")
        assertTrue("must not blame the user's network", !message.contains("connection problem"))
        assertTrue(message.contains("not your phone, your connection, or the app"))
        assertTrue("should point at what still works", message.contains("#hashtag"))
    }

    @Test
    fun `a genuine connection failure IS reported as a network problem`() {
        val message = tikTokFailureMessage("UnknownHostException: www.tikwm.com")
        assertTrue(message.contains("connection problem"))
        assertTrue("VPN is the common cause on this owner's phone", message.contains("VPN"))
    }

    @Test
    fun `a rate limit tells the user to wait rather than that anything is broken`() {
        val message = tikTokFailureMessage("""{"code":-1,"msg":"Free Api Limit"}""")
        assertTrue(message.contains("one per second"))
        assertTrue(!message.contains("blocked"))
    }

    @Test
    fun `an unrecognised failure still carries its reason instead of being swallowed`() {
        assertTrue(tikTokFailureMessage("weird parser explosion").contains("weird parser explosion"))
    }
}

package com.nourtube.app.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.11.9: the resolver stops guessing why a link failed.
 *
 * The reported bug was that **public** Facebook videos came back labelled private. The cause was not
 * a privacy check -- it was that every failure collapsed to `null` and one hardcoded sentence naming
 * "private" was shown for all of them. These tests pin the two properties that make that
 * impossible to reintroduce:
 *
 * 1. cobalt's own error code decides the reason;
 * 2. only [ResolveFailure.LoginRequired] is allowed to say "private" or "login".
 */
class ResolveOutcomeTest {

    // --- code mapping ------------------------------------------------------------------------

    @Test
    fun `genuinely restricted content maps to LoginRequired`() {
        listOf(
            "error.api.content.video.private",
            "error.api.content.post.private",
            "error.api.content.video.age",
            "error.api.youtube.login",
        ).forEach { assertEquals(it, ResolveFailure.LoginRequired, cobaltFailureFor(it)) }
    }

    @Test
    fun `deleted or missing content maps to Unavailable`() {
        listOf(
            "error.api.content.video.unavailable",
            "error.api.content.post.unavailable",
            "error.api.content.video.region",
            "error.api.fetch.empty",
        ).forEach { assertEquals(it, ResolveFailure.Unavailable, cobaltFailureFor(it)) }
    }

    /**
     * The measured cause of the owner's bug: cobalt refuses short links, and `fb.watch/…` is what
     * the Android share sheet produces. It is Unsupported rather than Temporary because retrying it
     * unchanged can never work -- the engine must expand it first.
     */
    @Test
    fun `a short link refusal maps to Unsupported, not private`() {
        assertEquals(ResolveFailure.Unsupported, cobaltFailureFor("error.api.fetch.short_link"))
    }

    @Test
    fun `unsupported services map to Unsupported`() {
        listOf(
            "error.api.link.unsupported",
            "error.api.service.unsupported",
            "error.api.service.disabled",
            "error.api.link.invalid",
        ).forEach { assertEquals(it, ResolveFailure.Unsupported, cobaltFailureFor(it)) }
    }

    /**
     * The load-bearing default. Community instances run different cobalt versions, so unknown codes
     * are normal. An unknown failure must never be presented as proof the video is private -- that
     * is precisely the bug being fixed.
     */
    @Test
    fun `an unknown error code maps to Temporary rather than LoginRequired`() {
        listOf(
            "error.api.something.new",
            "error.api.fetch.rate",
            "error.api.fetch.fail",
            "error.api.generic",
            "",
        ).forEach { assertEquals(it, ResolveFailure.Temporary, cobaltFailureFor(it)) }
    }

    // --- the invariant that fixes the reported regression ------------------------------------

    /**
     * Only LoginRequired may claim the video is private or needs a login.
     *
     * Asserted over **every** enum value rather than the interesting ones, so a reason added later
     * cannot quietly opt back into the wording that caused this release.
     */
    @Test
    fun `no failure except LoginRequired mentions private or login`() {
        ResolveFailure.entries.forEach { reason ->
            val message = resolveFailureMessage(reason, "Facebook").lowercase()
            val claimsPrivate = message.contains("private") || message.contains("login")
            if (reason == ResolveFailure.LoginRequired) {
                assertTrue("LoginRequired should say so", claimsPrivate)
            } else {
                assertFalse("$reason must not claim private/login: $message", claimsPrivate)
            }
        }
    }

    @Test
    fun `every failure message names the source and is non-empty`() {
        ResolveFailure.entries.forEach { reason ->
            val message = resolveFailureMessage(reason, "Instagram")
            assertTrue(reason.toString(), message.isNotBlank())
            assertTrue(reason.toString(), message.contains("Instagram"))
        }
    }

    // --- parseCobaltOutcome ------------------------------------------------------------------

    @Test
    fun `a tunnel response resolves`() {
        val json = """{"status":"tunnel","url":"https://cdn.example/video.mp4","filename":"clip.mp4"}"""
        val outcome = parseCobaltOutcome(json, "https://www.facebook.com/watch/?v=1")
        assertTrue(outcome is ResolveOutcome.Resolved)
        assertEquals("https://cdn.example/video.mp4", (outcome as ResolveOutcome.Resolved).video.playUrl)
    }

    /** The shape a real public Facebook video answered with when probed live. */
    @Test
    fun `a redirect response for a public facebook video resolves`() {
        val json = """{"status":"redirect","url":"https://video-fra3-1.xx.fbcdn.net/o1/v/t2/f2/m412/AQO.mp4?_nc_cat=101"}"""
        val outcome = parseCobaltOutcome(json, "https://www.facebook.com/watch/?v=10153231379946729")
        assertTrue(outcome is ResolveOutcome.Resolved)
    }

    @Test
    fun `an error response keeps its code and maps its reason`() {
        val json = """{"status":"error","error":{"code":"error.api.fetch.short_link"}}"""
        val outcome = parseCobaltOutcome(json, "https://fb.watch/abc/")
        assertTrue(outcome is ResolveOutcome.Failed)
        outcome as ResolveOutcome.Failed
        assertEquals(ResolveFailure.Unsupported, outcome.reason)
        assertEquals("error.api.fetch.short_link", outcome.detail)
    }

    @Test
    fun `a genuinely private video is still reported as login required`() {
        val json = """{"status":"error","error":{"code":"error.api.content.video.private"}}"""
        val outcome = parseCobaltOutcome(json, "https://www.facebook.com/watch/?v=999")
        assertEquals(ResolveFailure.LoginRequired, (outcome as ResolveOutcome.Failed).reason)
    }

    @Test
    fun `a deleted video is reported as unavailable`() {
        val json = """{"status":"error","error":{"code":"error.api.content.video.unavailable"}}"""
        val outcome = parseCobaltOutcome(json, "https://www.facebook.com/watch/?v=999")
        assertEquals(ResolveFailure.Unavailable, (outcome as ResolveOutcome.Failed).reason)
    }

    /** A photo-only picker is NoVideo, which is different from failing to reach the page. */
    @Test
    fun `a photo-only picker is NoVideo`() {
        val json = """{"status":"picker","picker":[{"type":"photo","url":"https://cdn/x.jpg"}]}"""
        val outcome = parseCobaltOutcome(json, "https://www.instagram.com/p/abc/")
        assertEquals(ResolveFailure.NoVideo, (outcome as ResolveOutcome.Failed).reason)
    }

    /** Instagram must keep working exactly as before -- a video picker still resolves. */
    @Test
    fun `an instagram video picker still resolves`() {
        val json = """{"status":"picker","picker":[{"type":"video","url":"https://cdn/reel.mp4"}]}"""
        val outcome = parseCobaltOutcome(json, "https://www.instagram.com/reel/abc/")
        assertTrue(outcome is ResolveOutcome.Resolved)
        assertEquals("https://cdn/reel.mp4", (outcome as ResolveOutcome.Resolved).video.playUrl)
    }

    @Test
    fun `an unparseable body is temporary, not private`() {
        val outcome = parseCobaltOutcome("<html>502 Bad Gateway</html>", "https://www.facebook.com/watch/?v=1")
        assertEquals(ResolveFailure.Temporary, (outcome as ResolveOutcome.Failed).reason)
    }

    /** The legacy entry point must keep behaving exactly as it did, for its existing callers. */
    @Test
    fun `parseCobaltResponse still returns the video or null`() {
        val ok = """{"status":"tunnel","url":"https://cdn.example/video.mp4"}"""
        assertEquals("https://cdn.example/video.mp4", parseCobaltResponse(ok, "https://x/1")?.playUrl)
        val bad = """{"status":"error","error":{"code":"error.api.fetch.empty"}}"""
        assertEquals(null, parseCobaltResponse(bad, "https://x/1"))
    }
}

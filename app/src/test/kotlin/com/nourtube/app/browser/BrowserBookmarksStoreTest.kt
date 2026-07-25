package com.nourtube.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserBookmarksStoreTest {

    @Test
    fun `bookmarks round-trip through the encoding`() {
        val entries = listOf(
            BrowserBookmark("https://ahly.com", "الأهلي"),
            BrowserBookmark("https://filgoal.com", "FilGoal"),
        )
        assertEquals(entries, decodeBookmarks(encodeBookmarks(entries)))
    }

    @Test
    fun `decoding tolerates blank input and blank lines`() {
        assertTrue(decodeBookmarks(null).isEmpty())
        assertTrue(decodeBookmarks("").isEmpty())
        assertEquals(1, decodeBookmarks("\nhttps://a.com\tA\n\n").size)
    }

    @Test
    fun `a bookmark with no title falls back to its url`() {
        assertEquals("https://a.com", decodeBookmarks("https://a.com")[0].title)
    }

    @Test
    fun `visit counts round-trip and survive a missing title`() {
        val counts = listOf(SiteVisits("ahly.com", "الأهلي", 12), SiteVisits("filgoal.com", "FilGoal", 3))
        assertEquals(counts, decodeVisitCounts(encodeVisitCounts(counts)))
        assertEquals("a.com", decodeVisitCounts("a.com\t5")[0].title)
    }

    @Test
    fun `a visit-count row with no usable count is dropped rather than throwing`() {
        assertTrue(decodeVisitCounts("a.com\tnot-a-number\tA").isEmpty())
        assertTrue(decodeVisitCounts("\t3\tA").isEmpty())
    }

    @Test
    fun `top sites rank by visit count`() {
        val counts = listOf(
            SiteVisits("rare.com", "Rare", 1),
            SiteVisits("often.com", "Often", 50),
            SiteVisits("sometimes.com", "Sometimes", 10),
        )
        val ranked = rankTopSites(counts, pinned = emptyList(), hidden = emptySet())
        assertEquals(listOf("Often", "Sometimes", "Rare"), ranked.map { it.title })
    }

    @Test
    fun `a pinned site holds the first slot even with fewer visits`() {
        val counts = listOf(SiteVisits("often.com", "Often", 50), SiteVisits("rare.com", "Rare", 1))
        val ranked = rankTopSites(counts, pinned = listOf("https://rare.com"), hidden = emptySet())
        assertEquals("Rare", ranked.first().title)
        assertTrue(ranked.first().isPinned)
        // …and it isn't listed twice.
        assertEquals(1, ranked.count { hostOf(it.url) == "rare.com" })
    }

    @Test
    fun `a pinned site that was never visited still appears`() {
        val ranked = rankTopSites(emptyList(), pinned = listOf("https://www.newsite.com"), hidden = emptySet())
        assertEquals(1, ranked.size)
        assertEquals("newsite.com", ranked[0].title)
        assertEquals(0, ranked[0].visits)
    }

    @Test
    fun `a hidden site stays hidden no matter how often it is visited`() {
        val counts = listOf(SiteVisits("gone.com", "Gone", 500), SiteVisits("kept.com", "Kept", 1))
        val ranked = rankTopSites(counts, pinned = emptyList(), hidden = setOf("gone.com"))
        assertEquals(listOf("Kept"), ranked.map { it.title })
    }

    @Test
    fun `hiding beats pinning`() {
        val ranked = rankTopSites(
            counts = listOf(SiteVisits("x.com", "X", 9)),
            pinned = listOf("https://x.com"),
            hidden = setOf("x.com"),
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `top sites never overflow the tile row`() {
        val counts = (1..30).map { SiteVisits("site$it.com", "Site $it", it) }
        assertEquals(TOP_SITE_SLOTS, rankTopSites(counts, emptyList(), emptySet()).size)
    }

    @Test
    fun `a fresh install still has tiles to show`() {
        val defaults = defaultTopSites()
        assertEquals(TOP_SITE_SLOTS, defaults.size)
        assertTrue(defaults.none { it.isPinned })
    }

    @Test
    fun `hostOf strips scheme and www, and falls back to the raw input`() {
        assertEquals("filgoal.com", hostOf("https://www.filgoal.com/matches/1"))
        assertEquals("ahly.com", hostOf("http://ahly.com"))
        assertEquals("not a url", hostOf("not a url"))
    }

    @Test
    fun `the new tab page url is recognised as internal`() {
        assertTrue(isNewTabUrl(BROWSER_HOME_URL))
        assertTrue(isNewTabUrl(""))
        assertFalse(isNewTabUrl("https://www.google.com"))
    }
}

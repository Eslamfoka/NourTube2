package com.nourtube.app.iptv

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvPositionStoreTest {

    private fun position(
        key: String = "movie:1",
        positionMs: Long = 60_000,
        durationMs: Long = 600_000,
        updatedAt: Long = 1_000,
    ) = IptvPlaybackPosition(
        key = key,
        kind = key.substringBefore(':'),
        contentId = key.substringAfter(':'),
        title = "Title $key",
        posterUrl = "http://x/p.jpg",
        ext = "m3u8",
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAt = updatedAt,
        seriesId = if (key.startsWith("series")) "s9" else "",
    )

    @Test
    fun `encode and parse round-trip`() {
        val positions = listOf(position("movie:1"), position("series:9", updatedAt = 2_000))
        assertEquals(positions, parsePlaybackPositions(encodePlaybackPositions(positions)))
    }

    @Test
    fun `parse garbage returns empty`() {
        assertTrue(parsePlaybackPositions("not json").isEmpty())
        assertTrue(parsePlaybackPositions("{}").isEmpty())
        assertTrue(parsePlaybackPositions("").isEmpty())
    }

    @Test
    fun `save upserts by key and orders by updatedAt desc`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(position("movie:1", updatedAt = 1_000))
        store.save(position("movie:2", updatedAt = 3_000))
        store.save(position("movie:1", positionMs = 90_000, updatedAt = 5_000))

        val positions = store.positions.first()
        assertEquals(2, positions.size)
        assertEquals("movie:1", positions[0].key)
        assertEquals(90_000L, positions[0].positionMs)
        assertEquals("movie:2", positions[1].key)
    }

    @Test
    fun `saving at 95 percent or more removes the entry instead`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(position("movie:1", positionMs = 100_000, durationMs = 600_000))
        store.save(position("movie:1", positionMs = 570_000, durationMs = 600_000)) // 95%
        assertTrue(store.positions.first().isEmpty())
    }

    @Test
    fun `remove and clearAll`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(position("movie:1"))
        store.save(position("movie:2"))
        store.remove("movie:1")
        assertEquals(listOf("movie:2"), store.positions.first().map { it.key })
        store.clearAll()
        assertTrue(store.positions.first().isEmpty())
    }
}

package com.nourtube.app

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQueueTest {

    private fun video(id: String) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
    )

    @Test
    fun `items starts empty`() {
        val queue = PlayQueue()

        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `add appends to the end`() {
        val queue = PlayQueue()

        queue.add(video("v1"))
        queue.add(video("v2"))

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `add ignores a video whose id is already queued`() {
        val queue = PlayQueue()
        val first = video("v1")
        val duplicate = first.copy(title = "Different title, same id")

        queue.add(first)
        queue.add(duplicate)

        assertEquals(1, queue.items.value.size)
        assertEquals("Video v1", queue.items.value.single().title)
    }

    @Test
    fun `remove drops the matching video by id`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.remove("v1")

        assertEquals(listOf("v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `remove is a no-op when the id is not queued`() {
        val queue = PlayQueue()
        queue.add(video("v1"))

        queue.remove("does-not-exist")

        assertEquals(listOf("v1"), queue.items.value.map { it.id })
    }

    @Test
    fun `popNext returns and removes the first queued video, in FIFO order`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))
        queue.add(video("v3"))

        val first = queue.popNext()
        val second = queue.popNext()

        assertEquals("v1", first?.id)
        assertEquals("v2", second?.id)
        assertEquals(listOf("v3"), queue.items.value.map { it.id })
    }

    @Test
    fun `popNext returns null when the queue is empty`() {
        val queue = PlayQueue()

        assertNull(queue.popNext())
    }

    @Test
    fun `clear empties the queue`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.clear()

        assertTrue(queue.items.value.isEmpty())
    }
}

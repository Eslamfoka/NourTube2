package com.nourtube.app.feature.downloads

import com.nourtube.app.feature.downloads.RowAction.CANCEL
import com.nourtube.app.feature.downloads.RowAction.DELETE_FILE
import com.nourtube.app.feature.downloads.RowAction.OPEN
import com.nourtube.app.feature.downloads.RowAction.PAUSE
import com.nourtube.app.feature.downloads.RowAction.REMOVE
import com.nourtube.app.feature.downloads.RowAction.RESUME
import com.nourtube.app.feature.downloads.RowAction.RETRY
import com.nourtube.app.feature.downloads.ytdlp.LinkJob
import com.nourtube.app.feature.downloads.ytdlp.decodeLinkJobs
import com.nourtube.app.feature.downloads.ytdlp.encodeLinkJobs
import com.nourtube.app.feature.downloads.ytdlp.speedLimitLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadManagerActionsTest {

    private val job = LinkJob("k", "https://x", "T", "sel", false, null, null, "w")

    @Test
    fun `other downloads keep plain cancel and remove`() {
        assertEquals(listOf(CANCEL), rowActions(DownloadStatus.Running(0.5f), null))
        assertEquals(listOf(CANCEL), rowActions(DownloadStatus.Queued, null))
        assertEquals(listOf(REMOVE), rowActions(DownloadStatus.Succeeded, null))
        assertEquals(listOf(REMOVE), rowActions(DownloadStatus.Failed(), null))
    }

    @Test
    fun `link downloads can pause while running and resume while paused`() {
        assertEquals(listOf(PAUSE, CANCEL), rowActions(DownloadStatus.Running(null), job))
        assertEquals(listOf(PAUSE, CANCEL), rowActions(DownloadStatus.Queued, job))
        // A paused job's WorkManager request is CANCELLED, but the row must still offer Resume.
        assertEquals(listOf(RESUME, CANCEL), rowActions(DownloadStatus.Failed(cancelled = true), job.copy(paused = true)))
    }

    @Test
    fun `finished link downloads open or delete their file`() {
        assertEquals(listOf(OPEN, DELETE_FILE, REMOVE), rowActions(DownloadStatus.Succeeded, job.copy(savedUri = "content://x")))
        assertEquals(listOf(REMOVE), rowActions(DownloadStatus.Succeeded, job))
    }

    @Test
    fun `failed link downloads can retry`() {
        assertEquals(listOf(RETRY, REMOVE), rowActions(DownloadStatus.Failed(), job))
        assertEquals(listOf(REMOVE), rowActions(DownloadStatus.Failed(cancelled = true), job))
    }

    @Test
    fun `search matches every word in any case and order`() {
        assertTrue(matchesSearch("Big Buck Bunny 60fps (1440p60)", "bunny big"))
        assertTrue(matchesSearch("anything", "   "))
        assertFalse(matchesSearch("Big Buck Bunny", "bunny cat"))
    }

    @Test
    fun `jobs survive a save and load, and junk loads as nothing`() {
        val jobs = listOf(
            job,
            job.copy(key = "k2", infoJsonPath = "/i.json", estimatedBytes = 99, paused = true, savedUri = "content://s", audioOnly = true, title = "عنوان | x"),
        )
        assertEquals(jobs, decodeLinkJobs(encodeLinkJobs(jobs)))
        assertEquals(emptyList<LinkJob>(), decodeLinkJobs("not json"))
        assertEquals(emptyList<LinkJob>(), decodeLinkJobs(null))
        assertEquals(1, decodeLinkJobs("""[{"key":"a","url":"u","format":"f","work":"w"},{"key":"broken"}]""").size)
    }

    @Test
    fun `speed labels`() {
        assertEquals("512 KB/s", speedLimitLabel(512L * 1024))
        assertEquals("2 MB/s", speedLimitLabel(2L * 1024 * 1024))
    }
}

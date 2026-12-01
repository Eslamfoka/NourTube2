package com.nourtube.app.feature.downloads.ytdlp

import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpDownloadRequest
import com.nourtube.app.ytdlp.YtDlpEngine
import com.nourtube.app.ytdlp.YtDlpException
import com.nourtube.app.ytdlp.YtDlpFailure
import com.nourtube.app.ytdlp.YtDlpProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyzeLinkViewModelTest {

    private val option = QualityOption(QualityOption.Kind.VIDEO, "720p", "sel", "mp4", 10L, 720)
    private val media = AnalyzedMedia("https://x/v", "Title", null, 10, null, "Site", listOf(option), null)

    private class FakeEngine(var result: () -> AnalyzedMedia) : YtDlpEngine {
        override val updating = kotlinx.coroutines.flow.MutableStateFlow(false)
        val analyzed = mutableListOf<String>()
        override suspend fun ensureReady() = Unit
        override suspend fun analyze(url: String): AnalyzedMedia {
            analyzed += url
            return result()
        }
        override suspend fun download(request: YtDlpDownloadRequest, workDir: File, processId: String, onProgress: (YtDlpProgress) -> Unit): File =
            error("not used")
        override fun cancel(processId: String) = false
        override suspend fun update(): String? = "2026.11.30"
        override suspend fun version(): String? = null
    }

    private class FakeQueue : LinkDownloadQueue {
        val enqueued = mutableListOf<Pair<AnalyzedMedia, QualityOption>>()
        val cancelled = mutableListOf<String>()
        override fun enqueue(media: AnalyzedMedia, option: QualityOption): String {
            enqueued += media to option
            return "job-${enqueued.size}"
        }
        override fun pause(key: String) = Unit
        override fun resume(key: String) = Unit
        override fun cancel(key: String) { cancelled += key }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shared text is reduced to its link and analyzed`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue())
        vm.analyzeShared("Look at this! https://www.instagram.com/reel/abc/?igsh=1 via app")
        assertEquals(listOf("https://www.instagram.com/reel/abc/?igsh=1"), engine.analyzed)
        assertEquals(AnalyzeUiState.Phase.Ready(media), vm.state.value.phase)
    }

    @Test
    fun `text without a link is an error, and nothing is analyzed`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue())
        vm.onInputChange("hello")
        vm.analyze()
        assertTrue(engine.analyzed.isEmpty())
        assertEquals(YtDlpFailure.UNSUPPORTED_URL, (vm.state.value.phase as AnalyzeUiState.Phase.Error).failure)
    }

    @Test
    fun `engine failure keeps its reason and detail for the error card`() {
        val engine = FakeEngine { throw YtDlpException(YtDlpFailure.PRIVATE, "ERROR: Private video") }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue())
        vm.analyzeShared("https://youtu.be/x")
        val error = vm.state.value.phase as AnalyzeUiState.Phase.Error
        assertEquals(YtDlpFailure.PRIVATE, error.failure)
        assertEquals("ERROR: Private video", error.detail)
    }

    @Test
    fun `picking a quality enqueues exactly that option`() {
        val queue = FakeQueue()
        val vm = AnalyzeLinkViewModel(FakeEngine { media }, queue)
        vm.analyzeShared("https://x/v")
        vm.download(option)
        assertEquals(listOf(media to option), queue.enqueued)
    }

    @Test
    fun `undo from the snackbar cancels that exact job`() {
        val queue = FakeQueue()
        val vm = AnalyzeLinkViewModel(FakeEngine { media }, queue)
        vm.analyzeShared("https://x/v")
        vm.download(option)
        vm.cancelDownload("job-1")
        assertEquals(listOf("job-1"), queue.cancelled)
    }

    @Test
    fun `the same shared link twice is analyzed once`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue())
        vm.analyzeShared("https://x/v")
        vm.analyzeShared("https://x/v")
        assertEquals(1, engine.analyzed.size)
    }
}

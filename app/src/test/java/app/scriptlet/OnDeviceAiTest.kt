package app.scriptlet

import app.scriptlet.engine.AiException
import app.scriptlet.engine.AiStatus
import app.scriptlet.engine.AiTextClient
import app.scriptlet.engine.OnDeviceAi
import app.scriptlet.ui.AiReport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * The on-device AI state machine, exercised through a fake client: status
 * caching, the probe path (status check fails, generation still works),
 * the fail-fast states, and the single retry. Mirrors the Horihori guide's
 * test pattern (fake client with a response queue + call counts).
 */
class OnDeviceAiTest {

    private class FakeAiClient(
        var status: AiStatus = AiStatus.AVAILABLE,
        var statusError: Exception? = null,
        var downloadOk: Boolean = true,
    ) : AiTextClient {
        val generateQueue = ArrayDeque<Result<String>>()
        var statusCalls = 0
        var generateCalls = 0
        var downloadCalls = 0

        override suspend fun checkStatus(): AiStatus {
            statusCalls++
            statusError?.let { throw it }
            return status
        }

        override suspend fun downloadModel(): Boolean {
            downloadCalls++
            return downloadOk
        }

        override suspend fun generate(prompt: String): String {
            generateCalls++
            val next = generateQueue.removeFirstOrNull()
                ?: Result.success("生成テキスト")
            return next.getOrThrow()
        }
    }

    private lateinit var fake: FakeAiClient
    private var originalClient: AiTextClient? = null
    private var originalRetryDelay: Long = 1_000L

    @Before
    fun setUp() {
        fake = FakeAiClient()
        originalClient = OnDeviceAi.client
        originalRetryDelay = OnDeviceAi.retryDelayMs
        OnDeviceAi.client = fake
        OnDeviceAi.retryDelayMs = 0L
        OnDeviceAi.resetForTest()
    }

    @After
    fun tearDown() {
        originalClient?.let { OnDeviceAi.client = it }
        OnDeviceAi.retryDelayMs = originalRetryDelay
        OnDeviceAi.resetForTest()
    }

    @Test
    fun generatesWhenAvailable() = runBlocking {
        fake.generateQueue.add(Result.success("こんにちは"))
        assertEquals("こんにちは", OnDeviceAi.generate("テスト"))
        assertEquals(1, fake.generateCalls)
    }

    @Test
    fun probeWhenStatusCheckFails() = runBlocking {
        // Status check throws, but generation itself works: the probe must
        // still deliver text (the Pixel-class device from the guide).
        fake.statusError = RuntimeException("checkStatus unsupported")
        fake.generateQueue.add(Result.success("プローブ成功"))
        assertEquals("プローブ成功", OnDeviceAi.generate("テスト"))
        assertEquals(AiStatus.CHECK_FAILED, OnDeviceAi.diagnose())
    }

    @Test
    fun retriesOnceAfterFirstGenerationFailure() = runBlocking {
        fake.generateQueue.add(Result.failure(RuntimeException("AICore warming up")))
        fake.generateQueue.add(Result.success("2回目で成功"))
        assertEquals("2回目で成功", OnDeviceAi.generate("テスト"))
        assertEquals(2, fake.generateCalls)
    }

    @Test
    fun throwsAfterTwoFailuresAndKeepsDetail() = runBlocking {
        fake.generateQueue.add(Result.failure(RuntimeException("boom-1")))
        fake.generateQueue.add(Result.failure(RuntimeException("boom-2")))
        try {
            OnDeviceAi.generate("テスト")
            fail("expected AiException")
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("生成に失敗"))
        }
        assertEquals(2, fake.generateCalls)
        assertTrue(OnDeviceAi.lastErrorDetail.contains("boom-2"))
    }

    @Test
    fun needsDownloadFailsFastWithoutGenerating() = runBlocking {
        fake.status = AiStatus.NEEDS_DOWNLOAD
        try {
            OnDeviceAi.generate("テスト")
            fail("expected AiException")
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("準備できていません"))
        }
        assertEquals(0, fake.generateCalls)
    }

    @Test
    fun unavailableFailsFast() = runBlocking {
        fake.status = AiStatus.UNAVAILABLE
        try {
            OnDeviceAi.generate("テスト")
            fail("expected AiException")
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("使えません"))
        }
        assertEquals(0, fake.generateCalls)
    }

    @Test
    fun prepareModelMarksAvailable() = runBlocking {
        fake.status = AiStatus.NEEDS_DOWNLOAD
        assertEquals(AiStatus.NEEDS_DOWNLOAD, OnDeviceAi.diagnose())
        assertEquals(AiStatus.AVAILABLE, OnDeviceAi.prepareModel())
        assertEquals(1, fake.downloadCalls)
        fake.generateQueue.add(Result.success("準備後に生成"))
        assertEquals("準備後に生成", OnDeviceAi.generate("テスト"))
    }

    @Test
    fun prepareModelDoesNotTrustCompletionOnAnUnsupportedDevice() = runBlocking {
        // ML Kit reports a completed download even without AICore.
        fake.status = AiStatus.UNAVAILABLE
        assertEquals(AiStatus.UNAVAILABLE, OnDeviceAi.prepareModel())
        // A failing status check does not undo a completed download.
        fake.statusError = RuntimeException("checkStatus unsupported")
        assertEquals(AiStatus.AVAILABLE, OnDeviceAi.prepareModel())
    }

    @Test
    fun prepareModelReportsTheStatusWhenNothingWasDownloaded() = runBlocking {
        fake.downloadOk = false
        for (status in listOf(AiStatus.UNAVAILABLE, AiStatus.DOWNLOADING, AiStatus.NEEDS_DOWNLOAD)) {
            fake.status = status
            assertEquals(status, OnDeviceAi.prepareModel())
        }
        // Already on the device: nothing to download, and it is usable.
        fake.status = AiStatus.AVAILABLE
        assertEquals(AiStatus.AVAILABLE, OnDeviceAi.prepareModel())
    }

    @Test
    fun rejectsBlankAndOverlongPrompts() = runBlocking {
        try {
            OnDeviceAi.generate("  ")
            fail("expected AiException for blank prompt")
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("空です"))
        }
        try {
            OnDeviceAi.generate("あ".repeat(OnDeviceAi.MAX_PROMPT_CHARS + 1))
            fail("expected AiException for overlong prompt")
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("長すぎます"))
        }
        assertEquals(0, fake.generateCalls)
    }

    @Test
    fun reportStartsWithTheLatestGeneratedText() {
        assertEquals("${AiReport.FORM_URL}?usp=pp_url&embedded=true", AiReport.formUrl("  "))
        val url = AiReport.formUrl("変な 文章&x=1")
        assertTrue(url, url.endsWith("%E5%A4%89%E3%81%AA+%E6%96%87%E7%AB%A0%26x%3D1"))
        assertEquals(AiReport.formUrl("a".repeat(AiReport.MAX_PREFILL_CHARS)), AiReport.formUrl("a".repeat(5_000)))
    }

    @Test
    fun reportDialogKeepsToTheForm() {
        assertTrue(AiReport.staysInDialog(AiReport.formUrl("x")))
        assertTrue(AiReport.staysInDialog(AiReport.FORM_URL.replace("viewform", "formResponse")))
        assertFalse(AiReport.staysInDialog("https://policies.google.com/terms"))
        assertTrue(AiReport.usesAi("line = await AI.generate(\"x\");"))
        assertFalse(AiReport.usesAi("const AIR = 1; generate();"))
    }
}

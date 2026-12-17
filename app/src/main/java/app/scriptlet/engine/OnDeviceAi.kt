package app.scriptlet.engine

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * On-device AI (Gemini Nano via ML Kit GenAI Prompt), exposed to scripts as
 * `AI.generate(prompt)`. Ported from the Horihori integration guide
 * (端末AI組み込みガイド) and the personal-color-check precedent:
 *
 * - The state machine sits between scripts and the raw ML Kit client, so a
 *   device whose status check fails still gets a direct generation probe.
 * - Generation is retried exactly once (AICore often fails its first call
 *   while it warms up), and every native call is time-capped so a hung
 *   AICore can never wedge a script run.
 * - The model is NEVER downloaded from a script run. Downloading happens
 *   only from the Help screen's diagnostics ("モデルを準備").
 * - Any failure surfaces to JS as a thrown error with a readable reason;
 *   scripts are expected to catch it and draw a fallback. The raw native
 *   error is kept in [OnDeviceAi.lastErrorDetail] for the diagnostics.
 */

enum class AiStatus { AVAILABLE, NEEDS_DOWNLOAD, DOWNLOADING, UNAVAILABLE, CHECK_FAILED }

class AiException(message: String) : Exception(message)

interface AiTextClient {
    suspend fun checkStatus(): AiStatus
    /** True only when the download reported completion. */
    suspend fun downloadModel(): Boolean
    suspend fun generate(prompt: String): String
}

/** Thin wrapper over the ML Kit GenAI Prompt client. No Android Context is
 *  needed: the client binds to the AICore service on its own. */
class MlKitAiClient : AiTextClient {

    override suspend fun checkStatus(): AiStatus {
        val raw = withTimeoutOrNull(STATUS_TIMEOUT_MS) {
            Generation.getClient().checkStatus()
        } ?: throw AiException("状態確認が時間切れになりました")
        return when (raw) {
            FeatureStatus.AVAILABLE -> AiStatus.AVAILABLE
            FeatureStatus.DOWNLOADABLE -> AiStatus.NEEDS_DOWNLOAD
            FeatureStatus.DOWNLOADING -> AiStatus.DOWNLOADING
            else -> AiStatus.UNAVAILABLE
        }
    }

    override suspend fun downloadModel(): Boolean {
        var completed = false
        withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
            Generation.getClient().download().collect { st ->
                when (st) {
                    is DownloadStatus.DownloadCompleted -> completed = true
                    is DownloadStatus.DownloadFailed -> st.e?.let { throw it }
                    else -> Unit
                }
            }
        }
        return completed
    }

    override suspend fun generate(prompt: String): String {
        val resp = withTimeoutOrNull(GENERATE_TIMEOUT_MS) {
            Generation.getClient().generateContent(prompt)
        } ?: throw AiException("生成が時間切れになりました")
        return resp.candidates.firstOrNull()?.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw AiException("生成結果が空でした")
    }

    companion object {
        const val STATUS_TIMEOUT_MS = 6_000L
        const val DOWNLOAD_TIMEOUT_MS = 120_000L
        const val GENERATE_TIMEOUT_MS = 12_000L
    }
}

object OnDeviceAi {

    /** Swappable for tests; production uses the ML Kit client. */
    @Volatile
    var client: AiTextClient = MlKitAiClient()

    @Volatile
    private var cachedStatus: AiStatus? = null

    /** Last native failure (class + message, capped), for the diagnostics. */
    @Volatile
    var lastErrorDetail: String = ""
        private set

    /** The latest generated text, so a report can start with it. Not saved. */
    @Volatile
    var lastOutput: String = ""
        private set

    /** Retry wait between the two generation attempts; tests shrink it. */
    @Volatile
    var retryDelayMs: Long = 1_000L

    private fun recordError(e: Exception) {
        lastErrorDetail = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(300)
    }

    /** Fresh status check. A failed check is reported, not hidden, and is
     *  not cached: generation may still work on such a device (probe). */
    suspend fun diagnose(): AiStatus {
        val s = try {
            client.checkStatus()
        } catch (e: Exception) {
            recordError(e)
            AiStatus.CHECK_FAILED
        }
        if (s != AiStatus.CHECK_FAILED) cachedStatus = s
        return s
    }

    /**
     * Model download. Only ever called from the Help diagnostics. ML Kit
     * (genai-prompt 1.0.0) reports a completed download even on a device
     * without AICore, so the status is checked afterwards. A completed
     * download still counts when the check fails or has not caught up.
     */
    suspend fun prepareModel(): AiStatus {
        val completed = try {
            client.downloadModel()
        } catch (e: Exception) {
            recordError(e)
            false
        }
        val status = diagnose()
        if (!completed || status == AiStatus.UNAVAILABLE) return status
        cachedStatus = AiStatus.AVAILABLE
        return AiStatus.AVAILABLE
    }

    /**
     * Generate text or throw [AiException] with a user-readable reason.
     * Known-dead states fail fast; an unknown or check-failed state probes
     * by generating directly, and a success promotes the cached state to
     * AVAILABLE. A failed first attempt is retried once after a short wait.
     */
    suspend fun generate(prompt: String): String {
        if (prompt.isBlank()) throw AiException("プロンプトが空です")
        if (prompt.length > MAX_PROMPT_CHARS) {
            throw AiException("プロンプトが長すぎます（${MAX_PROMPT_CHARS}文字まで）")
        }
        if (cachedStatus == null) diagnose()
        when (cachedStatus) {
            AiStatus.UNAVAILABLE ->
                throw AiException("この端末では端末AIを使えません")
            AiStatus.NEEDS_DOWNLOAD ->
                throw AiException("端末AIのモデルがまだ準備できていません。ヘルプの「端末AIの診断」から準備できます")
            else -> Unit
        }
        var lastError: Exception? = null
        for (attempt in 0..1) {
            try {
                val text = client.generate(prompt)
                cachedStatus = AiStatus.AVAILABLE
                lastOutput = text
                return text
            } catch (e: Exception) {
                recordError(e)
                lastError = e
                if (attempt == 0) delay(retryDelayMs)
            }
        }
        throw AiException("端末AIの生成に失敗しました：" + (lastError?.message ?: "不明なエラー"))
    }

    /** One sample generation for the Help diagnostics. */
    suspend fun verifyGeneration(): String =
        generate("こんにちは。あなたについて、短く自己紹介してください。")

    internal fun resetForTest() {
        cachedStatus = null
        lastErrorDetail = ""
        lastOutput = ""
    }

    const val MAX_PROMPT_CHARS = 4_000
}

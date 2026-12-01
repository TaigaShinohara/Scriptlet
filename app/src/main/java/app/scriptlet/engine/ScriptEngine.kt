package app.scriptlet.engine

import app.scriptlet.data.ScriptStore
import com.dokar.quickjs.ExperimentalQuickJsApi
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.QuickJsException
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.concurrent.Executors
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

sealed interface RunResult {
    data class Success(
        val tree: WidgetNode,
        val logs: List<String>,
        /** Set when the script declared Script.animate({fps}); null for still scripts. */
        val animationFps: Int? = null,
    ) : RunResult
    data class Error(val message: String, val line: Int?, val logs: List<String>) : RunResult
}

/** Returns the full response or throws if it exceeds [maxBytes]. */
internal fun InputStream.readCapped(maxBytes: Int): ByteArray {
    require(maxBytes >= 0)
    val buffer = ByteArray(8192)
    val out = java.io.ByteArrayOutputStream()
    var remaining = maxBytes
    while (remaining > 0) {
        val n = read(buffer, 0, minOf(buffer.size, remaining))
        if (n == -1) return out.toByteArray()
        out.write(buffer, 0, n)
        remaining -= n
    }
    if (read() != -1) throw java.io.IOException("Response too large (limit: ${maxBytes / 1024} KB)")
    return out.toByteArray()
}

@OptIn(ExperimentalQuickJsApi::class)
class ScriptEngine(private val store: ScriptStore) : AutoCloseable {

    // Runs are serialized per "slot" (one mutex + one dedicated thread).
    // QuickJS is a native runtime, and a run can stall inside a native call
    // without ever returning. Because coroutine timeouts are cooperative,
    // such a stall also trapped the caller's withTimeoutOrNull — it waits
    // for the stalled child to unwind — so the preview button stayed dead
    // forever (reported on the editor in v0.10.1 and again on the
    // onboarding trial in v0.15.0, despite the single-thread serialization).
    // Layered defences:
    //  1. runDetached(): UI callers await a Deferred owned by the engine,
    //     so their timeout fires on time instead of awaiting the stall.
    //  2. A watchdog: a run still in flight after WEDGE_MS poisons its
    //     slot; the slot is swapped for a fresh one so the NEXT run starts
    //     clean instead of queueing behind the stalled run forever. The
    //     stalled run keeps its daemon thread and is simply abandoned.
    private class Slot {
        val mutex = Mutex()
        val dispatcher = Executors.newSingleThreadExecutor { r ->
            Thread(r, "scriptlet-js").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    private var slot = Slot()
    private var closed = false
    private val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "scriptlet-watchdog").apply { isDaemon = true }
    }
    private val detachedScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Nano-time after which fetch must throw so the script's catch still has
     * [SCRIPT_RUN_GRACE_MS]. [Long.MAX_VALUE] means "fetch's own deadline only"
     * (the editor). QuickJS may invoke fetch off the script thread.
     */
    @Volatile
    private var runDeadlineNs: Long = Long.MAX_VALUE

    suspend fun run(
        scriptId: String,
        code: String,
        frame: Int = 0,
        elapsedMs: Long = 0,
        runBudgetMs: Long? = null,
    ): RunResult {
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        val (mySlot, guard) = synchronized(this) {
            check(!closed) { "Script engine is closed" }
            val current = slot
            current to watchdog.schedule(
                { if (!finished.get()) recycle(current) },
                WEDGE_MS, java.util.concurrent.TimeUnit.MILLISECONDS,
            )
        }
        return try {
            mySlot.mutex.withLock {
                runDeadlineNs = if (runBudgetMs == null) {
                    Long.MAX_VALUE
                } else {
                    System.nanoTime() + runBudgetMs * 1_000_000L
                }
                try {
                    runInternal(scriptId, code, mySlot.dispatcher, frame, elapsedMs)
                } finally {
                    runDeadlineNs = Long.MAX_VALUE
                }
            }
        } finally {
            finished.set(true)
            guard.cancel(false)
        }
    }

    private fun recycle(poisoned: Slot) {
        synchronized(this) {
            if (!closed && slot === poisoned) {
                slot = Slot()
                try { poisoned.dispatcher.close() } catch (_: Exception) {}
            }
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        detachedScope.cancel()
        watchdog.shutdownNow()
        slot.dispatcher.close()
    }

    /**
     * Runs the script on the engine's own scope. Awaiting the returned
     * Deferred can be timed out promptly (it is not the caller's child job),
     * even when the run itself is stalled in native code.
     */
    fun runDetached(
        scriptId: String,
        code: String,
        frame: Int = 0,
        elapsedMs: Long = 0,
        runBudgetMs: Long? = null,
    ): Deferred<RunResult> =
        detachedScope.async { run(scriptId, code, frame, elapsedMs, runBudgetMs) }

    private suspend fun runInternal(
        scriptId: String,
        code: String,
        dispatcher: CoroutineDispatcher,
        frame: Int = 0,
        elapsedMs: Long = 0,
    ): RunResult = withContext(dispatcher) {
        // JS callbacks can arrive from QuickJS job threads; keep the log list thread-safe.
        val logs = Collections.synchronizedList(mutableListOf<String>())
        val qjs = try {
            QuickJs.create(dispatcher)
        } catch (e: Exception) {
            return@withContext RunResult.Error("JSエンジンの初期化に失敗: ${e.message}", null, logs.toList())
        }
        // Error line numbers are relative to (prelude + wrapper + user code). The user
        // code starts after the prelude's lines, the "\n" joining them, and the
        // wrapper's opening line — computed structurally, never by searching for
        // the code inside the source (which breaks if the code text also occurs
        // inside the prelude).
        val lineOffset = Prelude.SOURCE.count { it == '\n' } + 2
        try {
            qjs.evaluationTimeoutMillis = 5_000
            try { qjs.memoryLimit = 32L * 1024 * 1024 } catch (_: Exception) {}

            qjs.function("__log") { args: Array<Any?> ->
                logs += args.joinToString(" ") { it?.toString() ?: "null" }
                null
            }
            qjs.asyncFunction("__fetchText") { args: Array<Any?> ->
                val url = args.getOrNull(0)?.toString()
                    ?: throw IllegalArgumentException("fetch: url is required")
                httpGet(url)
            }
            qjs.function("__storageGet") { args: Array<Any?> ->
                store.kvGet(scriptId, args.getOrNull(0)?.toString() ?: "")
            }
            qjs.function("__storageSet") { args: Array<Any?> ->
                store.kvSet(
                    scriptId,
                    args.getOrNull(0)?.toString() ?: "",
                    args.getOrNull(1)?.toString() ?: "",
                )
                null
            }

            // Frame globals ride on the wrapper's opening line so the error
            // line offset (prelude lines + 2) is unchanged.
            val wrapped = "(async () => { globalThis.frame = " + frame +
                "; globalThis.elapsedMs = " + elapsedMs + ";\n" + code +
                "\n;if (typeof widget !== 'undefined') { Script.setWidget(widget); }\n})()"
            val full = Prelude.SOURCE + "\n" + wrapped

            qjs.evaluate<Any?>(full, "script.js", false)
            val treeJson: String? = qjs.evaluate("JSON.stringify(globalThis.__widgetTree)", "host.js", false)
            when {
                treeJson.isNullOrBlank() || treeJson == "null" -> RunResult.Error(
                    "ウィジェットが設定されませんでした。スクリプトの最後で Script.setWidget(widget) を呼ぶか、変数名を widget にしてください。",
                    null, logs.toList(),
                )
                treeJson.length > MAX_TREE_JSON_CHARS -> RunResult.Error(
                    "ウィジェットの内容が大きすぎます（${treeJson.length}文字）。表示する項目を減らしてください。",
                    null, logs.toList(),
                )
                else -> {
                    val animJson: String? = try {
                        qjs.evaluate("JSON.stringify(globalThis.__animation || null)", "host.js", false)
                    } catch (_: Exception) {
                        null
                    }
                    val fps = animJson?.takeIf { it != "null" }?.let {
                        try {
                            org.json.JSONObject(it).optInt("fps", 0).takeIf { f -> f in 1..10 }
                        } catch (_: Exception) {
                            null
                        }
                    }
                    RunResult.Success(WidgetNode.fromJson(treeJson), logs.toList(), fps)
                }
            }
        } catch (e: QuickJsException) {
            val adjustedLine = e.lineNumber?.let { it - lineOffset }?.takeIf { it > 0 }
            RunResult.Error(e.message ?: "JSエラー", adjustedLine, logs.toList())
        } catch (e: StackOverflowError) {
            // A pathological script (e.g. self-building trees) must surface as a
            // script error, never take the host process down.
            RunResult.Error("スクリプトの処理が深くなりすぎました（再帰や巨大なツリーの可能性）", null, logs.toList())
        } catch (e: Exception) {
            RunResult.Error(e.message ?: e.toString(), null, logs.toList())
        } finally {
            try { qjs.close() } catch (_: Exception) {}
        }
    }

    private fun httpGet(url: String): String {
        refusalForFetchTarget(url)?.let { throw IllegalArgumentException(it) }
        // One automatic retry on a read/connect timeout (far-away free APIs
        // time out transiently), but under ONE overall deadline. The 2026-11-15
        // fix capped this at 16s so a fetch could never outlive the UI's 20s
        // budget — but on real device networks the weather API still hit the
        // 9s read cap and errored (user report, 2026-11-17: 「時間切れで
        // エラー」). The deadline is now 28s with a 14s read cap, and the
        // editor's budget grew to 40s to stay comfortably outside it.
        // A caller that passes a run budget (the home-screen widget) clips this
        // deadline so the failure is a normal exception: the script's catch can
        // still draw saved data. Abandoning the run from the outside skips that catch.
        val deadline = fetchAttemptDeadlineNs(System.nanoTime(), runDeadlineNs)
        var lastTimeout: java.net.SocketTimeoutException? = null
        repeat(2) {
            val remainingMs = (deadline - System.nanoTime()) / 1_000_000L
            if (remainingMs < 2_000L) return@repeat
            try {
                return httpGetOnce(url, deadline)
            } catch (e: java.net.SocketTimeoutException) {
                lastTimeout = e
            }
        }
        throw lastTimeout ?: java.net.SocketTimeoutException("fetch timed out")
    }

    private fun httpGetOnce(startUrl: String, deadlineNs: Long): String {
        var url = startUrl
        repeat(MAX_REDIRECTS) {
            val remainingMs = (deadlineNs - System.nanoTime()) / 1_000_000L
            if (remainingMs < 2_000L) throw java.net.SocketTimeoutException("fetch timed out")
            refusalForFetchTarget(url)?.let { throw IllegalArgumentException(it) }
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = minOf(8_000L, remainingMs).toInt()
            conn.readTimeout = minOf(14_000L, remainingMs).toInt()
            // Redirects are followed by hand so each next address is checked.
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Scriptlet")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    url = resolveRedirect(url, conn.getHeaderField("Location"))
                        ?: throw IllegalStateException("HTTP $code")
                    return@repeat
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.use { it.readCapped(MAX_FETCH_BYTES) }?.toString(Charsets.UTF_8) ?: ""
                // The script reads the real status. A non-success still throws there,
                // so existing catch blocks keep working, and the status is no longer
                // reported as 200 for every success.
                return "$code\n$body"
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("転送が多すぎます")
    }

    private companion object {
        const val MAX_FETCH_BYTES = 512 * 1024
        const val MAX_REDIRECTS = 5
        const val MAX_TREE_JSON_CHARS = 1_000_000

        /** A run in flight longer than this is treated as wedged; its slot is recycled for the next run. */
        const val WEDGE_MS = 30_000L
    }
}

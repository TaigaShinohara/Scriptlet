package app.scriptlet.engine

internal const val MAX_LOG_LINES = 200
internal const val MAX_LOG_LINE_CHARS = 2_000

/** console.log output of one run, bounded so a logging loop cannot exhaust memory. */
internal class LogBuffer {
    private val lines = ArrayList<String>()
    private var dropped = 0

    // JS callbacks can arrive from QuickJS job threads.
    @Synchronized
    fun add(line: String) {
        if (lines.size >= MAX_LOG_LINES) {
            dropped++
            return
        }
        lines += if (line.length <= MAX_LOG_LINE_CHARS) line else line.take(MAX_LOG_LINE_CHARS) + "…"
    }

    @Synchronized
    fun snapshot(): List<String> =
        if (dropped == 0) lines.toList() else lines + "（ログが多いため、残り${dropped}件を省略しました）"
}

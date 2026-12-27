package app.scriptlet.widget

import java.io.File

/**
 * The last successful tree of each placed widget, so a failed refresh (offline,
 * timeout) does not wipe what the home screen was showing. Kept on disk because
 * the widget process is often gone by the next refresh.
 */
internal class LastGoodStore(private val dir: File) {

    private fun file(appWidgetId: Int) = File(dir, "$appWidgetId.txt")

    // A different script, or an edited one, must not show the old display.
    private fun header(scriptId: String, code: String) = "$scriptId ${code.length} ${code.hashCode()}"

    fun save(appWidgetId: Int, scriptId: String, code: String, treeJson: String) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$appWidgetId.tmp")
            tmp.writeText(header(scriptId, code) + "\n" + treeJson)
            if (!tmp.renameTo(file(appWidgetId))) tmp.delete()
        }
    }

    fun load(appWidgetId: Int, scriptId: String, code: String): String? = runCatching {
        val text = file(appWidgetId).takeIf { it.isFile }?.readText() ?: return null
        if (text.substringBefore('\n') != header(scriptId, code)) null else text.substringAfter('\n')
    }.getOrNull()

    /** When the kept display was made, for telling its age. */
    fun savedAt(appWidgetId: Int): Long = file(appWidgetId).lastModified()

    fun remove(appWidgetId: Int) {
        file(appWidgetId).delete()
    }
}

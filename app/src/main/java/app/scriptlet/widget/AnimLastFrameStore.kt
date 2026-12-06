package app.scriptlet.widget

import java.io.File

/**
 * The last picture each animation widget got from its script, so a failed
 * redraw (tap, reboot, timeout) can show it again instead of wiping it.
 */
internal class AnimLastFrameStore(private val dir: File) {

    private fun file(appWidgetId: Int) = File(dir, "$appWidgetId.bin")

    // A different script, or an edited one, must not show the old picture.
    private fun header(scriptId: String, code: String) =
        "$scriptId ${code.length} ${code.hashCode()}\n".toByteArray()

    fun save(appWidgetId: Int, scriptId: String, code: String, image: ByteArray) {
        runCatching {
            dir.mkdirs()
            // The receiver and the loop may save at once: one temp file each.
            val tmp = File.createTempFile("anim$appWidgetId-", ".tmp", dir)
            tmp.writeBytes(header(scriptId, code) + image)
            if (!tmp.renameTo(file(appWidgetId))) tmp.delete()
        }
    }

    fun load(appWidgetId: Int, scriptId: String, code: String): ByteArray? = runCatching {
        val bytes = file(appWidgetId).takeIf { it.isFile }?.readBytes() ?: return null
        val header = header(scriptId, code)
        if (bytes.size <= header.size || !bytes.copyOf(header.size).contentEquals(header)) {
            null
        } else {
            bytes.copyOfRange(header.size, bytes.size)
        }
    }.getOrNull()

    fun remove(appWidgetId: Int) {
        file(appWidgetId).delete()
    }
}

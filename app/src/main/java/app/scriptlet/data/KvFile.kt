package app.scriptlet.data

import org.json.JSONObject
import java.io.File

/**
 * Reads the key-value file. A file that cannot be parsed is renamed aside
 * before an empty store is returned, so the next write cannot destroy it.
 * Null means the file is still in place and unread: do not write over it.
 */
internal fun loadKvFile(file: File): JSONObject? {
    if (!file.exists()) return JSONObject()
    val text = try {
        file.readText()
    } catch (e: Exception) {
        return null
    }
    return try {
        JSONObject(text)
    } catch (e: Exception) {
        var backup = File(file.parentFile, "${file.name}.broken")
        var n = 1
        while (backup.exists()) backup = File(file.parentFile, "${file.name}.broken.${n++}")
        if (file.renameTo(backup)) JSONObject() else null
    }
}

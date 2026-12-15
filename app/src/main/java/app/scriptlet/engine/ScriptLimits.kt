package app.scriptlet.engine

import app.scriptlet.data.ScriptItem
import java.net.InetAddress
import java.net.URL

internal const val MAX_STORAGE_VALUE_CHARS = 256_000
internal const val MAX_STORAGE_SCRIPT_CHARS = 1_000_000
internal const val MAX_STORAGE_FILE_CHARS = 2_000_000

internal const val PRIVATE_NET_MESSAGE = "このアプリは自宅や端末の中のアドレスにはつながりません"

/** Null when the address is allowed. Otherwise the message the script should see. */
internal fun httpsOnlyRefusal(url: String): String? = when {
    url.startsWith("https://") -> null
    url.startsWith("http://") -> "このアプリでは https だけ使えます"
    else -> "fetch: https のURLだけ使えます"
}

/** https to a public host, or the message to show. Checked again on every redirect. */
internal fun refusalForFetchTarget(url: String): String? {
    httpsOnlyRefusal(url)?.let { return it }
    return privateAddressRefusal(url)
}

/**
 * Home, loopback, and link-local addresses are refused. A name that does
 * not resolve yet is left to the connection, which reports that failure.
 */
internal fun privateAddressRefusal(url: String): String? {
    val host = runCatching { URL(url).host }.getOrNull()?.trim().orEmpty()
    if (host.isEmpty()) return "fetch: URLを読めません"
    val bare = host.removePrefix("[").removeSuffix("]")
    if (isBlockedHostName(bare)) return PRIVATE_NET_MESSAGE
    val addresses = runCatching { InetAddress.getAllByName(bare) }.getOrNull() ?: return null
    if (addresses.any(::isBlockedAddress)) return PRIVATE_NET_MESSAGE
    return null
}

internal fun resolveRedirect(currentUrl: String, location: String?): String? {
    if (location.isNullOrBlank()) return null
    return runCatching { URL(URL(currentUrl), location.trim()).toString() }.getOrNull()
}

/** Web links only. Other schemes stay visible text and do not open an app. */
internal fun webLinkOrNull(url: String?): String? {
    val trimmed = url?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val lower = trimmed.lowercase()
    if (lower.startsWith("https://") || lower.startsWith("http://")) return trimmed
    return null
}

internal fun isBlockedAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress ||
        address.isLinkLocalAddress || address.isSiteLocalAddress
    ) {
        return true
    }
    val bytes = address.address
    if (bytes.size == 16 &&
        bytes.copyOfRange(0, 10).all { it == 0.toByte() } &&
        bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
    ) {
        val mapped = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
        return isBlockedAddress(mapped)
    }
    if (bytes.size == 16) {
        val first = bytes[0].toInt() and 0xff
        if (first and 0xfe == 0xfc) return true
    }
    if (bytes.size == 4) {
        val b0 = bytes[0].toInt() and 0xff
        val b1 = bytes[1].toInt() and 0xff
        if (b0 == 0 || b0 >= 224) return true
        if (b0 == 100 && b1 in 64..127) return true
    }
    return false
}

private fun isBlockedHostName(host: String): Boolean {
    val name = host.lowercase().trimEnd('.')
    return name == "localhost" || name.endsWith(".localhost") || name.endsWith(".local")
}

/** Null when the write fits. Otherwise the message the script should see. */
internal fun storageLimitMessage(
    valueChars: Int,
    scriptCharsAfter: Int,
    fileCharsAfter: Int,
): String? = when {
    valueChars > MAX_STORAGE_VALUE_CHARS ->
        "保存できる1件の大きさは${MAX_STORAGE_VALUE_CHARS}文字までです"
    scriptCharsAfter > MAX_STORAGE_SCRIPT_CHARS ->
        "このスクリプトの保存領域がいっぱいです"
    fileCharsAfter > MAX_STORAGE_FILE_CHARS ->
        "保存領域の全体がいっぱいです"
    else -> null
}

/** A blank starter opens on the writing paper. A sample opens on the widget. */
internal fun editorOpensOnTheWriting(code: String): Boolean {
    val lines = code.lines().filter { it.isNotBlank() }
    return lines.size <= 3 && code.contains("ここにスクリプトを書く")
}

/** Sample key when [code] is exactly a bundled sample, so its picture can be shown without running it. */
internal fun sampleKeyForExactCode(code: String): String? {
    val idx = SampleScripts.all.indexOfFirst { it.second == code }
    return if (idx >= 0) SampleScripts.keys[idx] else null
}

/** True when the script asked to be played as an animation. */
internal fun scriptWantsAnimation(code: String): Boolean =
    Regex("""Script\s*\.\s*animate\s*\(""").containsMatchIn(code)

/** A readable name for a script file whose index entry was lost. */
internal fun scriptTitleFromCode(code: String, fallbackId: String): String {
    val comment = code.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("//") }
        ?.removePrefix("//")
        ?.trim()
        ?.removePrefix("プリセット:")
        ?.trim()
        ?.take(40)
    return comment?.takeIf { it.isNotEmpty() } ?: fallbackId.take(8)
}

/**
 * The script already on the device for an onboarding template, if one is there.
 * Opening that one avoids saving a second copy of the same sample.
 */
internal fun existingTemplateId(scripts: List<ScriptItem>, name: String, code: String): String? {
    scripts.firstOrNull { it.code == code }?.id?.let { return it }
    val index = SampleScripts.all.indexOfFirst { it.first == name }
    val key = SampleScripts.keys.getOrNull(index) ?: return null
    if (key !in SampleScripts.templateKeys) return null
    return scripts.firstOrNull { it.name == name }?.id
}

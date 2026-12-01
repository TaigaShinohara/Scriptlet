package app.scriptlet.engine

import app.scriptlet.data.ScriptItem

internal const val MAX_STORAGE_VALUE_CHARS = 256_000
internal const val MAX_STORAGE_SCRIPT_CHARS = 1_000_000
internal const val MAX_STORAGE_FILE_CHARS = 2_000_000

/** Null when the address is allowed. Otherwise the message the script should see. */
internal fun httpsOnlyRefusal(url: String): String? = when {
    url.startsWith("https://") -> null
    url.startsWith("http://") -> "このアプリでは https だけ使えます"
    else -> "fetch: https のURLだけ使えます"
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

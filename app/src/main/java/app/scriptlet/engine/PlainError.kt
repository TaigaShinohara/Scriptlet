package app.scriptlet.engine

private fun hasJapanese(text: String): Boolean =
    text.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF }

/** The message without the engine's "Error:" prefix and stack lines. */
private fun firstLine(message: String): String =
    message.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        .replace(Regex("""^(?:Uncaught\s+)?(?:[A-Za-z.]*(?:Error|Exception):\s*)+"""), "")

internal const val NO_CONNECTION_MESSAGE = "通信できませんでした。電波のよいところで、もう一度試してください。"

/** True when the script itself is fine and only the network failed. */
internal fun isConnectionTrouble(message: String): Boolean =
    "通信" in message || Regex(
        """timed? ?out|unable to resolve|failed to connect|connection|unreachable|SSL|\bHTTP \d{3}\b""",
        RegexOption.IGNORE_CASE,
    ).containsMatchIn(message)

/** Engine text is often English. Show it only when it is already in Japanese. */
internal fun plainError(message: String, hasLine: Boolean): String {
    val line = firstLine(message)
    return when {
        hasJapanese(line) -> line
        isConnectionTrouble(line) -> NO_CONNECTION_MESSAGE
        hasLine -> "見本の書き方と見比べてください。"
        else -> "うまく読めませんでした。見本の中身に戻すか、もう一度「見てみる」を押してください。"
    }
}

/** What the home screen says. Nobody can fix code there, so it never mentions any. */
internal fun homeScreenError(message: String): String {
    val line = firstLine(message)
    return when {
        hasJapanese(line) && listOf("スクリプト", "Script", "JS", "fetch", "AI.").none { it in line } -> line
        isConnectionTrouble(line) -> "通信できませんでした。タップすると、もう一度試します。"
        else -> "うまく表示できませんでした。アプリを開いて、中身を確かめてください。"
    }
}

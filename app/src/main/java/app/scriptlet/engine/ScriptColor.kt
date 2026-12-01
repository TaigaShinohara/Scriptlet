package app.scriptlet.engine

/**
 * Samples write 8-digit colors as #RRGGBBAA (transparency last).
 * Android reads 8-digit colors as #AARRGGBB (transparency first).
 * 6-digit colors are the same in both.
 */
internal fun cssHexToAndroid(hex: String): String {
    val trimmed = hex.trim()
    val body = trimmed.removePrefix("#")
    val hexDigits = body.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    if (body.length == 8 && hexDigits) {
        return "#" + body.substring(6, 8) + body.substring(0, 6)
    }
    return trimmed
}

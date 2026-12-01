package app.scriptlet.engine

/** Crispness multiplier used when a canvas is drawn into a bitmap. */
internal const val CANVAS_SCALE = 2f

internal const val CANVAS_MAX_DIM = 800

/**
 * One canvas, uncompressed. 150_000 pixels is 600KB, under the ~1MB
 * limit of a home-screen update.
 */
internal const val MAX_CANVAS_PIXELS = 150_000

/**
 * Every canvas in one widget, together. A weather widget draws three
 * pictures; each can be under the single-picture cap and still overflow
 * the update when added up.
 */
internal const val MAX_WIDGET_CANVAS_BYTES = 600_000

/** Pixel size of one canvas after the crispness scale and the single-picture cap. */
internal fun canvasPixelSize(
    dpW: Int,
    dpH: Int,
    maxPixels: Int = MAX_CANVAS_PIXELS,
): Pair<Int, Int> {
    val safeW = dpW.coerceIn(1, 512)
    val safeH = dpH.coerceIn(1, 512)
    var w = (safeW * CANVAS_SCALE).toInt().coerceAtMost(CANVAS_MAX_DIM)
    var h = (safeH * CANVAS_SCALE).toInt().coerceAtMost(CANVAS_MAX_DIM)
    if (w * h > maxPixels) {
        val shrink = kotlin.math.sqrt(maxPixels.toDouble() / (w * h))
        w = (w * shrink).toInt().coerceAtLeast(1)
        h = (h * shrink).toInt().coerceAtLeast(1)
    }
    return w to h
}

/**
 * How much to shrink every canvas's area so the widget's pictures fit
 * in [maxBytes]. 1.0 means they already fit.
 */
internal fun canvasAreaScale(byteCounts: List<Int>, maxBytes: Int = MAX_WIDGET_CANVAS_BYTES): Double {
    val total = byteCounts.sum()
    if (total <= maxBytes || total <= 0) return 1.0
    return kotlin.math.sqrt(maxBytes.toDouble() / total).coerceIn(0.05, 1.0)
}

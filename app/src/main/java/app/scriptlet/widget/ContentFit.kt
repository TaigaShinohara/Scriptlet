package app.scriptlet.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import app.scriptlet.engine.WidgetNode
import kotlin.math.ceil

/** How far text and fixed vertical gaps are shrunk so that the last line is not cut off. */
internal data class ContentFit(val text: Float, val gap: Float) {
    companion object {
        val None = ContentFit(1f, 1f)
    }
}

internal data class BoxSize(val width: Float, val height: Float)

/** Measures a text at a size in sp, wrapped at a width in dp. The result is in dp. */
internal typealias TextMeasurer = (text: String, sizeSp: Float, bold: Boolean, maxWidth: Float) -> BoxSize

private const val TIGHT_GAP = 0.5f

/** Gaps give way first, then the text, down to 70%. */
private val fitSteps: List<ContentFit> =
    listOf(ContentFit.None, ContentFit(1f, TIGHT_GAP)) +
        (19 downTo 14).map { ContentFit(it / 20f, TIGHT_GAP) }

/**
 * The gentlest shrink that lets [root] fit into [height]. Launchers cut off
 * whatever is below the edge, and a large system font makes that happen to
 * scripts that fit at the usual size. Content that does not fit even at the
 * smallest step is left alone: smaller letters would not save it.
 */
internal fun contentFit(
    root: WidgetNode,
    width: Float,
    height: Float,
    textScale: Float,
    images: Map<String, BoxSize> = emptyMap(),
    measureText: TextMeasurer,
): ContentFit {
    if (width <= 0f || height <= 0f) return ContentFit.None
    return fitSteps.firstOrNull { step ->
        sizeOf(root, width, textScale * step.text, step.gap, false, true, images, measureText).height <= height
    } ?: ContentFit.None
}

private fun sizeOf(
    node: WidgetNode,
    available: Float,
    textScale: Float,
    gap: Float,
    parentHorizontal: Boolean,
    isRoot: Boolean,
    images: Map<String, BoxSize>,
    measureText: TextMeasurer,
): BoxSize = when (node.type) {
    "text" -> measureText(node.value ?: "", node.fontSize * textScale, node.bold, available.coerceAtLeast(1f))
    "progress" -> BoxSize(available, 10f)
    "divider" -> BoxSize(available, 1f)
    "canvas" -> canvasFitScale(node.width, available).let { BoxSize(node.width * it, node.height * it) }
    "spacer" -> node.length.coerceAtLeast(0).toFloat().let {
        if (parentHorizontal) BoxSize(it, 0f) else BoxSize(0f, it * gap)
    }
    "image" -> {
        val own = node.imageSource?.let { images[it] } ?: BoxSize(1f, 0f)
        BoxSize(
            if (node.width > 0) node.width.toFloat() else own.width,
            if (node.height > 0) node.height.toFloat() else own.height,
        )
    }
    else -> {
        val inner = innerWidth(node, available, isRoot)
        val horizontal = node.direction == "horizontal" && node.type != "layer"
        var left = inner
        val sizes = node.children.map { child ->
            sizeOf(child, left, textScale, gap, horizontal, false, images, measureText).also {
                if (horizontal) left = (left - it.width - node.spacing).coerceAtLeast(1f)
            }
        }
        val gaps = node.spacing * (sizes.size - 1).coerceAtLeast(0).toFloat()
        val widest = sizes.maxOfOrNull { it.width } ?: 0f
        val tallest = sizes.maxOfOrNull { it.height } ?: 0f
        val content = when {
            node.type == "layer" -> BoxSize(widest, tallest)
            horizontal -> BoxSize(sizes.map { it.width }.sum() + gaps, tallest)
            else -> BoxSize(widest, sizes.map { it.height }.sum() + gaps * gap)
        }
        BoxSize(
            if (!isRoot && node.width > 0) node.width.toFloat()
            else content.width + node.padding.getOrElse(1) { 0 } + node.padding.getOrElse(3) { 0 },
            if (!isRoot && node.height > 0) node.height.toFloat()
            else content.height + node.padding.getOrElse(0) { 0 } + node.padding.getOrElse(2) { 0 },
        )
    }
}

/** The images as the launcher shows them when the script gives no size. */
internal fun imageSizes(context: Context, images: Map<String, Bitmap>): Map<String, BoxSize> {
    val metrics = context.resources.displayMetrics
    return images.mapValues { (_, bmp) ->
        BoxSize(bmp.getScaledWidth(metrics) / metrics.density, bmp.getScaledHeight(metrics) / metrics.density)
    }
}

/** Lays text out the way the launcher's TextView does, including the system font size. */
internal fun deviceTextMeasurer(context: Context): TextMeasurer {
    val metrics = context.resources.displayMetrics
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
    return { text, sizeSp, bold, maxWidth ->
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, metrics)
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        val limit = (maxWidth * metrics.density).toInt().coerceAtLeast(1)
        val wanted = ceil(Layout.getDesiredWidth(text, paint)).toInt().coerceIn(1, limit)
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, wanted).setMaxLines(40)
        if (android.os.Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
        BoxSize(wanted / metrics.density, builder.build().height / metrics.density)
    }
}

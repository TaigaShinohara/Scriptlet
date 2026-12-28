package app.scriptlet.widget

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.scriptlet.engine.CanvasRenderer
import app.scriptlet.engine.WidgetNode
import app.scriptlet.engine.cssHexToAndroid
import app.scriptlet.engine.webLinkOrNull
import app.scriptlet.ui.Tokens

private fun parseColor(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    return try {
        Color(android.graphics.Color.parseColor(cssHexToAndroid(hex)))
    } catch (_: Exception) {
        null
    }
}

private fun colorProvider(hex: String?): ColorProvider? =
    parseColor(hex)?.let { ColorProvider(it) }

/** Renders a script-produced [WidgetNode] tree as Glance UI (RemoteViews-backed). */
@Composable
fun GlanceTree(
    node: WidgetNode,
    images: Map<String, Bitmap> = emptyMap(),
    textScale: Float = 1f,
    availableWidth: Float = Float.MAX_VALUE,
    gapScale: Float = 1f,
) {
    val canvases = CanvasRenderer.bitmapsFor(node)
    RenderNode(node, parentHorizontal = false, isRoot = true, images = images, textScale = textScale, canvases = canvases, availableWidth = availableWidth, gapScale = gapScale)
}

/**
 * Scale for a canvas that is wider than the room it has. Scripts draw at a
 * fixed size while launchers hand out different cell widths, and an oversized
 * image is cut off at the right edge rather than shrunk. Never enlarges.
 */
internal fun canvasFitScale(canvasWidth: Int, availableWidth: Float): Float =
    if (canvasWidth <= 0 || availableWidth <= 0f || canvasWidth <= availableWidth) 1f
    else availableWidth / canvasWidth

/** Width left for the children of [node] when it is given [availableWidth]. */
internal fun innerWidth(node: WidgetNode, availableWidth: Float, isRoot: Boolean): Float {
    val own = if (!isRoot && node.width > 0) minOf(node.width.toFloat(), availableWidth) else availableWidth
    return own - node.padding.getOrElse(1) { 0 } - node.padding.getOrElse(3) { 0 }
}

@Composable
private fun RenderNode(
    node: WidgetNode,
    parentHorizontal: Boolean,
    isRoot: Boolean = false,
    images: Map<String, Bitmap> = emptyMap(),
    textScale: Float = 1f,
    canvases: Map<WidgetNode, Bitmap>,
    availableWidth: Float,
    gapScale: Float,
) {
    when (node.type) {
        "text" -> {
            val baseStyle = TextStyle(
                fontSize = (node.fontSize * textScale).sp,
                fontWeight = if (node.bold) FontWeight.Bold else FontWeight.Normal,
                textAlign = when (node.align) {
                    "center" -> TextAlign.Center
                    "right" -> TextAlign.Right
                    else -> TextAlign.Left
                },
            )
            val style = colorProvider(node.color)?.let { baseStyle.copy(color = it) } ?: baseStyle
            val link = webLinkOrNull(node.linkUrl)
            // Center and right only move the glyphs inside the text's own box.
            // That box is as wide as the words unless it is told to take the row.
            var textModifier: GlanceModifier = GlanceModifier
            if (node.align == "center" || node.align == "right") {
                textModifier = textModifier.fillMaxWidth()
            }
            if (link != null) {
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(link),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                textModifier = textModifier.clickable(
                    androidx.glance.appwidget.action.actionStartActivity(intent),
                )
            }
            Text(
                text = node.value ?: "",
                style = style,
                maxLines = 40,
                modifier = textModifier,
            )
        }
        "progress" -> {
            androidx.glance.appwidget.LinearProgressIndicator(
                progress = node.progressValue.coerceIn(0f, 1f),
                modifier = GlanceModifier.fillMaxWidth().height(10.dp),
                color = colorProvider(node.color) ?: ColorProvider(Color(Tokens.PINK_ARGB)),
                backgroundColor = colorProvider(node.backgroundColor) ?: ColorProvider(Color(Tokens.TRACK_GRAY_ARGB)),
            )
        }
        "canvas" -> {
            // Rendered directly (no remember): Glance content is rebuilt per update,
            // and unkeyed remember slots in child loops could mix bitmaps between canvases.
            val bmp = canvases[node]
            val fit = canvasFitScale(node.width, availableWidth)
            val size = GlanceModifier.width((node.width * fit).dp).height((node.height * fit).dp)
            if (bmp != null) {
                Image(
                    provider = ImageProvider(bmp),
                    contentDescription = null,
                    modifier = size,
                )
            } else {
                Spacer(size)
            }
        }
        "spacer" -> {
            // Flexible spacers (length < 0) are handled by the parent container,
            // which can give them weight; here only fixed lengths occur.
            if (parentHorizontal) Spacer(GlanceModifier.width(node.length.coerceAtLeast(0).dp))
            else Spacer(GlanceModifier.height((node.length.coerceAtLeast(0) * gapScale).dp))
        }
        "divider" -> {
            val cp = colorProvider(node.color) ?: ColorProvider(Color(Tokens.TRACK_GRAY_ARGB))
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(cp),
            ) {}
        }
        "image" -> {
            val bmp = node.imageSource?.let { images[it] }
            if (bmp != null) {
                var m: GlanceModifier = GlanceModifier
                if (node.width > 0) m = m.width(node.width.dp)
                if (node.height > 0) m = m.height(node.height.dp)
                Image(
                    provider = ImageProvider(bmp),
                    contentDescription = null,
                    modifier = m,
                )
            } else {
                Spacer(GlanceModifier.width((if (node.width > 0) node.width else 1).dp))
            }
        }
        else -> { // widget | stack : container
            val inner = innerWidth(node, availableWidth, isRoot)
            var m: GlanceModifier = if (isRoot) GlanceModifier.fillMaxSize() else GlanceModifier
            val bg = colorProvider(node.backgroundColor)
            if (bg != null) {
                m = m.background(bg)
                if (node.cornerRadius > 0) m = m.cornerRadius(node.cornerRadius.dp)
            }
            if (!isRoot) {
                if (node.width > 0) m = m.width(node.width.dp)
                else if (node.direction == "horizontal" && node.children.any { it.type == "spacer" && it.length < 0 }) {
                    // Expand horizontal rows containing flexible spacers so right-aligned items stay separated.
                    m = m.fillMaxWidth()
                }
                if (node.height > 0) m = m.height(node.height.dp)
            }
            m = m.padding(
                start = node.padding.getOrElse(1) { 0 }.dp,
                top = node.padding.getOrElse(0) { 0 }.dp,
                end = node.padding.getOrElse(3) { 0 }.dp,
                bottom = node.padding.getOrElse(2) { 0 }.dp,
            )
            if (node.type == "layer") {
                Box(modifier = m) {
                    LayerChildren(node.children, images, textScale, canvases, inner, gapScale)
                }
                return
            }
            val horizontal = node.direction == "horizontal"
            if (isRoot) {
                Box(modifier = m) {
                    if (horizontal) {
                        Row(
                            verticalAlignment = node.rowAlignment(),
                        ) { ChildrenH(node.spacedChildren(), node.rowAlignment(), images, textScale, canvases, inner, gapScale) }
                    } else {
                        Column(
                            horizontalAlignment = node.columnAlignment(),
                        ) { ChildrenV(node.spacedChildren(), node.columnAlignment(), images, textScale, canvases, inner, gapScale) }
                    }
                }
            } else if (horizontal) {
                Row(
                    modifier = m,
                    verticalAlignment = node.rowAlignment(),
                ) { ChildrenH(node.spacedChildren(), node.rowAlignment(), images, textScale, canvases, inner, gapScale) }
            } else {
                Column(
                    modifier = m,
                    horizontalAlignment = node.columnAlignment(),
                ) { ChildrenV(node.spacedChildren(), node.columnAlignment(), images, textScale, canvases, inner, gapScale) }
            }
        }
    }
}

private fun WidgetNode.rowAlignment() = when (alignItems) {
    "center" -> Alignment.CenterVertically
    "end" -> Alignment.Bottom
    else -> Alignment.Top
}

private fun WidgetNode.columnAlignment() = when (alignItems) {
    "center" -> Alignment.CenterHorizontally
    "end" -> Alignment.End
    else -> Alignment.Start
}

private fun WidgetNode.spacedChildren(): List<WidgetNode> {
    if (spacing == 0) return children
    return buildList {
        val gap = WidgetNode(type = "spacer", length = spacing)
        children.forEachIndexed { index, child ->
            if (index > 0) add(gap)
            add(child)
        }
    }
}

private fun WidgetNode.isFlexibleSpacer() = type == "spacer" && length < 0

/** Glance containers only translate their first ten direct children. */
internal fun glanceChildGroups(children: List<WidgetNode>): List<List<WidgetNode>> {
    val maxChildren = 10
    if (children.size <= maxChildren) return children.map(::listOf)

    // Keep equal-weight spacers in the same parent when fixed runs can be
    // grouped around them. When there are too many runs, use bounded groups.
    val flexible = children.indices.filter { children[it].isFlexibleSpacer() }
    if (flexible.isNotEmpty()) {
        val groups = buildList {
            var start = 0
            for (index in flexible) {
                if (start < index) add(children.subList(start, index))
                add(listOf(children[index]))
                start = index + 1
            }
            if (start < children.size) add(children.subList(start, children.size))
        }
        if (groups.size <= maxChildren) return groups
    }

    val groupSize = (children.size + maxChildren - 1) / maxChildren
    return children.chunked(groupSize)
}

@Composable
private fun LayerChildren(
    children: List<WidgetNode>,
    images: Map<String, Bitmap>,
    textScale: Float,
    canvases: Map<WidgetNode, Bitmap>,
    availableWidth: Float,
    gapScale: Float,
) {
    for (group in glanceChildGroups(children)) {
        val child = group.singleOrNull()
        if (child != null) {
            RenderNode(child, parentHorizontal = false, images = images, textScale = textScale, canvases = canvases, availableWidth = availableWidth, gapScale = gapScale)
        } else {
            Box { LayerChildren(group, images, textScale, canvases, availableWidth, gapScale) }
        }
    }
}

@Composable
private fun RowScope.ChildrenH(
    children: List<WidgetNode>,
    alignment: Alignment.Vertical,
    images: Map<String, Bitmap>,
    textScale: Float,
    canvases: Map<WidgetNode, Bitmap>,
    availableWidth: Float,
    gapScale: Float,
) {
    for (group in glanceChildGroups(children)) {
        val child = group.singleOrNull()
        when {
            child?.isFlexibleSpacer() == true -> Spacer(GlanceModifier.defaultWeight())
            child != null -> RenderNode(child, parentHorizontal = true, images = images, textScale = textScale, canvases = canvases, availableWidth = availableWidth, gapScale = gapScale)
            else -> {
                val modifier = if (group.any { it.isFlexibleSpacer() }) GlanceModifier.defaultWeight() else GlanceModifier
                Row(modifier = modifier, verticalAlignment = alignment) {
                    ChildrenH(group, alignment, images, textScale, canvases, availableWidth, gapScale)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ChildrenV(
    children: List<WidgetNode>,
    alignment: Alignment.Horizontal,
    images: Map<String, Bitmap>,
    textScale: Float,
    canvases: Map<WidgetNode, Bitmap>,
    availableWidth: Float,
    gapScale: Float,
) {
    for (group in glanceChildGroups(children)) {
        val child = group.singleOrNull()
        when {
            child?.isFlexibleSpacer() == true -> Spacer(GlanceModifier.defaultWeight())
            child != null -> RenderNode(child, parentHorizontal = false, images = images, textScale = textScale, canvases = canvases, availableWidth = availableWidth, gapScale = gapScale)
            else -> {
                val modifier = if (group.any { it.isFlexibleSpacer() }) GlanceModifier.defaultWeight() else GlanceModifier
                Column(modifier = modifier, horizontalAlignment = alignment) {
                    ChildrenV(group, alignment, images, textScale, canvases, availableWidth, gapScale)
                }
            }
        }
    }
}

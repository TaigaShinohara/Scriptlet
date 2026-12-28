package app.scriptlet

import app.scriptlet.engine.WidgetNode
import app.scriptlet.widget.BoxSize
import app.scriptlet.widget.ContentFit
import app.scriptlet.widget.TextMeasurer
import app.scriptlet.widget.contentFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class ContentFitTest {

    /** Square letters, lines a third taller than the letters, at a system font size. */
    private fun measurer(fontScale: Float): TextMeasurer = { text, size, _, maxWidth ->
        val letter = size * fontScale
        val lines = ceil(text.length * letter / maxWidth).coerceAtLeast(1f)
        BoxSize(minOf(text.length * letter, maxWidth), lines * letter * 1.33f)
    }

    private fun text(value: String, size: Int) = WidgetNode(type = "text", value = value, fontSize = size)
    private fun gap(length: Int) = WidgetNode(type = "spacer", length = length)

    private val trashDay = WidgetNode(
        type = "widget",
        padding = listOf(14, 14, 14, 14),
        children = listOf(
            text("🗑 今日のゴミ", 14), gap(10), text("燃えるゴミ", 26), gap(6),
            text("明日（火）は プラスチック", 15),
        ),
    )

    @Test
    fun contentThatFitsIsLeftAlone() {
        assertEquals(ContentFit.None, contentFit(trashDay, 363f, 180f, 1f, measureText = measurer(1f)))
    }

    @Test
    fun gapsGiveWayBeforeText() {
        assertEquals(ContentFit(1f, 0.5f), contentFit(trashDay, 363f, 115.8f, 1f, measureText = measurer(1f)))
    }

    /** The size and font setting where the last line was missing on a real phone. */
    @Test
    fun largeSystemFontKeepsTheLastLine() {
        val fit = contentFit(trashDay, 363.4f, 115.8f, 1f, measureText = measurer(1.3f))
        assertTrue("$fit", fit.text < 1f && fit.text >= 0.8f)
    }

    @Test
    fun contentTooTallForAnyStepKeepsItsSize() {
        val list = WidgetNode(type = "widget", children = List(12) { text("予定", 15) })
        assertEquals(ContentFit.None, contentFit(list, 363f, 116f, 1f, measureText = measurer(1f)))
    }

    @Test
    fun rowsCountTheirTallestChildOnly() {
        val row = WidgetNode(type = "stack", direction = "horizontal", children = List(4) { text("晴", 20) })
        val root = WidgetNode(type = "widget", children = listOf(row))
        assertEquals(ContentFit.None, contentFit(root, 363f, 30f, 1f, measureText = measurer(1f)))
    }
}

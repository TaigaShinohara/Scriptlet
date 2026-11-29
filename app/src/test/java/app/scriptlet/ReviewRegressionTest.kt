package app.scriptlet

import app.scriptlet.engine.WidgetNode
import app.scriptlet.engine.readCapped
import app.scriptlet.widget.glanceChildGroups
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewRegressionTest {
    @Test
    fun readsFullResponseAtLimit() {
        val bytes = ByteArray(10_000) { it.toByte() }
        assertArrayEquals(bytes, bytes.inputStream().readCapped(bytes.size))
        assertArrayEquals(bytes, bytes.inputStream().readCapped(bytes.size + 1))
    }

    @Test
    fun rejectsResponseThatExceedsLimitByOneByte() {
        // The first read fills the normal buffer, and the last crosses the cap.
        assertThrows(IOException::class.java) {
            ByteArray(10_001).inputStream().readCapped(10_000)
        }
    }

    @Test
    fun glanceGroupsPreserveEveryChildWithinTheContainerLimit() {
        val nodes = (1..102).map { WidgetNode(type = "text", value = "Item $it") }
        assertEquals(nodes, flattenGlanceGroups(nodes))
    }

    @Test
    fun glanceGroupsKeepFlexibleSpacersInTheSameParentWhenPossible() {
        val fixed = List(8) { WidgetNode(type = "text", value = "Item $it") }
        val space = WidgetNode(type = "spacer", length = -1)
        val nodes = fixed + space + fixed + space + fixed
        val groups = glanceChildGroups(nodes)
        assertEquals(listOf(8, 1, 8, 1, 8), groups.map { it.size })
        assertEquals(nodes, flattenGlanceGroups(nodes))
    }

    private fun flattenGlanceGroups(nodes: List<WidgetNode>): List<WidgetNode> {
        val groups = glanceChildGroups(nodes)
        assertTrue(groups.size <= 10)
        return groups.flatMap { group ->
            if (group.size == 1) group else flattenGlanceGroups(group)
        }
    }
}

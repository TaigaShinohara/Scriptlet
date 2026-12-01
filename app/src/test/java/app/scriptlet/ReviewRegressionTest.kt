package app.scriptlet

import app.scriptlet.engine.FETCH_DEADLINE_MS
import app.scriptlet.engine.SCRIPT_RUN_GRACE_MS
import app.scriptlet.engine.WIDGET_RUN_BUDGET_MS
import app.scriptlet.engine.WIDGET_SCRIPT_BUDGET_MS
import app.scriptlet.engine.WidgetNode
import app.scriptlet.engine.fetchAttemptDeadlineNs
import app.scriptlet.engine.readCapped
import app.scriptlet.widget.AnimLoopStep
import app.scriptlet.widget.animLoopStep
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

    @Test
    fun widgetHostWaitsLongerThanAFullFetchSoTheScriptCanUseItsCache() {
        // The old 18s host cap was shorter than the 28s fetch, so a slow
        // network never reached the script's catch.
        assertTrue(WIDGET_SCRIPT_BUDGET_MS > FETCH_DEADLINE_MS)
        assertEquals(FETCH_DEADLINE_MS + SCRIPT_RUN_GRACE_MS, WIDGET_SCRIPT_BUDGET_MS)
        assertTrue(WIDGET_RUN_BUDGET_MS > WIDGET_SCRIPT_BUDGET_MS)
        assertTrue(SCRIPT_RUN_GRACE_MS >= 2_000L)
    }

    @Test
    fun fetchKeepsItsFullWindowWhenTheCallerHasNoBudget() {
        val now = 1_000_000_000_000L
        val deadline = fetchAttemptDeadlineNs(now, Long.MAX_VALUE)
        assertEquals(now + FETCH_DEADLINE_MS * 1_000_000L, deadline)
    }

    @Test
    fun fetchStopsEarlyEnoughForTheScriptCatchToRun() {
        val now = 5_000_000_000L
        val budgetMs = FETCH_DEADLINE_MS + SCRIPT_RUN_GRACE_MS
        val runDeadline = now + budgetMs * 1_000_000L
        val deadline = fetchAttemptDeadlineNs(now, runDeadline)
        val fetchEndsMs = (deadline - now) / 1_000_000L
        val leftForCatchMs = (runDeadline - deadline) / 1_000_000L
        assertEquals(FETCH_DEADLINE_MS, fetchEndsMs)
        assertTrue(leftForCatchMs >= SCRIPT_RUN_GRACE_MS)
    }

    @Test
    fun shortCallerBudgetFailsTheFetchWhileLeavingTheCatchSomeTime() {
        val now = 0L
        val runDeadline = 10_000L * 1_000_000L
        val deadline = fetchAttemptDeadlineNs(now, runDeadline)
        assertEquals(runDeadline - SCRIPT_RUN_GRACE_MS * 1_000_000L, deadline)
        assertTrue(deadline < now + FETCH_DEADLINE_MS * 1_000_000L)
    }

    @Test
    fun animationLoopParksWhileTheScreenIsOffAndWidgetsRemain() {
        assertEquals(AnimLoopStep.ParkUntilScreenOn, animLoopStep(screenOn = false, widgetCount = 2))
        assertEquals(AnimLoopStep.Render, animLoopStep(screenOn = true, widgetCount = 2))
        assertEquals(AnimLoopStep.CountEmpty, animLoopStep(screenOn = false, widgetCount = 0))
        assertEquals(AnimLoopStep.CountEmpty, animLoopStep(screenOn = true, widgetCount = 0))
    }

    private fun flattenGlanceGroups(nodes: List<WidgetNode>): List<WidgetNode> {
        val groups = glanceChildGroups(nodes)
        assertTrue(groups.size <= 10)
        return groups.flatMap { group ->
            if (group.size == 1) group else flattenGlanceGroups(group)
        }
    }
}

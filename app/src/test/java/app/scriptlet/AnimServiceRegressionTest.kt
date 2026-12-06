package app.scriptlet

import app.scriptlet.widget.AnimStates
import app.scriptlet.widget.needsNotificationPermission
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimServiceRegressionTest {
    @Test
    fun screenOnRestartsClocksOnTheNextLoopPassOnly() {
        val states = AnimStates()
        val state = states.get(1).apply {
            frame = 5
            intervalMs = 100
            startUptime = 1_000
            nextDueUptime = 9_999
        }
        thread { states.requestResume() }.join()
        // The requesting thread changes nothing by itself.
        assertEquals(1_000L, state.startUptime)
        states.applyResume(now = 60_000)
        assertEquals(59_500L, state.startUptime)
        assertEquals(60_000L, state.nextDueUptime)
        // One request, one restart.
        states.applyResume(now = 70_000)
        assertEquals(59_500L, state.startUptime)
    }

    @Test
    fun screenOnDuringWidgetChangesDoesNotBreakTheLoop() {
        val states = AnimStates()
        val screen = thread { repeat(20_000) { states.requestResume() } }
        repeat(20_000) { i ->
            states.retain(listOf(i, i + 1))
            states.get(i + 1)
            states.applyResume(i.toLong())
        }
        screen.join()
        assertTrue(20_000 in states.ids)
    }

    @Test
    fun notificationPermissionIsAskedOnlyFromAndroid13WhenMissing() {
        assertFalse(needsNotificationPermission(sdk = 32, granted = false))
        assertTrue(needsNotificationPermission(sdk = 33, granted = false))
        assertFalse(needsNotificationPermission(sdk = 36, granted = true))
    }
}

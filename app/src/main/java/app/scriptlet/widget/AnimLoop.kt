package app.scriptlet.widget

import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What the animation loop does on one look at the widget list.
 * Screen-off with widgets still placed parks until the screen turns on.
 * It does not poll.
 */
internal enum class AnimLoopStep {
    Render,
    ParkUntilScreenOn,
    CountEmpty,
}

internal fun animLoopStep(screenOn: Boolean, widgetCount: Int): AnimLoopStep = when {
    widgetCount <= 0 -> AnimLoopStep.CountEmpty
    !screenOn -> AnimLoopStep.ParkUntilScreenOn
    else -> AnimLoopStep.Render
}

internal class AnimWidgetState {
    var frame: Int = 0
    var startUptime: Long = 0
    var intervalMs: Long = 200
    var nextDueUptime: Long = 0
    var lastStill: Bitmap? = null
}

/**
 * Per-widget clocks. Only the loop coroutine touches the map and the states.
 * Other threads may call [requestResume] and nothing else.
 */
internal class AnimStates {
    private val states = mutableMapOf<Int, AnimWidgetState>()
    private val resumeRequested = AtomicBoolean(false)

    val ids: Set<Int> get() = states.keys

    fun requestResume() = resumeRequested.set(true)

    fun retain(widgetIds: Collection<Int>) {
        states.keys.retainAll(widgetIds.toSet())
    }

    fun get(id: Int): AnimWidgetState = states.getOrPut(id) { AnimWidgetState() }

    /**
     * After a screen-on, restart each widget's clock so elapsedMs does not
     * jump by the whole screen-off duration on the next frame.
     */
    fun applyResume(now: Long) {
        if (!resumeRequested.getAndSet(false)) return
        states.values.forEach {
            it.startUptime = now - it.frame * it.intervalMs
            it.nextDueUptime = now
        }
    }
}

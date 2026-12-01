package app.scriptlet.widget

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

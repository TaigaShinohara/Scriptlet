package app.scriptlet.engine

/**
 * One fetch, retries included. Callers that abandon the whole script must wait
 * longer than this, or the script's catch (cached data) never runs.
 */
internal const val FETCH_DEADLINE_MS = 28_000L

/**
 * Time kept after a fetch gives up, so the script can catch the failure and
 * build a widget from saved data before the caller abandons the run.
 */
internal const val SCRIPT_RUN_GRACE_MS = 4_000L

/**
 * How long the home-screen script itself may run: one full fetch, then the
 * catch that draws saved data.
 */
internal const val WIDGET_SCRIPT_BUDGET_MS = FETCH_DEADLINE_MS + SCRIPT_RUN_GRACE_MS

/**
 * How long the home screen waits for that script. A little longer than the
 * script's own budget, so a script that finishes on time is not thrown away.
 * The old 18s cap was shorter than the fetch, so the catch never ran.
 */
internal const val WIDGET_RUN_BUDGET_MS = WIDGET_SCRIPT_BUDGET_MS + 2_000L

/**
 * Latest moment a fetch may still be in flight.
 *
 * Never later than [fetchDeadlineMs] from [nowNs], and never so late that less
 * than [graceMs] remains before [runDeadlineNs]. A short caller budget therefore
 * fails the fetch while the script can still catch it.
 */
internal fun fetchAttemptDeadlineNs(
    nowNs: Long,
    runDeadlineNs: Long,
    fetchDeadlineMs: Long = FETCH_DEADLINE_MS,
    graceMs: Long = SCRIPT_RUN_GRACE_MS,
): Long {
    require(fetchDeadlineMs >= 0L)
    require(graceMs >= 0L)
    val fetchCapNs = nowNs + fetchDeadlineMs * 1_000_000L
    val leaveRoomNs = runDeadlineNs - graceMs * 1_000_000L
    return minOf(fetchCapNs, leaveRoomNs)
}

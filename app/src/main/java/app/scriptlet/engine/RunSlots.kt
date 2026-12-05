package app.scriptlet.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Serializes script runs on one dedicated thread, and moves on to a fresh
 * thread when the current run will not give the old one back in time.
 *
 * A run is never interrupted from here: QuickJS can stall inside a native
 * call, and closing its thread mid-run is unsafe. A left-behind run keeps its
 * thread until it returns, and the thread is closed then.
 */
internal class RunSlots(
    private val wedgeMs: Long,
    /** How many given-up runs may still be working beside the current one. */
    private val maxAbandoned: Int = 2,
) : AutoCloseable {

    private class Slot {
        val mutex = Mutex()
        val dispatcher = Executors.newSingleThreadExecutor { r ->
            Thread(r, "scriptlet-js").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        var abandoned = false
    }

    /** One requested run. Pass it to [abandon] when nobody waits for the result. */
    class Ticket {
        internal var givenUp = false
        internal var running: Any? = null
    }

    private var current = Slot()
    private var abandonedRunning = 0
    private var closed = false
    private val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "scriptlet-watchdog").apply { isDaemon = true }
    }

    suspend fun <T> run(ticket: Ticket, block: suspend (CoroutineDispatcher) -> T): T {
        val slot = acquire(ticket)
        // Timed from the start of the run, not from the request: waiting in
        // line must not count against it.
        var guard: java.util.concurrent.ScheduledFuture<*>? = null
        try {
            guard = synchronized(this) {
                if (closed) null else watchdog.schedule({ retire(slot) }, wedgeMs, TimeUnit.MILLISECONDS)
            }
            return block(slot.dispatcher)
        } finally {
            guard?.cancel(false)
            synchronized(this) {
                ticket.running = null
                slot.mutex.unlock()
                if (slot.abandoned) abandonedRunning--
                if (slot !== current) slot.dispatcher.close()
            }
        }
    }

    // Polls instead of queueing on one mutex, so a waiting run follows the
    // current slot when the one it was waiting for is retired.
    private suspend fun acquire(ticket: Ticket): Slot {
        while (true) {
            synchronized(this) {
                check(!closed) { "Script engine is closed" }
                if (ticket.givenUp) throw CancellationException("Run abandoned before it started")
                val slot = current
                if (slot.mutex.tryLock()) {
                    ticket.running = slot
                    return slot
                }
            }
            delay(POLL_MS)
        }
    }

    /** A run that has not started never will; a running one stops blocking the next. */
    @Synchronized
    fun abandon(ticket: Ticket) {
        ticket.givenUp = true
        val slot = ticket.running as Slot? ?: return
        // Bounded, so a script that is always too slow cannot pile up threads.
        // The watchdog still frees the slot of a run that never returns.
        if (slot === current && abandonedRunning < maxAbandoned) {
            slot.abandoned = true
            abandonedRunning++
            retire(slot)
        }
    }

    @Synchronized
    private fun retire(slot: Slot) {
        if (!closed && slot === current) current = Slot()
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        watchdog.shutdownNow()
        current.dispatcher.close()
    }

    private companion object {
        const val POLL_MS = 20L
    }
}

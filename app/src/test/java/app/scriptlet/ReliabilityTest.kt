package app.scriptlet

import app.scriptlet.data.loadKvFile
import app.scriptlet.engine.LogBuffer
import app.scriptlet.engine.MAX_LOG_LINES
import app.scriptlet.engine.MAX_LOG_LINE_CHARS
import app.scriptlet.engine.Prelude
import app.scriptlet.engine.RunSlots
import app.scriptlet.widget.LastGoodStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReliabilityTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun brokenStorageFileIsSetAsideBeforeAnythingCanOverwriteIt() {
        val file = tmp.newFile("storage-kv.json").apply { writeText("{\"a\":{\"k\":\"v\"") }
        assertEquals(0, loadKvFile(file)!!.length())
        assertFalse(file.exists())
        assertEquals("{\"a\":{\"k\":\"v\"", tmp.root.resolve("storage-kv.json.broken").readText())
        // A second corruption keeps the first backup.
        file.writeText("oops")
        loadKvFile(file)
        assertEquals("oops", tmp.root.resolve("storage-kv.json.broken.1").readText())
        assertTrue(tmp.root.resolve("storage-kv.json.broken").exists())
    }

    @Test
    fun unreadableStorageFileIsNotReportedAsEmpty() {
        // A directory exists but cannot be read as text.
        assertNull(loadKvFile(tmp.newFolder("storage-kv.json")))
    }

    @Test
    fun logsStopGrowingAtTheCap() {
        val logs = LogBuffer()
        repeat(MAX_LOG_LINES + 50) { logs.add("x".repeat(MAX_LOG_LINE_CHARS * 2)) }
        val out = logs.snapshot()
        assertEquals(MAX_LOG_LINES + 1, out.size)
        assertEquals(MAX_LOG_LINE_CHARS + 1, out.first().length)
        assertTrue(out.last().contains("50件"))
        assertFalse(Prelude.SOURCE.contains("__logs"))
    }

    @Test
    fun abandonedRunDoesNotBlockTheNextOne() = runBlocking {
        RunSlots(wedgeMs = 60_000).use { slots ->
            val release = CountDownLatch(1)
            val started = CountDownLatch(1)
            val ticket = RunSlots.Ticket()
            val stuck = async(Dispatchers.Default) {
                slots.run(ticket) { d ->
                    withContext(d) { started.countDown(); release.await(); "late" }
                }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            slots.abandon(ticket)
            val next = withTimeout(5_000) { slots.run(RunSlots.Ticket()) { d -> withContext(d) { "next" } } }
            assertEquals("next", next)
            release.countDown()
            // The left-behind run still finishes on its own thread.
            assertEquals("late", stuck.await())
        }
    }

    @Test
    fun waitingRunFollowsTheNewSlotWhenTheStuckOneIsRetired() = runBlocking {
        RunSlots(wedgeMs = 300).use { slots ->
            val release = CountDownLatch(1)
            val stuck = async(Dispatchers.Default) {
                slots.run(RunSlots.Ticket()) { d -> withContext(d) { release.await() } }
            }
            delay(50)
            // Queued before the watchdog fired; it used to stay on the old lock.
            val next = withTimeout(5_000) { slots.run(RunSlots.Ticket()) { "next" } }
            assertEquals("next", next)
            release.countDown()
            stuck.await()
        }
    }

    @Test
    fun abandonedRunStillWaitingNeverStarts() = runBlocking {
        RunSlots(wedgeMs = 60_000).use { slots ->
            val release = CountDownLatch(1)
            val first = async(Dispatchers.Default) {
                slots.run(RunSlots.Ticket()) { d -> withContext(d) { release.await() } }
            }
            delay(50)
            var ran = false
            val ticket = RunSlots.Ticket()
            val queued = async(Dispatchers.Default) {
                try {
                    slots.run(ticket) { ran = true }
                    false
                } catch (e: CancellationException) {
                    true
                }
            }
            delay(50)
            slots.abandon(ticket)
            assertTrue(withTimeout(5_000) { queued.await() })
            release.countDown()
            first.await()
            assertFalse(ran)
        }
    }

    @Test
    fun lastGoodTreeBelongsToOneScriptVersion() {
        val store = LastGoodStore(tmp.root.resolve("last"))
        store.save(7, "id", "code", "{\"type\":\"widget\"}\n")
        assertEquals("{\"type\":\"widget\"}\n", store.load(7, "id", "code"))
        assertNull(store.load(7, "id", "edited code"))
        assertNull(store.load(7, "other", "code"))
        assertNull(store.load(8, "id", "code"))
        store.remove(7)
        assertNull(store.load(7, "id", "code"))
    }
}

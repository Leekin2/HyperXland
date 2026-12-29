package io.github.leekin2.xhyperisland.xposed.islanddispatch

import io.github.leekin2.xhyperisland.xposed.islanddispatch.invoke.UpdatePacer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class UpdatePacerTest {

    /** The rule of android.app.NotificationManager on Android 17, taken from the phone's framework. */
    private class AndroidLimit(private var interval: Double = 1000.0) {
        private var last: Long? = null
        var dropped = 0

        fun update(now: Long) {
            val previous = last
            if (previous != null && 1.0 / estimate(now, previous) > 5.0) {
                dropped++
                return
            }
            if (previous != null) interval = estimate(now, previous)
            last = now
        }

        private fun estimate(now: Long, previous: Long) =
            interval * 0.7 + 0.3 * maxOf((now - previous) / 1000.0, 0.0005)
    }

    private var time = 0L
    private val tasks = mutableListOf<Pair<Long, () -> Unit>>()
    private val android = AndroidLimit(interval = 2.0)
    private val known = mutableSetOf<Int>()
    private val screen = mutableMapOf<Int, String>()
    private val sentAt = mutableListOf<Long>()
    private val pacer = UpdatePacer({ time }, { delay, block -> tasks += (time + delay) to block })

    private fun post(id: Int, text: String) = pacer.post(id) {
        if (!known.add(id)) android.update(time)
        screen[id] = text
        sentAt += time
    }

    private fun advance(millis: Long) {
        val end = time + millis
        while (true) {
            val next = tasks.minByOrNull { it.first }?.takeIf { it.first <= end } ?: break
            tasks.remove(next)
            time = maxOf(time, next.first)
            next.second()
        }
        time = end
    }

    @Test
    fun newIslandsAreNeverHeldBack() {
        repeat(20) { post(it, "new $it") }
        assertEquals(20, screen.size)
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun aSingleUpdateGoesOutAtOnce() {
        post(1, "a")
        advance(5_000)
        post(1, "b")
        assertEquals("b", screen[1])
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun theLastOfManyFastUpdatesWins() {
        post(1, "first")
        repeat(300) {
            post(1, "state $it")
            advance(3)
        }
        advance(1_000)
        assertEquals("state 299", screen[1])
        assertEquals(0, android.dropped)
        assertTrue("sent ${sentAt.size}", sentAt.size in 5..15)
    }

    @Test
    fun withoutPacingAndroidWouldLoseTheLastState() {
        repeat(300) { android.update(it * 3L) }
        assertTrue(android.dropped > 250)
    }

    @Test
    fun androidNeverHasAReasonToDrop() {
        val random = Random(7)
        val last = mutableMapOf<Int, String>()
        repeat(4_000) { step ->
            val id = random.nextInt(4)
            last[id] = "$step"
            post(id, "$step")
            advance(if (random.nextInt(10) == 0) random.nextLong(3_000) else random.nextLong(60))
        }
        advance(3_000)
        assertEquals(0, android.dropped)
        assertEquals(last, screen)
    }

    @Test
    fun everyWaitingIslandGetsItsTurn() {
        listOf(1, 2, 3).forEach { post(it, "start") }
        repeat(200) {
            post(1, "one $it")
            advance(5)
        }
        post(2, "two")
        post(3, "three")
        repeat(300) {
            post(1, "again $it")
            advance(5)
        }
        assertEquals("two", screen[2])
        assertEquals("three", screen[3])
        advance(1_000)
        assertEquals("again 299", screen[1])
    }

    @Test
    fun aRemovedIslandDoesNotComeBack() {
        post(1, "first")
        repeat(50) { post(1, "state $it") }
        val sent = sentAt.size
        pacer.forget(1)
        advance(5_000)
        assertEquals(sent, sentAt.size)
        post(1, "new")
        assertEquals("new", screen[1])
    }

    @Test
    fun aFailingUpdateDoesNotStopTheOthers() {
        listOf(1, 2).forEach { post(it, "start") }
        repeat(50) { post(2, "state $it") }
        pacer.post(1) { throw IllegalStateException("gone") }
        post(2, "last")
        repeat(20) { runCatching { advance(300) } }
        assertEquals("last", screen[2])
    }

    @Test
    fun threadsDoNotLoseTheNewestState() {
        val executor = Executors.newScheduledThreadPool(1)
        val shared = UpdatePacer({ System.nanoTime() / 1_000_000 }, { delay, block -> executor.schedule(block, delay, TimeUnit.MILLISECONDS) })
        val counter = Any()
        var next = 0
        var shownValue = -1
        val done = CountDownLatch(4)
        repeat(4) {
            Thread {
                repeat(500) {
                    synchronized(counter) {
                        val value = next++
                        shared.post(1) { shownValue = value }
                    }
                }
                done.countDown()
            }.start()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        Thread.sleep(700)
        executor.shutdown()
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals(1_999, shownValue)
    }
}

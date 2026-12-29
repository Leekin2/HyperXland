package io.github.leekin2.xhyperisland.xposed.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartQueueTest {

    private class FakeScheduler {
        val tasks = ArrayDeque<Pair<Long, () -> Unit>>()

        fun schedule(delayMs: Long, task: () -> Unit) {
            tasks.addLast(delayMs to task)
        }

        fun runNext(): Long? {
            val next = tasks.removeFirstOrNull() ?: return null
            next.second()
            return next.first
        }

        fun runAll(): List<Long> {
            val delays = mutableListOf<Long>()
            while (tasks.isNotEmpty()) {
                delays += runNext()!!
            }
            return delays
        }
    }

    @Test
    fun runsBlocksInRegistrationOrderAndOnlyOnce() {
        val scheduler = FakeScheduler()
        var app: String? = null
        val ran = mutableListOf<String>()
        val queue = StartQueue(
            resolve = { app },
            schedule = scheduler::schedule,
            onBlockError = { _, _ -> },
            onExhausted = {},
        )

        queue.enqueue("first") { ran += "first:$it" }
        queue.enqueue("second") { ran += "second:$it" }
        queue.enqueue("third") { ran += "third:$it" }

        assertEquals(1, scheduler.tasks.size)
        assertEquals(0L, scheduler.runNext())
        assertTrue(ran.isEmpty())

        app = "App"
        assertEquals(AppStart.RETRY_DELAY_MS, scheduler.runNext())
        assertEquals(listOf("first:App", "second:App", "third:App"), ran)
        assertTrue(scheduler.tasks.isEmpty())
    }

    @Test
    fun failingBlockDoesNotStopSubsequentBlocks() {
        val scheduler = FakeScheduler()
        val ran = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val queue = StartQueue(
            resolve = { "App" },
            schedule = scheduler::schedule,
            onBlockError = { tag, err -> errors += "$tag:${err.javaClass.simpleName}" },
            onExhausted = {},
        )

        queue.enqueue("a") { ran += "a" }
        queue.enqueue("b") { throw IllegalStateException("boom") }
        queue.enqueue("c") { ran += "c" }

        scheduler.runAll()

        assertEquals(listOf("a", "c"), ran)
        assertEquals(listOf("b:IllegalStateException"), errors)
    }

    @Test
    fun stopsAndWarnsOnceAfterFortyRetries() {
        val scheduler = FakeScheduler()
        var resolveCalls = 0
        var exhaustedCount = 0
        val ran = mutableListOf<String>()
        val queue = StartQueue<String>(
            resolve = {
                resolveCalls++
                null
            },
            schedule = scheduler::schedule,
            onBlockError = { _, _ -> },
            onExhausted = { exhaustedCount++ },
        )

        queue.enqueue("only") { ran += it }
        val delays = scheduler.runAll()

        assertEquals(1 + AppStart.MAX_ATTEMPTS, resolveCalls)
        assertEquals(1 + AppStart.MAX_ATTEMPTS, delays.size)
        assertEquals(0L, delays.first())
        assertTrue(delays.drop(1).all { it == AppStart.RETRY_DELAY_MS })
        assertEquals(1, exhaustedCount)
        assertTrue(ran.isEmpty())

        queue.enqueue("after") { ran += it }
        assertTrue(scheduler.tasks.isEmpty())
        assertEquals(1, exhaustedCount)
    }

    @Test
    fun lateRegistrationRunsOnNextTurnWithoutRerunningPreviousBlocks() {
        val scheduler = FakeScheduler()
        val ran = mutableListOf<String>()
        val queue = StartQueue(
            resolve = { "App" },
            schedule = scheduler::schedule,
            onBlockError = { _, _ -> },
            onExhausted = {},
        )

        queue.enqueue("early") { ran += "early:$it" }
        scheduler.runAll()
        assertEquals(listOf("early:App"), ran)

        queue.enqueue("late") { ran += "late:$it" }
        assertEquals(listOf("early:App"), ran)
        assertEquals(1, scheduler.tasks.size)
        assertEquals(0L, scheduler.runNext())
        assertEquals(listOf("early:App", "late:App"), ran)
    }
}

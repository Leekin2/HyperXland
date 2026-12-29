package io.github.leekin2.xhyperisland.xposed.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StatusLogTest {

    private var now = 0L
    private val log = StatusLog { now }

    @Test
    fun `apps are letters and their names are never given out`() {
        listOf("com.whatsapp", "org.telegram.messenger", "com.whatsapp").forEach {
            log.decision(it, "MESSAGE", "SHOW", "show")
        }
        assertEquals(listOf("A", "B", "A"), log.decisions().map { it.app })
        val everything = "${log.decisions()} ${log.hooks()} ${log.problems()}"
        assertFalse(everything.contains("whatsapp") || everything.contains("telegram"))
    }

    @Test
    fun `the same decision in a row is counted`() {
        repeat(300) {
            now = it.toLong()
            log.decision("a.b", "LIVE", "LEAVE", "live_throttled")
        }
        val only = log.decisions().single()
        assertEquals(300, only.repeats)
        assertEquals(299L, only.time)
    }

    @Test
    fun `everything is bounded`() {
        repeat(1000) {
            log.decision("app$it", "MESSAGE", "SHOW", "show")
            log.failure("problem $it")
            log.hookInstalled("owner $it")
        }
        assertEquals(StatusLog.MAX_DECISIONS, log.decisions().size)
        assertEquals("?", log.decisions().last().app)
        assertEquals(StatusLog.MAX_PROBLEMS, log.problems().size)
        assertEquals(StatusLog.MAX_OWNERS, log.hooks().size)
    }

    @Test
    fun `letters go on after Z`() {
        assertEquals(listOf("A", "Z", "AA", "AZ", "BA"), listOf(0, 25, 26, 51, 52).map(StatusLog::letters))
    }
}

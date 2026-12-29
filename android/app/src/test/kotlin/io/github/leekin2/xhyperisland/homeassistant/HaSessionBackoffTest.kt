package io.github.leekin2.xhyperisland.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Test

class HaSessionBackoffTest {
    @Test
    fun pausesGrowAndStopAtFiveMinutes() {
        val seconds = (1..12).map { HaSession.backoffMillis(it) / 1_000 }

        assertEquals(listOf(3L, 6L, 12L, 20L, 20L, 40L, 80L, 160L, 300L, 300L, 300L, 300L), seconds)
        assertEquals(300_000L, HaSession.backoffMillis(Int.MAX_VALUE))
    }
}

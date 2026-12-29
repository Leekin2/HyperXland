package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandAvailabilityTest {

    @Test
    fun unavailableWithoutHookedGatesAndDoesNotProbe() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        var probes = 0
        val result = availability.evaluate(gatesHooked = false, labOverride = false, nowMs = 1_000L) {
            probes++
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = 3)
        }
        assertFalse(result.available)
        assertFalse(result.warnUnreadable)
        assertEquals(0, probes)
    }

    @Test
    fun labOverrideAllowsWithoutGatesOrProbing() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        var probes = 0
        val result = availability.evaluate(gatesHooked = false, labOverride = true, nowMs = 1_000L) {
            probes++
            IslandAvailability.Probe(hasWindowViewCreator = false, islandFeature = false, focusProtocol = 0)
        }
        assertTrue(result.available)
        assertEquals(0, probes)
    }

    @Test
    fun requiresWindowViewCreatorClass() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        val result = availability.evaluate(true, false, nowMs = 1_000L) {
            IslandAvailability.Probe(hasWindowViewCreator = false, islandFeature = true, focusProtocol = 3)
        }
        assertFalse(result.available)
        assertFalse(result.warnUnreadable)
    }

    @Test
    fun requiresDynamicFeatureConfigTrue() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        val result = availability.evaluate(true, false, nowMs = 1_000L) {
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = false, focusProtocol = 3)
        }
        assertFalse(result.available)
        assertFalse(result.warnUnreadable)
    }

    @Test
    fun rejectsFocusProtocolBelowThree() {
        for (protocol in listOf(0, 1, 2)) {
            val availability = IslandAvailability(recheckIntervalMs = 10_000L)
            val result = availability.evaluate(true, false, nowMs = 1_000L) {
                IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = protocol)
            }
            assertFalse("protocol=$protocol must not enable island", result.available)
            assertFalse(result.warnUnreadable)
        }
        val ok3 = IslandAvailability(recheckIntervalMs = 10_000L).evaluate(true, false, nowMs = 1_000L) {
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = 3)
        }
        assertTrue(ok3.available)
        val ok4 = IslandAvailability(recheckIntervalMs = 10_000L).evaluate(true, false, nowMs = 1_000L) {
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = 4)
        }
        assertTrue(ok4.available)
    }

    @Test
    fun positiveResultIsCachedWithoutReprobing() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        var probes = 0
        val probe = {
            probes++
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = 3)
        }
        assertTrue(availability.evaluate(true, false, nowMs = 1_000L, probe = probe).available)
        assertTrue(availability.evaluate(true, false, nowMs = 20_000L, probe = probe).available)
        assertTrue(availability.evaluate(true, false, nowMs = 99_000L, probe = probe).available)
        assertEquals(1, probes)
    }

    @Test
    fun negativeResultIsThrottledAndRecoversOnceFlagsAppear() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        var probes = 0
        var protocol = 0
        val probe = {
            probes++
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = protocol)
        }

        val first = availability.evaluate(true, false, nowMs = 1_000L, probe = probe)
        assertFalse(first.available)
        assertFalse(first.warnUnreadable)
        assertEquals(1, probes)

        protocol = 3
        val within = availability.evaluate(true, false, nowMs = 5_000L, probe = probe)
        assertFalse(within.available)
        assertEquals(1, probes)

        val recovered = availability.evaluate(true, false, nowMs = 11_000L, probe = probe)
        assertTrue(recovered.available)
        assertEquals(2, probes)

        protocol = 0
        assertTrue(availability.evaluate(true, false, nowMs = 30_000L, probe = probe).available)
        assertEquals(2, probes)
    }

    @Test
    fun unreadableProbeTreatedAsUnsupportedAndWarnsOnlyOnce() {
        val availability = IslandAvailability(recheckIntervalMs = 10_000L)
        val first = availability.evaluate(true, false, nowMs = 1_000L) {
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = true, focusProtocol = null)
        }
        assertFalse(first.available)
        assertTrue(first.warnUnreadable)

        val second = availability.evaluate(true, false, nowMs = 15_000L) {
            IslandAvailability.Probe(hasWindowViewCreator = true, islandFeature = null, focusProtocol = 3)
        }
        assertFalse(second.available)
        assertFalse(second.warnUnreadable)
    }
}

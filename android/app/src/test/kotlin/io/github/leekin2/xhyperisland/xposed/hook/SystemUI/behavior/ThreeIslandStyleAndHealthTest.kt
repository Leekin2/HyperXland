package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import io.github.leekin2.xhyperisland.xposed.HookGates
import io.github.leekin2.xhyperisland.xposed.HookGroup
import io.github.leekin2.xhyperisland.xposed.HookSettings
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandFeature
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandOrientation
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandSession
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.SchedulingTransaction
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.SessionHealth
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.IslandModePolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.session.CallbackContext
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.session.FeatureBoundary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeIslandStyleAndHealthTest {

    @Test
    fun hyperOs3AlwaysKeepsTheSystemLayout() {
        for (stored in IslandBehaviorConfig.styles + "unknown") {
            assertEquals(IslandBehaviorConfig.DEFAULT, IslandBehaviorConfig.effectiveStyle(stored, modernRuntime = false))
        }
        assertEquals(IslandBehaviorConfig.SINGLE, IslandBehaviorConfig.effectiveStyle("single", modernRuntime = true))
        assertEquals(IslandBehaviorConfig.THREE, IslandBehaviorConfig.effectiveStyle("three", modernRuntime = true))
        assertEquals(IslandBehaviorConfig.DEFAULT, IslandBehaviorConfig.effectiveStyle("unknown", modernRuntime = true))
    }

    @Test
    fun styleTransitionAlwaysDisablesOldStyleBeforeEnablingNewStyle() {
        val events = mutableListOf<String>()
        IslandStyleHooks.transition(
            IslandBehaviorConfig.SINGLE,
            setSingle = { events += "single:$it" },
            setThree = { events += "three:$it" },
        )
        assertEquals(listOf("three:false", "single:true"), events)

        events.clear()
        IslandStyleHooks.transition(
            IslandBehaviorConfig.THREE,
            setSingle = { events += "single:$it" },
            setThree = { events += "three:$it" },
        )
        assertEquals(listOf("single:false", "three:true"), events)

        events.clear()
        IslandStyleHooks.transition(
            IslandBehaviorConfig.DEFAULT,
            setSingle = { events += "single:$it" },
            setThree = { events += "three:$it" },
        )
        assertEquals(listOf("single:false", "three:false"), events)
    }

    @Test
    fun hookGatesSkipIslandStyleWhenDefault() {
        val defaultPrefs = mapPrefs(IslandBehaviorConfig.STYLE_KEY to IslandBehaviorConfig.DEFAULT)
        assertFalse(HookGroup.ISLAND_STYLE in HookGates.needed(defaultPrefs))

        val singlePrefs = mapPrefs(IslandBehaviorConfig.STYLE_KEY to IslandBehaviorConfig.SINGLE)
        assertTrue(HookGroup.ISLAND_STYLE in HookGates.needed(singlePrefs))
    }

    @Test
    fun coreFailureTripsSessionAndRestoresNativeScheduling() {
        val context = CallbackContext()
        val session = IslandSession(Any())
        val tx = SchedulingTransaction(session, emptyList(), null, null)
        var restored = 0
        val boundary = FeatureBoundary(context) { _, _, _, _ -> }.apply {
            restorer = { restored++ }
        }

        context.withTransaction(tx) {
            boundary.core(session, IslandFeature.SCHEDULING, "test core failure") {
                error("boom")
            }
        }

        assertEquals(1, session.health.coreFailureCount)
        assertTrue(session.health.failed)
        assertTrue(tx.settled)
        assertEquals(1, restored)
        assertFalse(
            IslandModePolicy.enabled(
                retiring = false,
                failed = session.health.failed,
                suspended = 0,
                threeIslands = true,
                landscapeFull = false,
                landscapeMore = false,
            ),
        )
        assertTrue(session.health.reset())
        assertFalse(session.health.failed)
        assertEquals(0, session.health.coreFailureCount)
        assertEquals(0, session.health.softFailureCount)
    }

    @Test
    fun repeatedSoftFailuresTripLimitAndRestoreNativeScheduling() {
        val context = CallbackContext()
        val session = IslandSession(Any())
        var restored = 0
        val boundary = FeatureBoundary(context) { _, _, _, _ -> }.apply {
            restorer = { restored++ }
        }

        repeat(SessionHealth.DEFAULT_SOFT_FAILURE_LIMIT - 1) { index ->
            boundary.soft(session, IslandFeature.SPECTRUM, "soft #$index") {
                error("soft failure $index")
            }
            assertFalse("Session must stay active below soft failure limit", session.health.failed)
            assertTrue(session.health.isDegraded(IslandFeature.SPECTRUM))
            assertEquals(0, restored)
        }

        // The 5th soft failure crosses the threshold and forces fallback to native scheduling.
        boundary.soft(session, IslandFeature.SPECTRUM, "soft limit") {
            error("final soft failure")
        }
        assertEquals(SessionHealth.DEFAULT_SOFT_FAILURE_LIMIT, session.health.softFailureCount)
        assertTrue(session.health.failed)
        assertEquals(1, restored)
    }

    @Test
    fun customCoreFailureLimitRespectsCounterBeforeTripping() {
        val health = SessionHealth(coreFailureLimit = 3, softFailureLimit = 5)
        health.fail(IslandFeature.TOUCH)
        health.fail(IslandFeature.TOUCH)
        assertEquals(2, health.coreFailureCount)
        assertFalse(health.failed)

        health.fail(IslandFeature.TOUCH)
        assertEquals(3, health.coreFailureCount)
        assertTrue(health.failed)
    }

    @Test
    fun modePolicyGuardsRetiringFailedSuspendedAndTabletScreens() {
        assertTrue(
            IslandModePolicy.phoneEligible(
                enabled = true,
                orientation = IslandOrientation.PORTRAIT,
                smallestScreenWidthDp = 411,
                tinyScreen = false,
                inConfigRebuild = false,
                showOncePresent = false,
                tempShowPresent = false,
            ),
        )
        assertFalse(
            IslandModePolicy.phoneEligible(
                enabled = true,
                orientation = IslandOrientation.PORTRAIT,
                smallestScreenWidthDp = 600,
                tinyScreen = false,
                inConfigRebuild = false,
                showOncePresent = false,
                tempShowPresent = false,
            ),
        )
        assertFalse(
            IslandModePolicy.phoneEligible(
                enabled = true,
                orientation = IslandOrientation.PORTRAIT,
                smallestScreenWidthDp = 411,
                tinyScreen = false,
                inConfigRebuild = false,
                showOncePresent = true,
                tempShowPresent = false,
            ),
        )
    }

    private fun mapPrefs(vararg entries: Pair<String, String>) = object : HookSettings {
        private val map = entries.toMap()
        override fun boolean(key: String, default: Boolean) = default
        override fun int(key: String, default: Int) = default
        override fun double(key: String, default: Double) = default
        override fun string(key: String, default: String) = map[key] ?: default
        override fun appValues(name: String) = emptyList<String>()
    }
}

package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargePowerPolicyTest {

    @Test
    fun replacesSub50WattLabelsInEnglishTurkishAndChinese() {
        assertEquals("18.4W", ChargePowerPolicy.replaceLeftText("Charging", "18.4W"))
        assertEquals("27.0W", ChargePowerPolicy.replaceLeftText("Quick charging", "27.0W"))
        assertEquals("18,4W", ChargePowerPolicy.replaceLeftText("Şarj oluyor", "18,4W"))
        assertEquals("33,2W", ChargePowerPolicy.replaceLeftText("Hızlı şarj", "33,2W"))
        assertEquals("22.5W", ChargePowerPolicy.replaceLeftText("正在充电", "22.5W"))
        assertEquals("45.0W", ChargePowerPolicy.replaceLeftText("快速充电", "45.0W"))
        assertEquals("52.3W", ChargePowerPolicy.replaceLeftText("67W max", "52.3W"))
        assertEquals("Turbo 88.1W", ChargePowerPolicy.replaceLeftText("Turbo 120W", "88.1W"))
        assertEquals("Charging", ChargePowerPolicy.replaceLeftText("Charging", ""))
    }

    @Test
    fun powerFilterEnforcesCurrentWattageAndChargingBounds() {
        // 19 mA rejected even if voltage would make >= 0.5 W.
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 1, 19_000, 30_000))
        // 20 mA accepted when wattage >= 0.5 W.
        assertEquals(0.5, ChargePowerPolicy.computeChargePowerWatts(true, 1, 20_000, 25_000)!!, 0.0001)
        // Negative kernel sign uses magnitude.
        assertEquals(10.0, ChargePowerPolicy.computeChargePowerWatts(true, 1, -2_500_000, 4_000)!!, 0.0001)

        // 0.4 W rejected, 0.5 W accepted.
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 1, 100_000, 4_000))
        assertEquals(0.5, ChargePowerPolicy.computeChargePowerWatts(true, 1, 125_000, 4_000)!!, 0.0001)

        // 300 W accepted, 301 W rejected.
        assertEquals(300.0, ChargePowerPolicy.computeChargePowerWatts(true, 1, 30_000_000, 10_000)!!, 0.0001)
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 1, 30_100_000, 10_000))

        // Not actively charging (e.g. discharging or full) or unplugged -> null.
        assertNull(ChargePowerPolicy.computeChargePowerWatts(false, 1, 2_000_000, 5_000))
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 0, 2_000_000, 5_000))
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 1, Int.MIN_VALUE, 5_000))
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 1, 0, 5_000))
        assertNull(ChargePowerPolicy.computeChargePowerWatts(true, 1, 2_000_000, 0))
    }

    @Test
    fun tenthsOnlyShowBelowTenWatts() {
        assertEquals(1, ChargePowerPolicy.decimals(8.44))
        assertEquals(1, ChargePowerPolicy.decimals(9.94))
        assertEquals(0, ChargePowerPolicy.decimals(9.95))
        assertEquals(0, ChargePowerPolicy.decimals(66.6))
    }

    @Test
    fun liveModeDetectionExcludesLevelAndDefault() {
        assertTrue(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_POWER, ChargePowerPolicy.MODE_DEFAULT))
        assertTrue(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.MODE_TEMPERATURE))
        assertTrue(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_VOLTAGE, ChargePowerPolicy.MODE_LEVEL))
        assertTrue(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_CURRENT, ChargePowerPolicy.MODE_DEFAULT))
        assertFalse(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_LEVEL, ChargePowerPolicy.MODE_DEFAULT))
        assertFalse(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.MODE_LEVEL))
        assertFalse(ChargePowerPolicy.needsLiveRefresh(ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.MODE_DEFAULT))
    }

    @Test
    fun liveTickerStartsStopsAndNeverRunsWhenIneligible() {
        var visible = false
        var screenOn = true
        var leftMode = ChargePowerPolicy.MODE_POWER
        var rightMode = ChargePowerPolicy.MODE_DEFAULT
        var pendingTask: Runnable? = null
        var scheduleCalls = 0
        var cancelCalls = 0
        var ticks = 0

        val ticker = ChargeLiveTicker(
            scheduleTick = { delayMs, task ->
                assertEquals(ChargePowerPolicy.LIVE_REFRESH_INTERVAL_MS, delayMs)
                scheduleCalls++
                pendingTask = task
            },
            cancelTick = { task ->
                if (pendingTask === task) pendingTask = null
                cancelCalls++
            },
            isEligible = {
                visible && screenOn && ChargePowerPolicy.needsLiveRefresh(leftMode, rightMode)
            },
            onTick = { ticks++ },
        )

        // Island hidden -> zero timers scheduled.
        ticker.sync()
        assertFalse(ticker.isRunning)
        assertEquals(0, scheduleCalls)
        assertNull(pendingTask)

        // Level-only selected while visible -> still zero timers.
        visible = true
        leftMode = ChargePowerPolicy.MODE_LEVEL
        ticker.sync()
        assertFalse(ticker.isRunning)
        assertEquals(0, scheduleCalls)

        // Switch to live power while visible + screen on -> starts and ticks every 1 s.
        leftMode = ChargePowerPolicy.MODE_POWER
        ticker.sync()
        assertTrue(ticker.isRunning)
        assertEquals(1, scheduleCalls)
        assertNotNull(pendingTask)

        pendingTask!!.run()
        assertEquals(1, ticks)
        assertTrue(ticker.isRunning)
        assertEquals(2, scheduleCalls)

        // Screen turns off -> stops and cancels pending callback.
        screenOn = false
        ticker.sync()
        assertFalse(ticker.isRunning)
        assertNull(pendingTask)
        assertEquals(1, cancelCalls)

        // Screen back on while island still visible -> resumes cleanly.
        screenOn = true
        ticker.sync()
        assertTrue(ticker.isRunning)
        assertNotNull(pendingTask)

        // Island becomes invisible (or weak ref cleared) before next tick fires -> self-stops without running onTick.
        visible = false
        val staleTask = pendingTask!!
        staleTask.run()
        assertEquals(1, ticks)
        assertFalse(ticker.isRunning)
        assertNull(pendingTask)
    }

    @Test
    fun chargeDurationAndSampleFreshnessPolicyWorkAsExpected() {
        // Keep island after decimal animation on persistent or custom > anim duration.
        assertTrue(ChargePowerPolicy.shouldKeepIslandAfterChargeAnim(ChargePowerPolicy.DURATION_PERSISTENT, 5_000L, 5_000L))
        assertTrue(ChargePowerPolicy.shouldKeepIslandAfterChargeAnim(ChargePowerPolicy.DURATION_CUSTOM, 15_000L, 5_000L))
        assertFalse(ChargePowerPolicy.shouldKeepIslandAfterChargeAnim(ChargePowerPolicy.DURATION_CUSTOM, 5_000L, 5_000L))
        assertFalse(ChargePowerPolicy.shouldKeepIslandAfterChargeAnim(ChargePowerPolicy.DURATION_CUSTOM, 3_000L, 5_000L))
        assertFalse(ChargePowerPolicy.shouldKeepIslandAfterChargeAnim(ChargePowerPolicy.DURATION_DEFAULT, 15_000L, 5_000L))

        // Remaining custom bundle duration subtracts elapsed time, floored at 1000 ms.
        assertEquals(
            15_000L,
            ChargePowerPolicy.resolveBundleDurationMillis(ChargePowerPolicy.DURATION_CUSTOM, 15, 1_000L, 1_000L),
        )
        assertEquals(
            10_500L,
            ChargePowerPolicy.resolveBundleDurationMillis(ChargePowerPolicy.DURATION_CUSTOM, 15, 1_000L, 5_500L),
        )
        assertEquals(
            1_000L,
            ChargePowerPolicy.resolveBundleDurationMillis(ChargePowerPolicy.DURATION_CUSTOM, 15, 1_000L, 20_000L),
        )
        assertEquals(
            Int.MAX_VALUE.toLong(),
            ChargePowerPolicy.resolveBundleDurationMillis(ChargePowerPolicy.DURATION_PERSISTENT, 15, 1_000L, 5_000L),
        )
        assertNull(
            ChargePowerPolicy.resolveBundleDurationMillis(ChargePowerPolicy.DURATION_DEFAULT, 15, 1_000L, 5_000L),
        )

        // Default right-side battery refresh runs every 5 s only when duration is non-default and no 1 s live mode is active.
        assertEquals(
            ChargePowerPolicy.DEFAULT_RIGHT_LEVEL_REFRESH_INTERVAL_MS,
            ChargePowerPolicy.refreshIntervalMs(ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.DURATION_PERSISTENT),
        )
        assertEquals(
            ChargePowerPolicy.LIVE_REFRESH_INTERVAL_MS,
            ChargePowerPolicy.refreshIntervalMs(ChargePowerPolicy.MODE_POWER, ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.DURATION_PERSISTENT),
        )
        assertNull(
            ChargePowerPolicy.refreshIntervalMs(ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.MODE_DEFAULT, ChargePowerPolicy.DURATION_DEFAULT),
        )

        // Freshness guard rejects samples older than 3 s.
        assertFalse(ChargePowerPolicy.isSampleFresh(0L, 5_000L))
        assertTrue(ChargePowerPolicy.isSampleFresh(5_000L, 8_000L))
        assertFalse(ChargePowerPolicy.isSampleFresh(5_000L, 8_001L))
        assertTrue(ChargePowerPolicy.containsWattage("67W max"))
        assertFalse(ChargePowerPolicy.containsWattage("Quick charging"))

        // Extended charge island dismisses on disable/block/default duration, never touches stock islands.
        assertTrue(ChargePowerPolicy.shouldDismissExtendedChargeIsland(extended = true, enabled = false, blocked = false, durationMode = ChargePowerPolicy.DURATION_PERSISTENT))
        assertTrue(ChargePowerPolicy.shouldDismissExtendedChargeIsland(extended = true, enabled = true, blocked = true, durationMode = ChargePowerPolicy.DURATION_PERSISTENT))
        assertTrue(ChargePowerPolicy.shouldDismissExtendedChargeIsland(extended = true, enabled = true, blocked = false, durationMode = ChargePowerPolicy.DURATION_DEFAULT))
        assertFalse(ChargePowerPolicy.shouldDismissExtendedChargeIsland(extended = true, enabled = true, blocked = false, durationMode = ChargePowerPolicy.DURATION_PERSISTENT))
        assertFalse(ChargePowerPolicy.shouldDismissExtendedChargeIsland(extended = true, enabled = true, blocked = false, durationMode = ChargePowerPolicy.DURATION_CUSTOM))
        assertFalse(ChargePowerPolicy.shouldDismissExtendedChargeIsland(extended = false, enabled = false, blocked = true, durationMode = ChargePowerPolicy.DURATION_DEFAULT))
    }
}

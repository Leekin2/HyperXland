package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HotspotTrafficMeterTest {

    private interface FakeSoftApCallback {
        fun onStateChanged(state: Int, reason: Int)
        fun onConnectedClientsChanged(clients: List<String>)
    }

    private interface FakeTetheringEventCallback {
        fun onTetheredInterfacesChanged(interfaces: List<String>)
    }

    class FakeSoftApState(private val value: Int) {
        fun getState(): Int = value
    }

    @Test
    fun `counts devices of all bands, not of the band that changed`() {
        assertEquals(3, HotspotIslandHook.readTotalClients(arrayOf(listOf("a", "b", "c"))))
        assertEquals(0, HotspotIslandHook.readTotalClients(arrayOf(emptyList<Any>())))
        assertEquals(null, HotspotIslandHook.readTotalClients(arrayOf(Any(), emptyList<Any>())))
        assertEquals(null, HotspotIslandHook.readTotalClients(null))
    }

    @Test
    fun softApStateIsReadFromBothCallbackForms() {
        assertEquals(13, HotspotIslandHook.readSoftApState(13))
        assertEquals(13, HotspotIslandHook.readSoftApState(FakeSoftApState(13)))
        assertEquals(null, HotspotIslandHook.readSoftApState(null))
    }

    @Test
    fun callbackProxiesWorkInHashMapWithCorrectEqualsHashCodeToString() {
        val softAp = HotspotIslandHook.createCallbackProxy(FakeSoftApCallback::class.java, "SoftApCallback") { _, _ -> }
        val tethering = HotspotIslandHook.createCallbackProxy(FakeTetheringEventCallback::class.java, "TetheringEventCallback") { _, _ -> }

        val map = HashMap<Any, String>()
        map[softAp] = "softap"
        map[tethering] = "tether"

        assertEquals("softap", map[softAp])
        assertEquals("tether", map[tethering])
        assertTrue(softAp == softAp)
        assertFalse(softAp == tethering)
        assertNotEquals(0, softAp.hashCode())
        assertTrue(softAp.toString().startsWith("HotspotSoftApCallback@"))
        assertTrue(tethering.toString().startsWith("HotspotTetheringEventCallback@"))

        assertEquals("softap", map.remove(softAp))
        assertFalse(map.containsKey(softAp))
        assertEquals("tether", map.remove(tethering))
        assertTrue(map.isEmpty())
    }

    @Test
    fun unknownClientCountIsDistinctFromConfirmedZero() {
        val unknown = HotspotSnapshot(active = true, connectedClients = null)
        val zero = HotspotSnapshot(active = true, connectedClients = 0)
        val one = HotspotSnapshot(active = true, connectedClients = 1)

        assertTrue(HotspotTrafficMeter.shouldShowIsland(enabled = true, snapshot = unknown, showZero = false))
        assertFalse(HotspotTrafficMeter.shouldShowIsland(enabled = true, snapshot = zero, showZero = false))
        assertTrue(HotspotTrafficMeter.shouldShowIsland(enabled = true, snapshot = one, showZero = false))

        assertTrue(HotspotTrafficMeter.shouldShowIsland(enabled = true, snapshot = zero, showZero = true))

        assertFalse(HotspotTrafficMeter.shouldShowIsland(enabled = false, snapshot = one, showZero = true))
        assertFalse(HotspotTrafficMeter.shouldShowIsland(enabled = true, snapshot = one.copy(active = false), showZero = true))
        assertFalse(HotspotTrafficMeter.shouldShowIsland(enabled = true, snapshot = one.copy(nativeIslandPresent = true), showZero = true))
    }

    @Test
    fun unknownClientsRendersUnknownPlaceholderNotZero() {
        val unknown = HotspotSnapshot(active = true, connectedClients = null)
        val (left, right) = HotspotTrafficMeter.resolveSideTexts(
            leftMode = HotspotSideMode.CLIENTS,
            rightMode = HotspotSideMode.NONE,
            snapshot = unknown,
            hotspotLabel = "Hotspot",
            unknownLabel = "—",
            formatClients = { "$it devices" },
        )
        assertEquals("—", left)
        assertEquals("", right)
    }

    @Test
    fun stuckZeroTrafficFallsBackToClientCountWhenClientsConnected() {
        val stuck = HotspotSnapshot(
            active = true,
            connectedClients = 2,
            sessionBytes = 0L,
            speedBytesPerSec = 0L,
            counterAdvanced = false,
        )
        val (left, right) = HotspotTrafficMeter.resolveSideTexts(
            leftMode = HotspotSideMode.CLIENTS,
            rightMode = HotspotSideMode.SPEED,
            snapshot = stuck,
            hotspotLabel = "Hotspot",
            unknownLabel = "—",
            formatClients = { "$it devices" },
        )
        assertFalse(right.contains("0 B"))
        assertEquals("Hotspot", left)
        assertEquals("2 devices", right)

        val (dataLeft, dataRight) = HotspotTrafficMeter.resolveSideTexts(
            leftMode = HotspotSideMode.NONE,
            rightMode = HotspotSideMode.DATA,
            snapshot = stuck,
            hotspotLabel = "Hotspot",
            unknownLabel = "—",
            formatClients = { "$it devices" },
        )
        assertEquals("Hotspot", dataLeft)
        assertEquals("2 devices", dataRight)
    }

    @Test
    fun preSessionNetStatsBucketIsBaselinedAndDoesNotCauseFakeSpike() {
        val meter = HotspotTrafficMeter()
        // First sample sees 50 MB already in the coarse hourly NetworkStats bucket from an earlier session.
        val (b0, s0) = meter.recordSample(
            netStatsSessionBytes = 50L * 1024L * 1024L,
            ifaceTotalBytes = 10_000L,
            nowMonoMs = 1_000L,
        )
        assertEquals(0L, b0)
        assertEquals(0L, s0)
        assertFalse(meter.hasCounterAdvanced())

        // 12 seconds later, NetworkStats increases by 240 KB; interface counter stayed stuck.
        val (b1, s1) = meter.recordSample(
            netStatsSessionBytes = 50L * 1024L * 1024L + 245_760L,
            ifaceTotalBytes = 10_000L,
            nowMonoMs = 13_000L,
        )
        assertTrue(meter.hasCounterAdvanced())
        assertEquals(245_760L, b1)
        assertEquals(20_480L, s1) // 240 KB / 12 s = 20 KB/s
    }

    @Test
    fun advancingIfaceTrafficShowsFormattedBytesAndSpeed() {
        val meter = HotspotTrafficMeter()
        meter.recordSample(netStatsSessionBytes = 500_000L, ifaceTotalBytes = 10_000L, nowMonoMs = 1_000L)
        assertFalse(meter.hasCounterAdvanced())

        val (bytes, speed) = meter.recordSample(
            netStatsSessionBytes = -1L,
            ifaceTotalBytes = 10_000L + 204_800L,
            nowMonoMs = 3_000L,
        )
        assertTrue(meter.hasCounterAdvanced())
        assertEquals(204_800L, bytes)
        assertEquals(102_400L, speed)

        val snapshot = HotspotSnapshot(
            active = true,
            connectedClients = 1,
            sessionBytes = bytes,
            speedBytesPerSec = speed,
            counterAdvanced = meter.hasCounterAdvanced(),
        )
        val (left, right) = HotspotTrafficMeter.resolveSideTexts(
            leftMode = HotspotSideMode.DATA,
            rightMode = HotspotSideMode.SPEED,
            snapshot = snapshot,
            hotspotLabel = "Hotspot",
            unknownLabel = "—",
            formatClients = { "$it device" },
        )
        assertEquals("200.0 KB", left)
        assertEquals("100.0 KB/s", right)
    }

    @Test
    fun trafficModeDetectionSkipsPollingWhenTrafficNotDisplayed() {
        assertFalse(HotspotSideMode.CLIENTS.needsTraffic())
        assertFalse(HotspotSideMode.NONE.needsTraffic())
        assertTrue(HotspotSideMode.DATA.needsTraffic())
        assertTrue(HotspotSideMode.SPEED.needsTraffic())
    }

    @Test
    fun nativeDetectorIgnoresOwnIslandAndDetectsSystemHotspotFocusNotification() {
        assertFalse(
            HotspotNativeDetector.isNativeHotspotIsland(
                packageName = "com.android.systemui",
                notifId = HotspotIslandHook.NOTIF_ID,
                ownNotifId = HotspotIslandHook.NOTIF_ID,
                ownerExtra = "io.github.leekin2.xhyperisland",
                hasFocusParam = true,
                channelId = "hotspot",
                tag = null,
                key = "0|com.android.systemui|1|hotspot|1000",
                focusParamRaw = "{\"title\":\"Hotspot\"}",
            ),
        )
        assertTrue(
            HotspotNativeDetector.isNativeHotspotIsland(
                packageName = "com.android.networkstack.tethering",
                notifId = 42,
                ownNotifId = HotspotIslandHook.NOTIF_ID,
                ownerExtra = null,
                hasFocusParam = true,
                channelId = "tethering_status",
                tag = "softap",
                key = "0|com.android.networkstack.tethering|42|softap|1073",
                focusParamRaw = "{\"scene\":\"hotspot\"}",
            ),
        )
        assertFalse(
            HotspotNativeDetector.isNativeHotspotIsland(
                packageName = "com.example.chat",
                notifId = 7,
                ownNotifId = HotspotIslandHook.NOTIF_ID,
                ownerExtra = null,
                hasFocusParam = true,
                channelId = "hotspot",
                tag = null,
                key = "0|com.example.chat|7|null|10200",
                focusParamRaw = "hotspot",
            ),
        )
    }
}

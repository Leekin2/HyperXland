package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HotspotIslandHook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandSwipeHotspotTest {

    @Test
    fun identifiesOnlyOurOwnSystemUiHotspotIsland() {
        assertTrue(
            IslandSwipeActionHook.isOwnHotspotIsland(
                packageName = "com.android.systemui",
                notifId = HotspotIslandHook.NOTIF_ID,
                owner = "io.github.leekin2.xhyperisland",
            ),
        )
        assertFalse(
            IslandSwipeActionHook.isOwnHotspotIsland(
                packageName = "com.android.systemui",
                notifId = HotspotIslandHook.NOTIF_ID,
                owner = "com.other.mod",
            ),
        )
        assertFalse(
            IslandSwipeActionHook.isOwnHotspotIsland(
                packageName = "com.android.systemui",
                notifId = 12345,
                owner = "io.github.leekin2.xhyperisland",
            ),
        )
        assertFalse(
            IslandSwipeActionHook.isOwnHotspotIsland(
                packageName = "com.whatsapp",
                notifId = HotspotIslandHook.NOTIF_ID,
                owner = "io.github.leekin2.xhyperisland",
            ),
        )
    }

    @Test
    fun ownHotspotSwipeWorksEvenWhenSwipePrefIsOffAndIgnoreOngoingIsTrue() {
        assertEquals(
            "hide_island",
            IslandSwipeActionHook.resolveEffectiveSwipeAction(
                configuredAction = "none",
                keepUntilRead = false,
                isOwnHotspot = true,
            ),
        )
        assertEquals(
            "hide_island",
            IslandSwipeActionHook.resolveEffectiveSwipeAction(
                configuredAction = "hide_island",
                keepUntilRead = false,
                isOwnHotspot = true,
            ),
        )
        assertEquals(
            "cancel_notification",
            IslandSwipeActionHook.resolveEffectiveSwipeAction(
                configuredAction = "cancel_notification",
                keepUntilRead = false,
                isOwnHotspot = true,
            ),
        )
        // Own hotspot bypasses ignore-ongoing preference; other ongoing/updatable islands still obey it.
        assertFalse(
            IslandSwipeActionHook.shouldIgnoreOngoing(
                ignoreOngoingPref = true,
                ongoing = true,
                updatable = true,
                isOwnHotspot = true,
            ),
        )
        assertTrue(
            IslandSwipeActionHook.shouldIgnoreOngoing(
                ignoreOngoingPref = true,
                ongoing = true,
                updatable = true,
                isOwnHotspot = false,
            ),
        )
        assertTrue(
            IslandSwipeActionHook.shouldIgnoreOngoing(
                ignoreOngoingPref = true,
                ongoing = false,
                updatable = true,
                isOwnHotspot = false,
            ),
        )
        assertFalse(
            IslandSwipeActionHook.shouldIgnoreOngoing(
                ignoreOngoingPref = false,
                ongoing = true,
                updatable = true,
                isOwnHotspot = false,
            ),
        )
    }
}

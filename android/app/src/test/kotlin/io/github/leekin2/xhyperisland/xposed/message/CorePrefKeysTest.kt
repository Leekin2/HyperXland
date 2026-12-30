package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CorePrefKeysTest {

    @Test
    fun sharedCoreKeysIncludeBluetoothEventsAndRunWithOriginal() {
        assertTrue("pref_bluetooth_island_events" in CorePrefKeys.KEYS)
        assertTrue("pref_run_with_original" in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.PREF_COPY_CODE in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.PREF_CALL_ISLAND in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.PREF_ISLAND_REPLY in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.PREF_RECENT_MESSAGES in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.PREF_ORIGINAL_LSPOSED_STATE in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF in CorePrefKeys.KEYS)
        assertTrue(CorePrefKeys.isCoreKey("pref_bluetooth_island_events"))
        assertTrue(CorePrefKeys.isCoreKey("pref_run_with_original"))
        assertTrue(CorePrefKeys.isCoreKey(CorePrefKeys.PREF_COPY_CODE))
        assertTrue(CorePrefKeys.isCoreKey(CorePrefKeys.PREF_CALL_ISLAND))
        assertTrue(CorePrefKeys.isCoreKey(CorePrefKeys.PREF_ISLAND_REPLY))
        assertTrue(CorePrefKeys.isCoreKey(CorePrefKeys.PREF_RECENT_MESSAGES))
        assertTrue(CorePrefKeys.isCoreKey(CorePrefKeys.PREF_ORIGINAL_LSPOSED_STATE))
        assertTrue(CorePrefKeys.isCoreKey(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF))
    }

    @Test
    fun prefixAndNonCoreRulesMatchContract() {
        assertTrue(CorePrefKeys.isCoreKey("pref_scene_surface_dispatcher"))
        assertTrue(CorePrefKeys.isCoreKey("pref_expand_animation_duration"))
        assertTrue(CorePrefKeys.isCoreKey("pref_expand_collapse_mode"))
        assertTrue(CorePrefKeys.isCoreKey("pref_expand_top_gap"))
        assertTrue(CorePrefKeys.isCoreKey("pref_expand_content_top_gap"))

        assertFalse(CorePrefKeys.isCoreKey("pref_generic_whitelist"))
        assertFalse(CorePrefKeys.isCoreKey("pref_app_config_com.whatsapp"))
    }
}

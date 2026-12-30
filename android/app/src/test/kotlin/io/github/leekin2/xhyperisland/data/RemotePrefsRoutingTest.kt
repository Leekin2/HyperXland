package io.github.leekin2.xhyperisland.data

import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.utils.IslandWidthPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePrefsRoutingTest {
    @Test
    fun bluetoothEventsStayInTheExistingCoreGroup() {
        val key = "pref_bluetooth_island_events"

        assertEquals("HyperIslandXposedCore", RemotePrefsRouting.nameForKey(key))
        assertNull(RemotePrefsRouting.shardIndexForKey(key))
    }

    @Test
    fun appConfigKeepsItsExistingShard() {
        val key = "pref_app_config_com.example"

        assertEquals(8, RemotePrefsRouting.shardIndexForKey(key))
        assertEquals("HyperIslandXposedShard8", RemotePrefsRouting.nameForKey(key))
    }

    @Test
    fun customAndNewCoreKeysRouteToCoreGroup() {
        val requiredCoreKeys = listOf(
            CorePrefKeys.PREF_RUN_WITH_ORIGINAL,
            CorePrefKeys.PREF_COPY_CODE,
            CorePrefKeys.PREF_CALL_ISLAND,
            CorePrefKeys.PREF_ISLAND_REPLY,
            CorePrefKeys.PREF_GUARD_RESET_AT,
            SystemUiEffectLevel.KEY,
            IslandWidthPreferences.KEEP_ENABLED_KEY,
            IslandWidthPreferences.KEEP_WIDTH_KEY,
            CatDenSettings.FIXED_WIDTH_ENABLED,
            CatDenSettings.FIXED_WIDTH,
        )
        for (key in requiredCoreKeys) {
            assertEquals("Expected $key in core prefs", RemotePrefsRouting.CORE_NAME, RemotePrefsRouting.nameForKey(key))
            assertNull("Expected $key to have null shard index", RemotePrefsRouting.shardIndexForKey(key))
            assertTrue("Expected CorePrefKeys.isCoreKey($key)", CorePrefKeys.isCoreKey(key))
        }
    }

    @Test
    fun writerAndReaderResolveIdenticalGroupForAllKeys() {
        val sampleKeys = listOf(
            CorePrefKeys.PREF_RUN_WITH_ORIGINAL,
            CorePrefKeys.PREF_COPY_CODE,
            CorePrefKeys.PREF_CALL_ISLAND,
            CorePrefKeys.PREF_ISLAND_REPLY,
            CorePrefKeys.PREF_GUARD_RESET_AT,
            SystemUiEffectLevel.KEY,
            IslandWidthPreferences.KEEP_ENABLED_KEY,
            IslandWidthPreferences.KEEP_WIDTH_KEY,
            CatDenSettings.FIXED_WIDTH_ENABLED,
            CatDenSettings.FIXED_WIDTH,
            "pref_expand_animation_duration",
            "pref_expand_collapse_mode",
            "pref_expand_top_gap",
            "pref_expand_content_top_gap",
            "pref_scene_surface_dispatcher",
            "pref_generic_whitelist",
            "pref_app_config_com.whatsapp",
            "pref_app_config_org.telegram.messenger",
            "pref_island_behavior_style",
            "pref_privacy_island_options",
        )
        for (logicalKey in sampleKeys) {
            val storageKey = "${RemotePrefsRouting.KEY_PREFIX}$logicalKey"
            val writerGroup = RemotePrefsRouting.nameForKey(storageKey.removePrefix(RemotePrefsRouting.KEY_PREFIX))
            val readerShard = RemotePrefsRouting.shardIndexForKey(logicalKey)
            val readerGroup = readerShard?.let(RemotePrefsRouting::shardName) ?: RemotePrefsRouting.CORE_NAME
            assertEquals("Writer and reader mismatch for $logicalKey", writerGroup, readerGroup)
            if (CorePrefKeys.isCoreKey(logicalKey)) {
                assertEquals(RemotePrefsRouting.CORE_NAME, writerGroup)
            } else {
                assertNotNull(readerShard)
                assertTrue(readerShard in 0 until RemotePrefsRouting.SHARD_COUNT)
                val legacyShard = (storageKey.hashCode() and Int.MAX_VALUE) % RemotePrefsRouting.SHARD_COUNT
                assertEquals("Legacy shard changed for $logicalKey", legacyShard, readerShard)
            }
        }
    }
}

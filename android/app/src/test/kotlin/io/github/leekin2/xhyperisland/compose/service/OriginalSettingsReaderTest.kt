package io.github.leekin2.xhyperisland.compose.service

import io.github.leekin2.xhyperisland.compose.data.PresetStore
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalSettingsReaderTest {

    private fun xml(body: String) =
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n$body\n</map>\n".toByteArray()

    private fun backup(body: String) = requireNotNull(OriginalSettingsReader.toBackup(xml(body)))

    @Test
    fun everyKindOfSettingReachesTheImport() {
        val raw = backup(
            """
            <string name="flutter.pref_generic_whitelist">com.whatsapp,org.telegram.messenger</string>
            <boolean name="flutter.pref_keep_island" value="true" />
            <long name="flutter.pref_big_island_max_width" value="320" />
            <int name="flutter.pref_theme_seed_color" value="-7" />
            <string name="flutter.pref_island_height">${ConfigStorageSchema.DOUBLE_PREFIX}31.5</string>
            <long name="flutter.pref_config_schema_version" value="2" />
            <string name="flutter.pref_app_config_com.whatsapp">{&quot;channels&quot;:{&quot;enabled&quot;:[&quot;grup &amp; sohbet 😀&quot;]}}</string>
            """,
        )
        val parsed = ConfigBackupService.parseBackup(raw)

        assertEquals(2, parsed.version)
        assertEquals(0, parsed.skipped)
        assertEquals("com.whatsapp,org.telegram.messenger", parsed.values["pref_generic_whitelist"])
        assertEquals(true, parsed.values["pref_keep_island"])
        assertEquals(320, (parsed.values["pref_big_island_max_width"] as Number).toInt())
        assertEquals(-7, (parsed.values["pref_theme_seed_color"] as Number).toInt())
        assertEquals(31.5, (parsed.values["pref_island_height"] as Number).toDouble(), 0.0)
        assertFalse("pref_config_app_version" in parsed.values)
        val app = JSONObject(parsed.values["pref_app_config_com.whatsapp"] as String)
        assertEquals("grup & sohbet 😀", app.getJSONObject("channels").getJSONArray("enabled").getString(0))
    }

    @Test
    fun secretsAndForeignEntriesStayBehind() {
        val raw = backup(
            """
            <string name="flutter.pref_ai_api_key">gizli-1</string>
            <string name="flutter.pref_home_assistant_token">gizli-2</string>
            <string name="flutter.pref_ai_url">https://ai.example</string>
            <boolean name="flutter.pref_onboarding_completed" value="true" />
            <string name="flutter.pref_navigation_bar_style">os3</string>
            <boolean name="flutter.pref_floating_navigation_bar" value="true" />
            <string name="flutter.device_id">kimlik</string>
            <string name="pref_without_prefix">x</string>
            <set name="flutter.pref_some_set"><string>a</string></set>
            """,
        )
        assertFalse(raw.contains("gizli") || raw.contains("kimlik"))
        val settings = JSONObject(raw).getJSONObject("settings")
        assertEquals(listOf("pref_ai_url"), settings.keys().asSequence().toList())
    }

    @Test
    fun oldLayoutIsMarkedForMigration() {
        val raw = backup("""<string name="flutter.pref_channels_com.whatsapp">individual_chat</string>""")
        assertEquals(1, ConfigBackupService.parseBackup(raw).version)
    }

    @Test
    fun untouchedInstallHasNothingToImport() {
        assertNull(OriginalSettingsReader.toBackup(xml("")))
        assertNull(OriginalSettingsReader.toBackup(xml("""<string name="flutter.other">1</string>""")))
    }

    @Test
    fun damagedFileIsReportedAsUnreadable() {
        listOf("", "<map><string name=\"flutter.pref_ai_url\">a", "<map>&yok;</map>", "ABX\u0000").forEach { text ->
            val error = runCatching { OriginalSettingsReader.toBackup(text.toByteArray()) }.exceptionOrNull()
            assertFalse(text, (error as OriginalSettingsException).empty)
        }
    }

    @Test
    fun settingsOfNewerVersionsAreSkippedAndCounted() {
        val parsed = ConfigBackupService.parseBackup(
            """{"version":3,"appVersion":"4.0","settings":{
                "pref_keep_island":true,
                "pref_navigation_bar_style":"hologram",
                "pref_new_list":[1,2],
                "pref_app_config_com.example":"{bozuk",
                "hub_cache":"x",
                "pref_cleared":null}}""",
        )
        assertEquals(true, parsed.values["pref_keep_island"])
        assertEquals(setOf("pref_keep_island", "pref_config_app_version"), parsed.values.keys)
        assertEquals(4, parsed.skipped)
    }

    @Test
    fun savedPresetsAreAddedOnceAndKeepOurs() {
        val raw = requireNotNull(
            OriginalSettingsReader.savedPresets(
                xml(
                    """<string name="local_presets">[{&quot;id&quot;:&quot;a&quot;,&quot;title&quot;:&quot;Benim&quot;,
                    &quot;hubId&quot;:&quot;9&quot;,&quot;sections&quot;:{&quot;theme&quot;:{&quot;pref_theme_mode&quot;:&quot;dark&quot;}}},
                    {&quot;id&quot;:&quot;b&quot;,&quot;title&quot;:&quot;&quot;,&quot;sections&quot;:{}}]</string>
                    <string name="hub_cache">[]</string>""",
                ),
            ),
        )
        val incoming = PresetStore.parseList(raw)
        assertEquals(listOf("Benim"), PresetStore.missingPresets(emptyList(), incoming).map { it.title })

        val ours = incoming.first().copy(title = "Bizimki")
        assertTrue(PresetStore.missingPresets(listOf(ours), incoming).isEmpty())
    }
}

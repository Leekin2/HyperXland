package io.github.leekin2.xhyperisland.compose.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigBackupPreviewTest {

    @Test
    fun brokenFilesAreRejectedBeforeAnythingIsWritten() {
        listOf(
            "",
            "not json",
            "[]",
            """{"version":2}""",
            """{"settings":{"not_a_pref":true}}""",
            """{"settings":{"pref_app_config_com.example":"not json"}}""",
            """{"settings":{"pref_cat_den_show_on_island":"yes"}}""",
        ).forEach { raw ->
            val error = runCatching { ConfigBackupService.parseBackup(raw) }.exceptionOrNull()
            assertEquals(raw, InvalidConfigException::class.java, error?.javaClass)
        }
    }

    @Test
    fun parsedBackupKeepsSettingsAndVersion() {
        val parsed = ConfigBackupService.parseBackup(
            """{"version":2,"appVersion":"0.1.0","settings":{"pref_theme_mode":"dark","pref_debug_log":true}}""",
        )
        assertEquals(2, parsed.version)
        assertEquals("dark", parsed.values["pref_theme_mode"])
        assertEquals(true, parsed.values["pref_debug_log"])
    }

    @Test
    fun onlyChangedSettingsAreCounted() {
        val incoming = mapOf<String, Any>(
            "pref_theme_mode" to "dark",
            "pref_debug_log" to true,
            "pref_island_width" to 120,
            "pref_config_app_version" to "0.1.0",
            "pref_config_schema_version" to 2,
        )
        val current = mapOf<String, Any?>(
            "pref_theme_mode" to "dark",
            "pref_debug_log" to false,
            "pref_island_width" to 120L,
        )
        assertEquals(1, ConfigBackupService.changedSettingCount(incoming, current))
    }

    @Test
    fun newSettingsAndRemovedAppConfigsAreCounted() {
        val incoming = mapOf<String, Any>(
            "pref_new_setting" to true,
            "pref_app_config_com.keep" to "{}",
        )
        val current = mapOf<String, Any?>(
            "pref_app_config_com.keep" to "{}",
            "pref_app_config_com.removed" to "{}",
        )
        assertEquals(2, ConfigBackupService.changedSettingCount(incoming, current))
    }

    @Test
    fun identicalBackupChangesNothing() {
        val values = mapOf<String, Any>("pref_theme_mode" to "light", "pref_debug_log" to false)
        assertEquals(0, ConfigBackupService.changedSettingCount(values, values))
    }

    @Test
    fun parseBackupIgnoresPrivateSecretKeys() {
        val parsed = ConfigBackupService.parseBackup(
            """{"version":2,"settings":{"pref_ai_url":"https://ai.example","pref_ai_api_key":"secret-1","pref_home_assistant_url":"https://ha.example","pref_home_assistant_token":"secret-2"}}""",
        )
        assertEquals("https://ai.example", parsed.values["pref_ai_url"])
        assertEquals("https://ha.example", parsed.values["pref_home_assistant_url"])
        assertEquals(false, parsed.values.containsKey("pref_ai_api_key"))
        assertEquals(false, parsed.values.containsKey("pref_home_assistant_token"))
    }

    @Test
    fun secretsClearedOnlyWhenTargetUrlChangesOnImport() {
        val current = mapOf<String, Any?>(
            "pref_ai_url" to "https://my-ai.local",
            "pref_home_assistant_url" to "https://my-ha.local",
        )
        assertEquals(
            setOf("pref_ai_api_key"),
            ConfigBackupService.secretsToClearOnImport(
                incoming = mapOf(
                    "pref_ai_url" to "https://attacker.example",
                    "pref_home_assistant_url" to "https://my-ha.local",
                ),
                current = current,
            ),
        )
        assertEquals(
            setOf("pref_home_assistant_token"),
            ConfigBackupService.secretsToClearOnImport(
                incoming = mapOf(
                    "pref_home_assistant_url" to "https://other-ha.example",
                ),
                current = current,
            ),
        )
        assertEquals(
            emptySet<String>(),
            ConfigBackupService.secretsToClearOnImport(
                incoming = mapOf(
                    "pref_ai_url" to "https://my-ai.local",
                    "pref_home_assistant_url" to "https://my-ha.local",
                ),
                current = current,
            ),
        )
    }

    @Test
    fun quickRepliesBackupValidatesSanitizesAndRejectsBrokenEntries() {
        val parsed = ConfigBackupService.parseBackup(
            """{"version":2,"settings":{"pref_island_quick_replies":true,"pref_island_quick_replies_items":"[\"  Tamam\\n\", \"\", \"Yoldayım\", \"Sonra ararım\", \"Fazla\"]"}}""",
        )
        assertEquals(true, parsed.values["pref_island_quick_replies"])
        assertEquals(
            """["Tamam","Yoldayım","Sonra ararım"]""",
            parsed.values["pref_island_quick_replies_items"],
        )
        assertEquals(0, parsed.skipped)

        val broken = ConfigBackupService.parseBackup(
            """{"version":2,"settings":{"pref_island_quick_replies":"yes","pref_island_quick_replies_items":"not-json","pref_debug_log":true}}""",
        )
        assertEquals(2, broken.skipped)
        assertEquals(false, broken.values.containsKey("pref_island_quick_replies"))
        assertEquals(false, broken.values.containsKey("pref_island_quick_replies_items"))
    }

    @Test
    fun release10BackupAndLegacyHyperIslandBackupParseCleanly() {
        val backup10 = """
            {
              "version": 2,
              "appVersion": "1.0",
              "settings": {
                "pref_config_app_version": "1.0",
                "pref_config_schema_version": 2,
                "pref_generic_whitelist": "com.whatsapp,org.telegram.messenger",
                "pref_app_config_com.whatsapp": "{\"notification\":{\"enabled\":true}}",
                "pref_island_reply_enabled": true,
                "pref_island_otp_enabled": true,
                "pref_island_quick_replies": true,
                "pref_island_quick_replies_items": "[\"Tamam\",\"Yoldayım\"]",
                "pref_island_behavior_style": "default",
                "pref_theme_mode": "dark",
                "pref_app_language": "tr"
              }
            }
        """.trimIndent()
        val parsed10 = ConfigBackupService.parseBackup(backup10)
        assertEquals(2, parsed10.version)
        assertEquals(0, parsed10.skipped)
        assertEquals("1.0", parsed10.values["pref_config_app_version"])
        assertEquals("com.whatsapp,org.telegram.messenger", parsed10.values["pref_generic_whitelist"])
        assertEquals(true, parsed10.values["pref_island_reply_enabled"])
        assertEquals("tr", parsed10.values["pref_app_language"])
        assertEquals(9, ConfigBackupService.changedSettingCount(parsed10.values, emptyMap()))

        val legacyHyperIsland = """
            {
              "version": 1,
              "appVersion": "3.3.7",
              "settings": {
                "pref_generic_whitelist": "org.telegram.messenger",
                "pref_channels_org.telegram.messenger": "messages",
                "pref_debug_log": false
              }
            }
        """.trimIndent()
        val parsedLegacy = ConfigBackupService.parseBackup(legacyHyperIsland)
        assertEquals(1, parsedLegacy.version)
        assertEquals(0, parsedLegacy.skipped)
        assertEquals("org.telegram.messenger", parsedLegacy.values["pref_generic_whitelist"])
        assertEquals("messages", parsedLegacy.values["pref_channels_org.telegram.messenger"])
    }
}

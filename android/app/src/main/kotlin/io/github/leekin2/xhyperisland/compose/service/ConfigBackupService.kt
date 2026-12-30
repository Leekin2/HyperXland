package io.github.leekin2.xhyperisland.compose.service

import android.content.Context
import android.content.SharedPreferences
import io.github.leekin2.xhyperisland.AppLocaleController
import io.github.leekin2.xhyperisland.data.AppLanguages
import io.github.leekin2.xhyperisland.compose.theme.MAX_UI_GLASS_BLUR_RADIUS
import io.github.leekin2.xhyperisland.compose.theme.MAX_UI_GLASS_TRANSPARENCY
import io.github.leekin2.xhyperisland.compose.theme.MAX_WALLPAPER_BLUR_RADIUS
import io.github.leekin2.xhyperisland.compose.theme.MAX_WALLPAPER_BRIGHTNESS
import io.github.leekin2.xhyperisland.compose.theme.MAX_WALLPAPER_DARK_BRIGHTNESS
import io.github.leekin2.xhyperisland.compose.theme.NavigationBarStyle
import io.github.leekin2.xhyperisland.compose.theme.PREF_CARD_GLASS_BLUR_RADIUS
import io.github.leekin2.xhyperisland.compose.theme.PREF_CARD_GLASS_ENABLED
import io.github.leekin2.xhyperisland.compose.theme.PREF_CARD_GLASS_TRANSPARENCY
import io.github.leekin2.xhyperisland.compose.theme.PREF_GLASS_EFFECTS_ENABLED
import io.github.leekin2.xhyperisland.compose.theme.PREF_NAVIGATION_BAR_GLASS_BLUR_RADIUS
import io.github.leekin2.xhyperisland.compose.theme.PREF_NAVIGATION_BAR_GLASS_ENABLED
import io.github.leekin2.xhyperisland.compose.theme.PREF_NAVIGATION_BAR_GLASS_TRANSPARENCY
import io.github.leekin2.xhyperisland.compose.theme.PREF_NAVIGATION_BAR_STYLE
import io.github.leekin2.xhyperisland.compose.theme.PREF_UI_GLASS_BLUR_RADIUS
import io.github.leekin2.xhyperisland.compose.theme.PREF_UI_GLASS_ENABLED
import io.github.leekin2.xhyperisland.compose.theme.PREF_UI_GLASS_TRANSPARENCY
import io.github.leekin2.xhyperisland.compose.theme.PREF_WALLPAPER_BLUR_RADIUS
import io.github.leekin2.xhyperisland.compose.theme.PREF_WALLPAPER_BRIGHTNESS
import io.github.leekin2.xhyperisland.compose.theme.PREF_WALLPAPER_DARK_BRIGHTNESS
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.SystemUiEffectLevel
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import io.github.leekin2.xhyperisland.utils.IslandMediaBackgroundConfig
import io.github.leekin2.xhyperisland.utils.IslandWidthPreferences
import io.github.leekin2.xhyperisland.utils.SoftGlassSceneBrightnessConfig
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HideStatusBarHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarIconLook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarIconsHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HotspotIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HotspotSideMode
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarScrollToTopHook.StatusBarScrollToTopMode
import io.github.leekin2.xhyperisland.xposed.reply.QuickReplies
import org.json.JSONArray
import org.json.JSONObject

internal object ConfigBackupService {
    private const val prefsName = "FlutterSharedPreferences"
    private const val legacyStoragePrefix = "flutter."
    private const val schemaVersion = 2
    private const val appConfigPrefix = "pref_app_config_"
    private const val whitelistKey = "pref_generic_whitelist"

    private fun isLocalPetKey(key: String) = key == CatDenSettings.ADOPTED || key == CatDenSettings.MODEL_ID

    fun exportJson(context: Context): String {
        val prefs = prefs(context)
        migrateLegacyPrefs(prefs)
        val settings = JSONObject()
        logicalEntries(prefs).forEach { (key, value) ->
            if (key.startsWith("pref_") &&
                key !in ConfigStorageSchema.privateKeys &&
                key != CorePrefKeys.PREF_GUARD_RESET_AT &&
                !isLocalPetKey(key)
            ) {
                settings.put(key, exportValue(value))
            }
        }
        val appVersion = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
        settings.put("pref_config_app_version", appVersion)
        settings.put("pref_config_schema_version", schemaVersion)
        return JSONObject()
            .put("version", schemaVersion)
            .put("appVersion", appVersion)
            .put("settings", settings)
            .toString(2)
    }

    /** Parsed backup; nothing is written yet. [skipped] settings cannot be used by this version. */
    internal class ParsedBackup(val values: Map<String, Any>, val version: Int, val skipped: Int)

    internal class ImportPreview(val changed: Int, val skipped: Int)

    /** Validates [raw] and counts what an import would change. Writes nothing. */
    fun previewImport(context: Context, raw: String): ImportPreview {
        val parsed = parseBackup(raw)
        return ImportPreview(
            changed = changedSettingCount(parsed.values, logicalEntries(prefs(context))),
            skipped = parsed.skipped,
        )
    }

    /**
     * Settings whose stored value differs from the backup, plus per-app settings the import removes.
     * Bookkeeping keys (app and schema version) are not user settings and are not counted.
     */
    internal fun changedSettingCount(incoming: Map<String, Any>, current: Map<String, Any?>): Int {
        val changed = incoming.count { (key, value) ->
            key !in metaKeys && !sameValue(current[key]?.let(::exportValue), value)
        }
        val removed = current.keys.count { key -> isImportedAppConfigKey(key) && key !in incoming }
        return changed + removed
    }

    private val metaKeys = setOf("pref_config_app_version", "pref_config_schema_version")

    private fun sameValue(stored: Any?, incoming: Any): Boolean = when {
        stored == null -> false
        stored is Number && incoming is Number -> stored.toDouble() == incoming.toDouble()
        else -> stored == incoming
    }

    internal fun secretsToClearOnImport(incoming: Map<String, Any>, current: Map<String, Any?>): Set<String> {
        val toClear = linkedSetOf<String>()
        val incomingAiUrl = (incoming["pref_ai_url"] as? String)?.trim()
        val currentAiUrl = (current["pref_ai_url"] as? String)?.trim()
        if (incomingAiUrl != null && incomingAiUrl != currentAiUrl) {
            toClear += "pref_ai_api_key"
        }
        val incomingHaUrl = (incoming["pref_home_assistant_url"] as? String)?.trim()
        val currentHaUrl = (current["pref_home_assistant_url"] as? String)?.trim()
        if (incomingHaUrl != null && incomingHaUrl != currentHaUrl) {
            toClear += "pref_home_assistant_token"
        }
        return toClear
    }

    fun importJson(context: Context, raw: String): Int {
        val parsed = parseBackup(raw)
        val values = parsed.values
        val prefs = prefs(context)
        val currentEntries = logicalEntries(prefs)
        val editor = prefs.edit()
        currentEntries.keys.filter(::isImportedAppConfigKey).forEach {
            editor.remove(storageKey(it))
        }
        secretsToClearOnImport(values, currentEntries).forEach { secretKey ->
            editor.remove(storageKey(secretKey))
        }
        var count = 0
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(storageKey(key), value)
                is Number -> if (ConfigStorageSchema.isDouble(key, value)) {
                    editor.putString(storageKey(key), ConfigStorageSchema.encodeDouble(value))
                } else {
                    editor.putLong(storageKey(key), value.toLong())
                }
                is String -> editor.putString(storageKey(key), value)
            }
            if (key !in metaKeys) count++
        }
        val importedVersion = parsed.version
        if (importedVersion >= schemaVersion) {
            editor.putLong(storageKey("pref_config_schema_version"), schemaVersion.toLong())
        }
        editor.putBoolean(storageKey("pref_onboarding_completed"), true)
        if (!editor.commit()) throw IllegalStateException("SharedPreferences commit failed")
        (values[AppLanguages.PREF_KEY] as? String)?.let { AppLocaleController.choose(context, it) }
        return count + migrateLegacyPrefs(prefs, force = importedVersion < schemaVersion)
    }

    /**
     * Reads a backup of this app or of HyperIsland, whose newer versions may hold settings this version
     * does not know. Those are left out and counted. Throws [InvalidConfigException] when nothing is usable.
     */
    internal fun parseBackup(raw: String): ParsedBackup {
        val root = runCatching { JSONObject(raw) }.getOrElse { throw InvalidConfigException() }
        val settings = root.optJSONObject("settings") ?: throw InvalidConfigException()
        val values = linkedMapOf<String, Any>()
        var skipped = 0
        settings.keys().forEach { key ->
            if (isLocalPetKey(key) ||
                key == CorePrefKeys.PREF_GUARD_RESET_AT ||
                key in ConfigStorageSchema.privateKeys
            ) return@forEach
            val value = settings.opt(key)?.takeIf { it !== JSONObject.NULL } ?: return@forEach
            try {
                values[key] = checkedValue(key, value)
            } catch (_: InvalidConfigException) {
                skipped++
            }
        }
        if (values.isEmpty()) throw InvalidConfigException()
        root.optString("appVersion").trim().takeIf(String::isNotEmpty)?.let { appVersion ->
            values.putIfAbsent("pref_config_app_version", appVersion)
        }
        return ParsedBackup(values, root.optInt("version", 1), skipped)
    }

    private fun IntRange.toLongs(): LongRange = first.toLong()..last.toLong()

    /** The value to store for [key]; throws [InvalidConfigException] when this version cannot use it. */
    internal fun checkedValue(key: String, value: Any): Any {
        if (!key.startsWith("pref_") || !validPackageConfig(key, value)) throw InvalidConfigException()
        if (value !is Boolean && value !is String && value !is Number) throw InvalidConfigException()
        return when (key) {
            CatDenSettings.SHOW_ON_ISLAND, CatDenSettings.QUIET, CatDenSettings.EXPANDABLE,
            CatDenSettings.SHOW_IN_BOTTOM_BAR, CatDenSettings.FIXED_WIDTH_ENABLED,
            IslandWidthPreferences.KEEP_ENABLED_KEY,
            CorePrefKeys.PREF_ISLAND_QUICK_REPLIES,
            CorePrefKeys.PREF_CALL_ISLAND,
            HotspotIslandHook.PREF_ENABLED, HotspotIslandHook.PREF_SHOW_ZERO,
            HideStatusBarHook.PREF_ENABLED, HideStatusBarHook.PREF_LOCKSCREEN,
            PREF_GLASS_EFFECTS_ENABLED, PREF_UI_GLASS_ENABLED, PREF_CARD_GLASS_ENABLED,
            PREF_NAVIGATION_BAR_GLASS_ENABLED, IslandMediaBackgroundConfig.KEY ->
                value as? Boolean ?: throw InvalidConfigException()
            StatusBarIconsHook.PREF_SCALE -> (value as? Number)?.toLong()
                ?.coerceIn(StatusBarIconLook.SCALE.toLongs()) ?: throw InvalidConfigException()
            StatusBarIconsHook.PREF_OFFSET_Y -> (value as? Number)?.toLong()
                ?.coerceIn(StatusBarIconLook.OFFSET_Y.toLongs()) ?: throw InvalidConfigException()
            StatusBarIconsHook.PREF_SIDE_INSET -> (value as? Number)?.toLong()
                ?.coerceIn(StatusBarIconLook.SIDE_INSET.toLongs()) ?: throw InvalidConfigException()
            HotspotIslandHook.PREF_LEFT_MODE, HotspotIslandHook.PREF_RIGHT_MODE -> {
                val raw = (value as? String)?.trim()?.lowercase() ?: throw InvalidConfigException()
                HotspotSideMode.entries.firstOrNull { it.storedValue == raw }?.storedValue
                    ?: throw InvalidConfigException()
            }
            HotspotIslandHook.PREF_ICON_COLOR -> {
                val raw = (value as? String)?.trim() ?: throw InvalidConfigException()
                if (raw.isEmpty() || raw.matches(Regex("^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$"))) raw
                else throw InvalidConfigException()
            }
            CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS ->
                QuickReplies.validateEncoded(value as? String ?: throw InvalidConfigException())
                    ?: throw InvalidConfigException()
            CatDenSettings.DISPLAY_MODE -> CatDenSettings.displayMode(value as? String ?: throw InvalidConfigException())
            CatDenSettings.FIXED_WIDTH, IslandWidthPreferences.KEEP_WIDTH_KEY -> (value as? Number)?.toLong()
                ?.let { IslandWidthPreferences.clamp(it).toLong() } ?: throw InvalidConfigException()
            PREF_UI_GLASS_TRANSPARENCY, PREF_CARD_GLASS_TRANSPARENCY,
            PREF_NAVIGATION_BAR_GLASS_TRANSPARENCY -> (value as? Number)?.toLong()
                ?.coerceIn(0, MAX_UI_GLASS_TRANSPARENCY) ?: throw InvalidConfigException()
            PREF_UI_GLASS_BLUR_RADIUS, PREF_CARD_GLASS_BLUR_RADIUS,
            PREF_NAVIGATION_BAR_GLASS_BLUR_RADIUS -> (value as? Number)?.toLong()
                ?.coerceIn(0, MAX_UI_GLASS_BLUR_RADIUS) ?: throw InvalidConfigException()
            PREF_WALLPAPER_BLUR_RADIUS -> (value as? Number)?.toLong()
                ?.coerceIn(0, MAX_WALLPAPER_BLUR_RADIUS) ?: throw InvalidConfigException()
            PREF_WALLPAPER_BRIGHTNESS -> (value as? Number)?.toLong()
                ?.coerceIn(0, MAX_WALLPAPER_BRIGHTNESS) ?: throw InvalidConfigException()
            PREF_WALLPAPER_DARK_BRIGHTNESS -> (value as? Number)?.toLong()
                ?.coerceIn(0, MAX_WALLPAPER_DARK_BRIGHTNESS) ?: throw InvalidConfigException()
            PREF_NAVIGATION_BAR_STYLE -> NavigationBarStyle.entries
                .firstOrNull { it.storedValue == value }?.storedValue ?: throw InvalidConfigException()
            SoftGlassSceneBrightnessConfig.BRIGHTNESS_KEY -> SoftGlassSceneBrightnessConfig.brightness(
                (value as? Number)?.toLong() ?: throw InvalidConfigException(),
            )
            StatusBarScrollToTopMode.KEY -> StatusBarScrollToTopMode.fromStoredValue(
                value as? String ?: throw InvalidConfigException(),
            ).storedValue
            SystemUiEffectLevel.KEY -> SystemUiEffectLevel.fromStoredValue(
                (value as? Number)?.toLong() ?: throw InvalidConfigException(),
            ).toLong()
            IslandBehaviorConfig.STYLE_KEY -> IslandBehaviorConfig.style(
                value as? String ?: throw InvalidConfigException(),
            )
            IslandBehaviorConfig.COLOR_KEY -> IslandBehaviorConfig.color(
                value as? String ?: throw InvalidConfigException(),
            )
            IslandBehaviorConfig.INDICATOR_GAP_KEY -> IslandBehaviorConfig.indicatorGap(
                (value as? Number)?.toLong() ?: throw InvalidConfigException(),
            )
            IslandBehaviorConfig.INDICATOR_ANGLE_KEY -> IslandBehaviorConfig.indicatorAngle(
                (value as? Number)?.toLong() ?: throw InvalidConfigException(),
            )
            IslandBehaviorConfig.INDICATOR_WIDTH_KEY -> IslandBehaviorConfig.indicatorWidth(
                (value as? Number)?.toLong() ?: throw InvalidConfigException(),
            )
            else -> value
        }
    }

    fun cleanUninstalled(context: Context): Int {
        val prefs = prefs(context)
        migrateLegacyPrefs(prefs)
        val installed = context.packageManager.getInstalledApplications(0).mapTo(mutableSetOf()) { it.packageName }
        val entries = logicalEntries(prefs)
        val editor = prefs.edit()
        var count = 0
        entries.keys.filter { it.startsWith(appConfigPrefix) }.forEach { key ->
            if (key.removePrefix(appConfigPrefix) !in installed) {
                editor.remove(storageKey(key))
                count++
            }
        }
        val enabled = csv(entries[whitelistKey] as? String)
        val remaining = enabled.intersect(installed)
        if (remaining.size != enabled.size) {
            editor.putString(storageKey(whitelistKey), remaining.joinToString(","))
            count += enabled.size - remaining.size
        }
        if (!editor.commit()) throw IllegalStateException("SharedPreferences commit failed")
        return count
    }

    fun cleanDisabled(context: Context): Int {
        val prefs = prefs(context)
        migrateLegacyPrefs(prefs)
        val enabledPackages = csv(logicalEntries(prefs)[whitelistKey] as? String)
        val editor = prefs.edit()
        var count = 0
        logicalEntries(prefs).forEach { (key, value) ->
            if (!key.startsWith(appConfigPrefix) || value !is String) return@forEach
            val packageName = key.removePrefix(appConfigPrefix)
            val config = runCatching { JSONObject(value) }.getOrElse { JSONObject() }
            val toast = config.optJSONObject("toast")
            if (toast != null && !toast.optBoolean("forward", false)) {
                config.remove("toast")
                count++
            }
            if (packageName !in enabledPackages) {
                if (config.remove("notification") != null) count++
                if (config.remove("channels") != null) count++
            } else {
                val channels = config.optJSONObject("channels")
                val enabledChannels = channels?.optJSONArray("enabled")?.stringSet()
                val channelSettings = channels?.optJSONObject("settings")
                if (enabledChannels != null && channelSettings != null) {
                    channelSettings.keys().asSequence().toList().forEach { channelId ->
                        if (channelId !in enabledChannels) {
                            channelSettings.remove(channelId)
                            count++
                        }
                    }
                    if (channelSettings.length() == 0) channels.remove("settings")
                }
            }
            if (config.length() == 0) editor.remove(storageKey(key))
            else editor.putString(storageKey(key), config.toString())
        }
        if (!editor.commit()) throw IllegalStateException("SharedPreferences commit failed")
        return count
    }

    private fun migrateLegacyPrefs(prefs: SharedPreferences, force: Boolean = false): Int {
        val entries = logicalEntries(prefs)
        val current = (entries["pref_config_schema_version"] as? Number)?.toInt() ?: 1
        val migrateAllLegacyFields = force || current < schemaVersion
        // Previous v2 backups could still contain this key because the migration did not know it.
        val channelFields = if (migrateAllLegacyFields) ConfigStorageSchema.channelFields
            else ConfigStorageSchema.channelFields.filterKeys { it == "status_bar_icon" }
        val channelKeys = entries.keys.filter { key -> channelFields.values.any { key.startsWith(it.prefix) } }
        if (!migrateAllLegacyFields && channelKeys.isEmpty()) return 0

        val packages = csv(entries[whitelistKey] as? String).toMutableSet()
        entries.keys.forEach { key ->
            when {
                key.startsWith(appConfigPrefix) -> packages += key.removePrefix(appConfigPrefix)
                else -> legacyPackageName(key)?.takeIf(String::isNotEmpty)?.let(packages::add)
            }
        }
        val sortedPackages = packages.sortedByDescending(String::length)
        val sortedFields = channelFields.entries.sortedByDescending { it.value.prefix.length }
        val channelsByPackage = channelKeys.mapNotNull { key ->
            for ((name, field) in sortedFields) {
                if (!key.startsWith(field.prefix)) continue
                val rest = key.removePrefix(field.prefix)
                val pkg = sortedPackages.firstOrNull { rest.startsWith("${it}_") } ?: continue
                val channelId = rest.substring(pkg.length + 1).takeIf(String::isNotEmpty) ?: continue
                return@mapNotNull LegacyChannelValue(key, pkg, channelId, name, field)
            }
            null
        }.groupBy(LegacyChannelValue::packageName)

        val editor = prefs.edit()
        var count = 0
        packages.forEach { packageName ->
            val configKey = "$appConfigPrefix$packageName"
            val config = runCatching { JSONObject(entries[configKey] as? String ?: "{}") }.getOrElse { JSONObject() }
            if (migrateAllLegacyFields) {
                count += migrateSection(config, "toast", packageName, ConfigStorageSchema.toastFields, entries)
                count += migrateSection(config, "notification", packageName, ConfigStorageSchema.notificationFields, entries)
            }

            val channels = config.optJSONObject("channels") ?: JSONObject()
            if (migrateAllLegacyFields) {
                (entries["pref_channels_$packageName"] as? String)?.takeIf(String::isNotEmpty)?.let { raw ->
                    channels.put("enabled", JSONArray(csv(raw).toList()))
                    count++
                }
            }
            val channelSettings = channels.optJSONObject("settings") ?: JSONObject()
            channelsByPackage[packageName].orEmpty().forEach { entry ->
                val channel = channelSettings.optJSONObject(entry.channelId) ?: JSONObject()
                val value = entries[entry.key]
                if (value != entry.field.defaultValue && (migrateAllLegacyFields || !channel.has(entry.name))) {
                    channel.put(entry.name, exportValue(value))
                    channelSettings.put(entry.channelId, channel)
                    count++
                }
            }
            if (channelSettings.length() > 0) channels.put("settings", channelSettings)
            if (channels.length() > 0) config.put("channels", channels)
            if (config.length() > 0) editor.putString(storageKey(configKey), config.toString())
        }
        val migratedKeys = if (migrateAllLegacyFields) {
            entries.keys.filter(::isLegacyAppConfigKey)
        } else {
            channelsByPackage.values.flatten().map(LegacyChannelValue::key)
        }
        if (!migrateAllLegacyFields && migratedKeys.isEmpty()) return 0
        migratedKeys.forEach { editor.remove(storageKey(it)) }
        editor.putLong(storageKey("pref_config_schema_version"), schemaVersion.toLong())
        if (!editor.commit()) throw IllegalStateException("SharedPreferences commit failed")
        return count
    }

    private data class LegacyChannelValue(
        val key: String,
        val packageName: String,
        val channelId: String,
        val name: String,
        val field: ConfigStorageSchema.LegacyField,
    )

    private fun migrateSection(
        config: JSONObject,
        sectionName: String,
        packageName: String,
        fields: Map<String, ConfigStorageSchema.LegacyField>,
        entries: Map<String, Any?>,
    ): Int {
        val section = config.optJSONObject(sectionName) ?: JSONObject()
        var count = 0
        fields.forEach { (name, field) ->
            val value = entries["${field.prefix}$packageName"] ?: return@forEach
            if (value != field.defaultValue) {
                section.put(name, exportValue(value))
                count++
            } else {
                section.remove(name)
            }
        }
        if (section.length() == 0) config.remove(sectionName) else config.put(sectionName, section)
        return count
    }

    private fun logicalEntries(prefs: SharedPreferences): Map<String, Any?> = prefs.all
        .filterKeys { it.startsWith(legacyStoragePrefix) }
        .mapKeys { it.key.removePrefix(legacyStoragePrefix) }

    private fun exportValue(value: Any?): Any = if (value is String && value.startsWith(ConfigStorageSchema.DOUBLE_PREFIX)) {
        ConfigStorageSchema.decodeDouble(value) ?: value
    } else {
        value ?: JSONObject.NULL
    }

    private fun validPackageConfig(key: String, value: Any?): Boolean {
        if (!key.startsWith(appConfigPrefix)) return true
        val packageName = key.removePrefix(appConfigPrefix)
        return packageName.matches(Regex("^[A-Za-z0-9._]+$")) && value is String &&
            runCatching { JSONObject(value) }.isSuccess
    }

    private fun legacyPackageName(key: String): String? {
        (ConfigStorageSchema.toastFields.values + ConfigStorageSchema.notificationFields.values).firstOrNull { key.startsWith(it.prefix) }?.let {
            return key.removePrefix(it.prefix)
        }
        return key.takeIf { it.startsWith("pref_channels_") }?.removePrefix("pref_channels_")
    }

    private fun isImportedAppConfigKey(key: String): Boolean =
        key.startsWith(appConfigPrefix) || isLegacyAppConfigKey(key)

    private fun isLegacyAppConfigKey(key: String): Boolean =
        legacyPackageName(key) != null || ConfigStorageSchema.channelFields.values.any { key.startsWith(it.prefix) }

    private fun storageKey(key: String) = legacyStoragePrefix + key
    private fun prefs(context: Context) = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private fun csv(value: String?): Set<String> = value.orEmpty().split(',').filter(String::isNotEmpty).toSet()
    private fun JSONArray.stringSet(): Set<String> = buildSet {
        for (index in 0 until length()) optString(index).takeIf(String::isNotEmpty)?.let(::add)
    }
}

internal class InvalidConfigException : IllegalArgumentException()

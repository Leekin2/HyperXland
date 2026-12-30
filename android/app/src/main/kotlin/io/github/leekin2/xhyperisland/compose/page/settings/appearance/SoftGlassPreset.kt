package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import android.content.Context
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.IslandMaterialConfig
import io.github.leekin2.xhyperisland.compose.data.IslandMaterialType
import io.github.leekin2.xhyperisland.compose.data.PresetStore
import io.github.leekin2.xhyperisland.compose.data.findConfigSection
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.ExpandedCollapsePreferences as AnimKeys
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import org.json.JSONObject

/**
 * Starter "Soft glass (iOS style)" appearance preset.
 *
 * Dimensions always come from [LOOK_VALUES] (`ios`); this object loads only the validated
 * background, text color, icon color, and animation entries from `res/raw/soft_glass_preset.json`
 * and adapts them to devices that do not support HyperOS 4 soft glass or live blur.
 */
internal object SoftGlassPreset {
    val ALLOWED_SECTIONS: Set<String> = setOf(
        "appearance_background",
        "appearance_text",
        "appearance_icon",
        "appearance_animation",
    )

    private val DIMENSION_KEYS: Set<String> = LOOK_VALUES.mapTo(HashSet()) { it.key }

    /** Keys owned by the preset alongside their clean-install default values. */
    val PRESET_DEFAULTS: Map<String, Any> = linkedMapOf(
        KEY_MATERIAL_BIG to "",
        KEY_GLASS_HDR to false,
        KEY_TEXT_COLOR to "default",
        KEY_FOCUS_TEXT_COLOR to "default",
        KEY_ICON_COLOR to "default",
        AnimKeys.TYPE to "system",
        AnimKeys.GESTURE_FOLLOW to false,
        AnimKeys.PARABOLIC to false,
        AnimKeys.THROW_STRENGTH to "balanced",
        AnimKeys.OVERSHOOT_DAMPING to AnimKeys.DEFAULT_OVERSHOOT_DAMPING,
        AnimKeys.CURVE to "balanced",
        AnimKeys.PRESS_TILT to false,
        AnimKeys.ENABLED to false,
    )

    /** Extra material/blur/glass keys cleared when returning to Sade or switching to plain iOS. */
    val CLEAR_ON_RESET_KEYS: List<String> = listOf(
        KEY_MATERIAL_BIG,
        KEY_MATERIAL_SMALL,
        KEY_MATERIAL_EXPAND,
        KEY_MATERIAL_SMALL_FOLLOW,
        KEY_MATERIAL_EXPAND_FOLLOW,
        KEY_BLUR_SMALL,
        KEY_BLUR_BIG,
        KEY_BLUR_EXPAND,
        "pref_island_blur_small_radius",
        "pref_island_blur_big_radius",
        "pref_island_blur_expand_radius",
        "pref_island_blur_small_color",
        "pref_island_blur_big_color",
        "pref_island_blur_expand_color",
        KEY_GLASS_SMALL,
        KEY_GLASS_BIG,
        KEY_GLASS_EXPAND,
        KEY_LIQUID_SMALL,
        KEY_LIQUID_BIG,
        KEY_LIQUID_EXPAND,
        KEY_GLASS_HDR,
    )

    internal val BACKGROUND_IMAGE_KEYS: List<String> = listOf(
        KEY_BG_SMALL,
        KEY_BG_BIG,
        KEY_BG_EXPAND,
    )

    /**
     * Every preference key that [applyValues] or [clearPreset] can ever write or remove, mapped to
     * its storage type sample so "My look" snapshots can preserve exact presence/absence and types.
     */
    internal val ALL_TOUCHED_KEY_DEFAULTS: Map<String, Any> = linkedMapOf<String, Any>().apply {
        putAll(PRESET_DEFAULTS)
        put(KEY_MATERIAL_SMALL, "")
        put(KEY_MATERIAL_EXPAND, "")
        put(KEY_MATERIAL_SMALL_FOLLOW, true)
        put(KEY_MATERIAL_EXPAND_FOLLOW, true)
        put(KEY_BLUR_SMALL, false)
        put(KEY_BLUR_BIG, false)
        put(KEY_BLUR_EXPAND, false)
        put("pref_island_blur_small_radius", 0L)
        put("pref_island_blur_big_radius", 0L)
        put("pref_island_blur_expand_radius", 0L)
        put("pref_island_blur_small_color", "")
        put("pref_island_blur_big_color", "")
        put("pref_island_blur_expand_color", "")
        put(KEY_GLASS_SMALL, false)
        put(KEY_GLASS_BIG, false)
        put(KEY_GLASS_EXPAND, false)
        put(KEY_LIQUID_SMALL, false)
        put(KEY_LIQUID_BIG, false)
        put(KEY_LIQUID_EXPAND, false)
        BACKGROUND_IMAGE_KEYS.forEach { put(it, "") }
    }

    private val LIVELY_ONLY_KEYS: Set<String> = setOf(
        AnimKeys.TYPE,
        AnimKeys.GESTURE_FOLLOW,
        AnimKeys.PARABOLIC,
        AnimKeys.THROW_STRENGTH,
        AnimKeys.OVERSHOOT_DAMPING,
        AnimKeys.CURVE,
        AnimKeys.PRESS_TILT,
    )

    @Volatile
    private var cachedRawJson: String? = null

    @Volatile
    private var cachedEffectiveValues: Map<String, Any>? = null

    fun rawJson(context: Context): String {
        cachedRawJson?.let { return it }
        val loaded = context.resources.openRawResource(R.raw.soft_glass_preset)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        cachedRawJson = loaded
        return loaded
    }

    /**
     * Parses [rawJson] through [PresetStore.validateSectionValues], drops keys matching defaults,
     * drops dimension keys (which come from [LOOK_VALUES]), and ignores any metadata such as author.
     */
    fun parseAndValidate(rawJson: String): Map<String, Any> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyMap()
        val result = LinkedHashMap<String, Any>()
        ALLOWED_SECTIONS.forEach { sectionId ->
            val section = findConfigSection(sectionId) ?: return@forEach
            val sectionJson = root.optJSONObject(sectionId) ?: return@forEach
            val validated = PresetStore.validateSectionValues(section, sectionJson)
            validated.values.forEach { (key, value) ->
                if (key in DIMENSION_KEYS) return@forEach
                if (key !in PRESET_DEFAULTS) return@forEach
                if (matchesDefault(key, value)) return@forEach
                result[key] = normalizeValue(key, value)
            }
        }
        return result
    }

    /**
     * Adapts validated preset values to the current device's OS capabilities so the island remains
     * readable on HyperOS 3 and on devices without blur/soft glass support.
     */
    fun effectiveValues(
        validated: Map<String, Any>,
        softGlassSupported: Boolean = isSoftGlassSupported(),
        blurSupported: Boolean = HyperOsVersionUtil.isBlurSupported(),
        modernRuntime: Boolean = HyperOsVersionUtil.hasModernIslandRuntime(),
    ): Map<String, Any> {
        val adapted = LinkedHashMap<String, Any>()
        validated.forEach { (key, value) ->
            if (!modernRuntime && key in LIVELY_ONLY_KEYS) return@forEach
            adapted[key] = value
        }
        if (!softGlassSupported) {
            adapted.remove(KEY_GLASS_HDR)
            if (blurSupported) {
                val fallbackMaterial = IslandMaterialConfig(
                    type = IslandMaterialType.Gaussian,
                    blur = 35,
                    blendColor = "#FFFFFF",
                    blendOpacity = 18,
                ).toJson().toString()
                adapted[KEY_MATERIAL_BIG] = fallbackMaterial
            } else {
                // Without blur the island stays stock black; drop follow_status_bar text/icon tint so
                // dark text is never drawn onto a black island on light pages.
                adapted.remove(KEY_MATERIAL_BIG)
                adapted.remove(KEY_TEXT_COLOR)
                adapted.remove(KEY_FOCUS_TEXT_COLOR)
                adapted.remove(KEY_ICON_COLOR)
            }
        }
        return adapted
    }

    fun effectiveValues(context: Context): Map<String, Any> {
        cachedEffectiveValues?.let { return it }
        val computed = effectiveValues(parseAndValidate(rawJson(context)))
        cachedEffectiveValues = computed
        return computed
    }

    fun readCurrent(prefs: FlutterPrefsRepository): Map<String, Any> {
        val current = LinkedHashMap<String, Any>()
        PRESET_DEFAULTS.forEach { (key, default) ->
            current[key] = when (default) {
                is Boolean -> prefs.getBoolean(key, default)
                is Long -> prefs.getLong(key, default)
                is Double -> prefs.getDouble(key, default)
                else -> prefs.getString(key, default.toString())
            }
        }
        return current
    }

    fun isStandard(current: Map<String, Any>, prefs: FlutterPrefsRepository? = null): Boolean {
        val defaultsMatch = PRESET_DEFAULTS.all { (key, default) ->
            samePresetValue(key, current[key], default)
        }
        if (!defaultsMatch) return false
        if (prefs != null) {
            if (prefs.getBoolean(KEY_BLUR_BIG, false) ||
                prefs.getBoolean(KEY_BLUR_SMALL, false) ||
                prefs.getBoolean(KEY_BLUR_EXPAND, false) ||
                prefs.getBoolean(KEY_GLASS_SMALL, false) ||
                prefs.getBoolean(KEY_GLASS_BIG, false) ||
                prefs.getBoolean(KEY_GLASS_EXPAND, false) ||
                prefs.getBoolean(KEY_LIQUID_SMALL, false) ||
                prefs.getBoolean(KEY_LIQUID_BIG, false) ||
                prefs.getBoolean(KEY_LIQUID_EXPAND, false)
            ) return false
            if (!prefs.getBoolean(KEY_MATERIAL_SMALL_FOLLOW, true) &&
                usesCustomMaterial(prefs.getString(KEY_MATERIAL_SMALL))
            ) return false
            if (!prefs.getBoolean(KEY_MATERIAL_EXPAND_FOLLOW, true) &&
                usesCustomMaterial(prefs.getString(KEY_MATERIAL_EXPAND))
            ) return false
            if (BACKGROUND_IMAGE_KEYS.any { prefs.getString(it).isNotBlank() }) return false
        }
        return true
    }

    fun matchesTarget(current: Map<String, Any>, target: Map<String, Any>): Boolean {
        if (target.isEmpty()) return false
        return PRESET_DEFAULTS.all { (key, default) ->
            val expected = target[key] ?: default
            samePresetValue(key, current[key], expected)
        }
    }

    fun applyValues(prefs: FlutterPrefsRepository, target: Map<String, Any>) {
        // Clear custom background images that conflict with custom material.
        if (target.containsKey(KEY_MATERIAL_BIG)) {
            BACKGROUND_IMAGE_KEYS.forEach(prefs::remove)
        }
        // Always follow big material for small and expand so stale configs do not linger.
        prefs.remove(KEY_MATERIAL_SMALL)
        prefs.remove(KEY_MATERIAL_EXPAND)
        prefs.remove(KEY_MATERIAL_SMALL_FOLLOW)
        prefs.remove(KEY_MATERIAL_EXPAND_FOLLOW)

        PRESET_DEFAULTS.forEach { (key, default) ->
            val wanted = target[key] ?: default
            writePrefValue(prefs, key, wanted, default)
        }

        // Sync legacy blur/glass/refraction keys with the effective material type.
        val rawMaterial = target[KEY_MATERIAL_BIG] as? String
        if (!rawMaterial.isNullOrBlank()) {
            val material = IslandMaterialConfig.decode(rawMaterial)
            val moduleBlur = material.type in setOf(
                IslandMaterialType.Gaussian,
                IslandMaterialType.HighlightGlass,
                IslandMaterialType.LiquidGlass,
            )
            listOf("big", "small", "expand").forEach { state ->
                prefs.putBoolean("pref_island_blur_${state}_enabled", moduleBlur)
                prefs.putLong("pref_island_blur_${state}_radius", material.blur.toLong())
                prefs.putString("pref_island_blur_${state}_color", material.blendColor)
                prefs.putBoolean(
                    "pref_island_glass_${state}_enabled",
                    material.type == IslandMaterialType.HighlightGlass ||
                        material.type == IslandMaterialType.LiquidGlass,
                )
                prefs.putBoolean(
                    "pref_island_refraction_${state}_enabled",
                    material.type == IslandMaterialType.LiquidGlass,
                )
            }
        } else {
            CLEAR_ON_RESET_KEYS.forEach(prefs::remove)
        }
    }

    fun clearPreset(prefs: FlutterPrefsRepository) {
        CLEAR_ON_RESET_KEYS.forEach(prefs::remove)
        PRESET_DEFAULTS.keys.forEach(prefs::remove)
    }

    internal fun writePrefValue(prefs: FlutterPrefsRepository, key: String, value: Any, default: Any) {
        if (samePresetValue(key, value, default)) {
            prefs.remove(key)
            return
        }
        when (default) {
            is Boolean -> prefs.putBoolean(key, value as? Boolean ?: default)
            is Long -> prefs.putLong(key, (value as? Number)?.toLong() ?: default)
            is Double -> prefs.putDouble(key, (value as? Number)?.toDouble() ?: default)
            else -> prefs.putString(key, value.toString())
        }
    }

    private fun matchesDefault(key: String, value: Any): Boolean {
        val default = PRESET_DEFAULTS[key] ?: return false
        return samePresetValue(key, value, default)
    }

    private fun normalizeValue(key: String, value: Any): Any {
        val default = PRESET_DEFAULTS[key] ?: return value
        return when (default) {
            is Long -> (value as? Number)?.toLong() ?: default
            is Double -> (value as? Number)?.toDouble() ?: default
            is Boolean -> value as? Boolean ?: default
            else -> value.toString()
        }
    }

    internal fun samePresetValue(key: String, actual: Any?, expected: Any): Boolean {
        if (actual == null) return false
        if (key == KEY_MATERIAL_BIG) {
            val a = actual.toString().trim()
            val b = expected.toString().trim()
            if (a == b) return true
            if (a.isEmpty() && b.isEmpty()) return true
            if (a.isEmpty() || b.isEmpty()) {
                val nonEmpty = a.ifEmpty { b }
                return IslandMaterialConfig.decode(nonEmpty).type == IslandMaterialType.Default
            }
            return IslandMaterialConfig.decode(a) == IslandMaterialConfig.decode(b)
        }
        return when {
            actual is Number && expected is Number ->
                if (ConfigStorageSchema.isDouble(key, expected)) actual.toDouble() == expected.toDouble()
                else actual.toLong() == expected.toLong()
            else -> actual == expected
        }
    }
}

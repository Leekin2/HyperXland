package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import android.content.Context
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import io.github.leekin2.xhyperisland.data.IslandCornerPreferences
import org.json.JSONObject

/**
 * A ready look is nothing but values for the ordinary appearance settings: each of them can still be changed
 * by hand, and what the user had set before is kept so that it can be chosen again.
 */
internal enum class IslandLook { HYPEROS, IOS, SOFT_GLASS, OWN }

internal class LookValue(val key: String, val standard: Any, val ios: Any)

internal val LOOK_VALUES: List<LookValue> = listOf(
    LookValue(KEY_ISLAND_HEIGHT, 0.0, 37.0),
    LookValue(KEY_BIG_MAX_WIDTH, 0L, 185L),
    LookValue(KEY_BIG_MIN_WIDTH, 0L, 135L),
    LookValue(KEY_SMALL_WIDTH, 34L, 45L),
    LookValue(KEY_SMALL_OFFSET, 0L, 3L),
    LookValue(IslandCornerPreferences.ISLAND, IslandCornerPreferences.SYSTEM, 50L),
    LookValue(IslandCornerPreferences.EXPAND, IslandCornerPreferences.SYSTEM, 34L),
    LookValue(KEY_TEXT_AREA_HEIGHT, 0L, 40L),
    LookValue(KEY_ROUND_ICON, FeatureDefaults.ROUND_ICON, true),
    LookValue(KEY_ROUND_RADIUS, 40L, 40L),
    LookValue(KEY_ICON_PADDING, 8.0, 10.0),
)

internal const val KEY_OWN_LOOK = "pref_look_own_values"
private const val KEY_SNAPSHOT_VERSION = "_v"
private const val SNAPSHOT_VERSION_EXACT = 2

/**
 * Every preference key touched by any ready look (`HYPEROS`, `IOS`, `SOFT_GLASS`), mapped to a
 * typed sample value. Used both for watching changes and for lossless "My look" snapshots.
 */
internal val OWN_LOOK_KEY_TYPES: Map<String, Any> = linkedMapOf<String, Any>().apply {
    LOOK_VALUES.forEach { put(it.key, it.standard) }
    putAll(SoftGlassPreset.ALL_TOUCHED_KEY_DEFAULTS)
}

internal val ALL_LOOK_WATCHED_KEYS: Set<String> = OWN_LOOK_KEY_TYPES.keys

/**
 * Decoded "My look" snapshot.
 *
 * When [exactSnapshot] is non-null (v2 snapshots), every managed key is recorded as either its
 * exact stored value or `null` (meaning the preference was absent and must be removed on restore).
 * Legacy v1 snapshots (written by 1.0) have `exactSnapshot == null` and continue to restore via
 * [dimensions] + [preset].
 */
internal data class SavedOwnLook(
    val dimensions: List<Any>,
    val preset: Map<String, Any>,
    val exactSnapshot: Map<String, Any?>? = null,
)

/** [values] are in the order of [LOOK_VALUES]. */
internal fun lookOf(values: List<Any>): IslandLook = when (values) {
    LOOK_VALUES.map { it.standard } -> IslandLook.HYPEROS
    LOOK_VALUES.map { it.ios } -> IslandLook.IOS
    else -> IslandLook.OWN
}

internal fun lookOf(
    dimensions: List<Any>,
    presetValues: Map<String, Any>,
    softGlassTarget: Map<String, Any>,
    prefs: FlutterPrefsRepository? = null,
): IslandLook {
    val isStandardDims = dimensions == LOOK_VALUES.map { it.standard }
    val isIosDims = dimensions == LOOK_VALUES.map { it.ios }
    if (isIosDims &&
        SoftGlassPreset.matchesTarget(presetValues, softGlassTarget) &&
        hasNoExtraOverridesForSoftGlass(prefs)
    ) {
        return IslandLook.SOFT_GLASS
    }
    if (SoftGlassPreset.isStandard(presetValues, prefs)) {
        if (isStandardDims) return IslandLook.HYPEROS
        if (isIosDims) return IslandLook.IOS
    }
    return IslandLook.OWN
}

private fun hasNoExtraOverridesForSoftGlass(prefs: FlutterPrefsRepository?): Boolean {
    if (prefs == null) return true
    if (SoftGlassPreset.BACKGROUND_IMAGE_KEYS.any { prefs.getString(it).isNotBlank() }) return false
    if (!prefs.getBoolean(KEY_MATERIAL_SMALL_FOLLOW, true) ||
        !prefs.getBoolean(KEY_MATERIAL_EXPAND_FOLLOW, true)
    ) return false
    return true
}

internal fun encodeLook(values: List<Any>, presetValues: Map<String, Any> = emptyMap()): String {
    val map = LinkedHashMap<String, Any>()
    LOOK_VALUES.zip(values).forEach { (item, value) -> map[item.key] = value }
    presetValues.forEach { (key, value) ->
        if (key in SoftGlassPreset.PRESET_DEFAULTS) map[key] = value
    }
    return JSONObject(map).toString()
}

internal fun encodeExactOwnLook(snapshot: Map<String, Any?>): String {
    val obj = JSONObject()
    obj.put(KEY_SNAPSHOT_VERSION, SNAPSHOT_VERSION_EXACT)
    OWN_LOOK_KEY_TYPES.keys.forEach { key ->
        val value = snapshot[key]
        if (value == null) obj.put(key, JSONObject.NULL)
        else obj.put(key, value)
    }
    return obj.toString()
}

internal fun captureExactOwnLook(
    containsKey: (String) -> Boolean,
    readValue: (String, Any) -> Any,
): Map<String, Any?> {
    val snapshot = LinkedHashMap<String, Any?>(OWN_LOOK_KEY_TYPES.size)
    OWN_LOOK_KEY_TYPES.forEach { (key, sample) ->
        snapshot[key] = if (containsKey(key)) readValue(key, sample) else null
    }
    return snapshot
}

internal fun restoreExactOwnLook(
    snapshot: Map<String, Any?>,
    removeKey: (String) -> Unit,
    writeValue: (String, Any) -> Unit,
) {
    OWN_LOOK_KEY_TYPES.keys.forEach { key ->
        val value = snapshot[key]
        if (value == null) removeKey(key) else writeValue(key, value)
    }
}

internal fun decodeLook(json: String): List<Any>? = decodeOwnLook(json)?.dimensions

internal fun decodeOwnLook(json: String): SavedOwnLook? {
    val saved = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val isExact = saved.optInt(KEY_SNAPSHOT_VERSION, 1) >= SNAPSHOT_VERSION_EXACT
    val dimensions = LOOK_VALUES.map { value ->
        if (saved.isNull(value.key)) value.standard else readTypedJson(saved, value.key, value.standard)
    }
    val preset = LinkedHashMap<String, Any>()
    SoftGlassPreset.PRESET_DEFAULTS.forEach { (key, default) ->
        preset[key] = if (saved.isNull(key)) default else readTypedJson(saved, key, default)
    }
    val exactSnapshot = if (isExact) {
        val exact = LinkedHashMap<String, Any?>(OWN_LOOK_KEY_TYPES.size)
        OWN_LOOK_KEY_TYPES.forEach { (key, sample) ->
            exact[key] = if (!saved.has(key) || saved.isNull(key)) null else readTypedJson(saved, key, sample)
        }
        exact
    } else {
        null
    }
    return SavedOwnLook(dimensions = dimensions, preset = preset, exactSnapshot = exactSnapshot)
}

private fun readTypedJson(obj: JSONObject, key: String, sample: Any): Any = when (sample) {
    is Double -> obj.optDouble(key, sample)
    is Long -> obj.optLong(key, sample)
    is Boolean -> obj.optBoolean(key, sample)
    else -> obj.optString(key, sample.toString())
}

private fun FlutterPrefsRepository.readTypedPref(key: String, sample: Any): Any = when (sample) {
    is Double -> getDouble(key, sample)
    is Long -> getLong(key, sample)
    is Boolean -> getBoolean(key, sample)
    else -> getString(key, sample.toString())
}

private fun FlutterPrefsRepository.writeTypedPref(key: String, value: Any) {
    when (val sample = OWN_LOOK_KEY_TYPES[key]) {
        is Double -> putDouble(key, (value as? Number)?.toDouble() ?: sample)
        is Long -> putLong(key, (value as? Number)?.toLong() ?: sample)
        is Boolean -> putBoolean(key, value as? Boolean ?: sample)
        else -> putString(key, value.toString())
    }
}

private fun FlutterPrefsRepository.lookValues(): List<Any> = LOOK_VALUES.map { value ->
    readTypedPref(value.key, value.standard)
}

internal fun FlutterPrefsRepository.look(context: Context): IslandLook {
    val target = SoftGlassPreset.effectiveValues(context)
    return lookOf(
        dimensions = lookValues(),
        presetValues = SoftGlassPreset.readCurrent(this),
        softGlassTarget = target,
        prefs = this,
    )
}

internal fun FlutterPrefsRepository.hasOwnLook(): Boolean = decodeOwnLook(getString(KEY_OWN_LOOK)) != null

internal fun FlutterPrefsRepository.chooseLook(context: Context, next: IslandLook) {
    val nowDims = lookValues()
    val nowPreset = SoftGlassPreset.readCurrent(this)
    val softGlassTarget = SoftGlassPreset.effectiveValues(context)
    val currentLook = lookOf(nowDims, nowPreset, softGlassTarget, this)
    if (next == currentLook) return
    val savedOwn = if (next == IslandLook.OWN) decodeOwnLook(getString(KEY_OWN_LOOK)) ?: return else null
    if (currentLook == IslandLook.OWN) {
        val exact = captureExactOwnLook(
            containsKey = ::contains,
            readValue = ::readTypedPref,
        )
        putString(KEY_OWN_LOOK, encodeExactOwnLook(exact))
    }
    if (next == IslandLook.OWN && savedOwn!!.exactSnapshot != null) {
        restoreExactOwnLook(
            snapshot = savedOwn.exactSnapshot,
            removeKey = ::remove,
            writeValue = ::writeTypedPref,
        )
        return
    }
    val wantedDims = when (next) {
        IslandLook.HYPEROS -> LOOK_VALUES.map { it.standard }
        IslandLook.IOS, IslandLook.SOFT_GLASS -> LOOK_VALUES.map { it.ios }
        IslandLook.OWN -> savedOwn!!.dimensions
    }
    LOOK_VALUES.zip(wantedDims) { value, target ->
        when {
            target == value.standard -> remove(value.key)
            target is Double -> putDouble(value.key, target)
            target is Long -> putLong(value.key, target)
            target is Boolean -> putBoolean(value.key, target)
            else -> putString(value.key, target.toString())
        }
    }
    when (next) {
        IslandLook.HYPEROS, IslandLook.IOS -> SoftGlassPreset.clearPreset(this)
        IslandLook.SOFT_GLASS -> SoftGlassPreset.applyValues(this, softGlassTarget)
        IslandLook.OWN -> SoftGlassPreset.applyValues(this, savedOwn!!.preset)
    }
}

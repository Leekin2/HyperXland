package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import io.github.leekin2.xhyperisland.data.IslandCornerPreferences
import org.json.JSONObject

/**
 * A ready look is nothing but values for the ordinary appearance settings: each of them can still be changed
 * by hand, and what the user had set before is kept so that it can be chosen again.
 */
internal enum class IslandLook { HYPEROS, IOS, OWN }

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

/** [values] are in the order of [LOOK_VALUES]. */
internal fun lookOf(values: List<Any>): IslandLook = when (values) {
    LOOK_VALUES.map { it.standard } -> IslandLook.HYPEROS
    LOOK_VALUES.map { it.ios } -> IslandLook.IOS
    else -> IslandLook.OWN
}

internal fun encodeLook(values: List<Any>): String =
    JSONObject(LOOK_VALUES.map { it.key }.zip(values).toMap()).toString()

internal fun decodeLook(json: String): List<Any>? {
    val saved = runCatching { JSONObject(json) }.getOrNull() ?: return null
    return LOOK_VALUES.map { value ->
        when (value.standard) {
            is Double -> saved.optDouble(value.key, value.standard)
            is Long -> saved.optLong(value.key, value.standard)
            is Boolean -> saved.optBoolean(value.key, value.standard)
            else -> saved.optString(value.key, value.standard.toString())
        }
    }
}

private fun FlutterPrefsRepository.lookValues(): List<Any> = LOOK_VALUES.map { value ->
    when (value.standard) {
        is Double -> getDouble(value.key, value.standard)
        is Long -> getLong(value.key, value.standard)
        is Boolean -> getBoolean(value.key, value.standard)
        else -> getString(value.key, value.standard.toString())
    }
}

internal fun FlutterPrefsRepository.look(): IslandLook = lookOf(lookValues())

internal fun FlutterPrefsRepository.hasOwnLook(): Boolean = decodeLook(getString(KEY_OWN_LOOK)) != null

internal fun FlutterPrefsRepository.chooseLook(next: IslandLook) {
    val now = lookValues()
    if (next == lookOf(now)) return
    val wanted = when (next) {
        IslandLook.HYPEROS -> LOOK_VALUES.map { it.standard }
        IslandLook.IOS -> LOOK_VALUES.map { it.ios }
        IslandLook.OWN -> decodeLook(getString(KEY_OWN_LOOK)) ?: return
    }
    if (lookOf(now) == IslandLook.OWN) putString(KEY_OWN_LOOK, encodeLook(now))
    LOOK_VALUES.zip(wanted) { value, target ->
        when {
            target == value.standard -> remove(value.key)
            target is Double -> putDouble(value.key, target)
            target is Long -> putLong(value.key, target)
            target is Boolean -> putBoolean(value.key, target)
            else -> putString(value.key, target.toString())
        }
    }
}

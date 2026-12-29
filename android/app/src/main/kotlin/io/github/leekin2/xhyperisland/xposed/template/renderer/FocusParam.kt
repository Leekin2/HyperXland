package io.github.leekin2.xhyperisland.xposed.renderer

import android.os.Bundle
import android.text.TextUtils
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val HEX_COLOR_PATTERN = Regex("^#?(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
private val FOCUS_PARAM_KEYS = arrayOf("miui.focus.param", "miui.focus.param.custom")
private val EXTRA_COLOR_KEYS = arrayOf(
    "hyperisland_focus_out_effect_color",
    "hyperisland_island_outer_glow_color",
)

/**
 * Returns a trimmed `#RRGGBB` or `#AARRGGBB` color string (adding `#` when omitted), or `null`
 * if the value is not a valid hex color.
 */
internal fun islandColor(raw: String?): String? {
    val trimmed = raw?.trim() ?: return null
    if (!HEX_COLOR_PATTERN.matches(trimmed)) return null
    return if (trimmed.startsWith('#')) trimmed else "#$trimmed"
}

internal fun islandProgress(value: Int): Int = value.coerceIn(0, 100)

private val CARD_TEXT_KEYS = setOf("title", "content", "subTitle", "subContent")
private const val LEFT_TO_RIGHT = '\u200E'
private const val RIGHT_TO_LEFT = '\u200F'
private const val ISOLATE = '\u2068'
private const val END_ISOLATE = '\u2069'

/**
 * HyperOS aligns every card line by its own script, so an Arabic name on a Turkish phone would sit
 * on the opposite side of its message. The marks keep each line on the phone's side and leave the
 * order inside the line as it is.
 */
internal fun alignWithPhone(text: String, phoneIsRtl: Boolean): String =
    text.split('\n').joinToString("\n") { line ->
        val lineIsRtl = isRtl(line)
        if (lineIsRtl == null || lineIsRtl == phoneIsRtl) {
            line
        } else {
            val side = if (phoneIsRtl) RIGHT_TO_LEFT else LEFT_TO_RIGHT
            "$side$ISOLATE$line$END_ISOLATE"
        }
    }

/** Direction of the first letter, or `null` when the text has none. */
private fun isRtl(text: String): Boolean? {
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        when (Character.getDirectionality(codePoint)) {
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        }
        index += Character.charCount(codePoint)
    }
    return null
}

/**
 * Final sanitization pass before focus notification extras reach the System UI plugin.
 */
internal fun Bundle.cleanFocusParams() {
    val phoneIsRtl =
        TextUtils.getLayoutDirectionFromLocale(Locale.getDefault()) == View.LAYOUT_DIRECTION_RTL
    for (key in FOCUS_PARAM_KEYS) {
        val raw = getString(key) ?: continue
        val cleaned = runCatching {
            JSONObject(raw).also { cleanJsonObject(it, phoneIsRtl) }.toString()
        }.getOrNull() ?: continue
        putString(key, cleaned)
    }
    for (key in EXTRA_COLOR_KEYS) {
        if (!containsKey(key)) continue
        val valid = islandColor(getString(key))
        if (valid == null) remove(key) else putString(key, valid)
    }
}

/** [cardIsRtl] is `null` inside the island, where HyperOS places the text without looking at its script. */
private fun cleanJsonObject(obj: JSONObject, cardIsRtl: Boolean?) {
    val keys = obj.keys().asSequence().toList()
    for (key in keys) {
        val value = obj.opt(key) ?: continue
        if (key == "progress") {
            if (value is Number) {
                obj.put(key, islandProgress(value.toInt()))
            } else {
                obj.remove(key)
            }
            continue
        }
        when (value) {
            is JSONObject -> cleanJsonObject(value, cardIsRtl.takeIf { key != "param_island" })
            is JSONArray -> cleanJsonArray(value, cardIsRtl)
            is String -> {
                if (key.contains("color", ignoreCase = true)) {
                    val valid = islandColor(value)
                    if (valid == null) obj.remove(key) else obj.put(key, valid)
                } else if (cardIsRtl != null && key in CARD_TEXT_KEYS) {
                    obj.put(key, alignWithPhone(value, cardIsRtl))
                }
            }
        }
    }
    if (obj.opt("isShowNotification") == false) {
        obj.put("filterWhenNoPermission", true)
    }
}

private fun cleanJsonArray(array: JSONArray, cardIsRtl: Boolean?) {
    for (i in 0 until array.length()) {
        when (val item = array.opt(i)) {
            is JSONObject -> cleanJsonObject(item, cardIsRtl)
            is JSONArray -> cleanJsonArray(item, cardIsRtl)
        }
    }
}

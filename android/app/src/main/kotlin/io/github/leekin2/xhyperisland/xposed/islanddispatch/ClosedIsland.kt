package io.github.leekin2.xhyperisland.xposed.islanddispatch

import org.json.JSONObject

/** HyperOS' own mark for a card that goes into the panel without an island on screen. */
internal object ClosedIsland {
    private const val MARK = "dismissIsland"

    /** [island] is the island part alone, as HyperOS hands it on to the island window. */
    fun isMarked(island: String?): Boolean = read(island) { it.optBoolean(MARK) }

    /** [focusParam] is the whole description a notification carries ("miui.focus.param"). */
    fun isMarkedIn(focusParam: String?): Boolean = read(focusParam) {
        it.optJSONObject("param_v2")?.optJSONObject("param_island")?.optBoolean(MARK) == true
    }

    private fun read(json: String?, marked: (JSONObject) -> Boolean): Boolean =
        json != null && MARK in json && runCatching { marked(JSONObject(json)) }.getOrDefault(false)
}

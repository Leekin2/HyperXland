package io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpandedTimeJsonTest {

    @Test
    fun injectExpandedTimeWritesParamIslandExpandedTimeWithoutTouchingOtherFields() {
        val raw = """{"param_v2":{"updatable":false,"param_island":{"islandTimeout":3600,"bigIslandArea":{"imageTextInfoLeft":{"type":1}}}}}"""
        val out = injectExpandedTime(raw, 5)
        val island = JSONObject(out).getJSONObject("param_v2").getJSONObject("param_island")
        assertEquals(3600, island.getInt("islandTimeout"))
        assertEquals(5, island.getInt("expandedTime"))
        assertEquals(false, JSONObject(out).getJSONObject("param_v2").getBoolean("updatable"))
    }
}

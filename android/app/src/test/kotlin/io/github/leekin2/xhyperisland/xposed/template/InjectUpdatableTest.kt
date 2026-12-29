package io.github.leekin2.xhyperisland.xposed.template

import io.github.leekin2.xhyperisland.xposed.renderer.injectTakesFront
import io.github.leekin2.xhyperisland.xposed.renderer.injectUpdatable
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InjectUpdatableTest {

    @Test
    fun overridesTheLibraryDefaultInsideParamV2() {
        val result = JSONObject(injectUpdatable("""{"param_v2":{"updatable":true,"ticker":"a"}}""", false))
        val param = result.getJSONObject("param_v2")
        assertFalse(param.getBoolean("updatable"))
        assertEquals("a", param.getString("ticker"))
        assertFalse(result.has("updatable"))
    }

    @Test
    fun writesToTheRootOfACustomParam() {
        assertFalse(JSONObject(injectUpdatable("""{"updatable":true}""", false)).getBoolean("updatable"))
        assertTrue(JSONObject(injectUpdatable("""{"ticker":"a"}""", true)).getBoolean("updatable"))
    }

    @Test
    fun newsTakesTheFrontOfTheIslands() {
        val result = JSONObject(injectTakesFront("""{"param_v2":{"param_island":{"islandTimeout":5,"islandOrder":false}}}"""))
        val island = result.getJSONObject("param_v2").getJSONObject("param_island")
        assertTrue(island.getBoolean("islandOrder"))
        assertEquals(5, island.getInt("islandTimeout"))
        // Without an island there is nothing to move.
        assertEquals("""{"param_v2":{}}""", injectTakesFront("""{"param_v2":{}}"""))
    }

    @Test
    fun leavesBrokenTextAlone() {
        assertEquals("not json", injectTakesFront("not json"))
        assertEquals("not json", injectUpdatable("not json", false))
    }
}

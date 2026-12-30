package io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallRendererJsonTest {

    private val baseJson = """
        {
          "param_v2": {
            "iconTextInfo": {
              "title": "Ayşe",
              "content": "Aramada"
            },
            "param_island": {
              "bigIslandArea": {
                "imageTextInfoLeft": {
                  "type": 1,
                  "picInfo": { "type": 1, "pic": "miui.focus.pic_key_notification_island_island" },
                  "textInfo": { "title": "Ayşe" }
                },
                "imageTextInfoRight": {
                  "type": 2,
                  "textInfo": { "title": "Aramada" }
                }
              }
            }
          }
        }
    """.trimIndent()

    @Test
    fun chronometerCallInjectsSameWidthDigitInfoAndChatTimerInfo() {
        val startedAt = 1_767_000_000_000L
        val now = 1_767_000_045_000L

        var out = injectCallChatInfo(
            jsonParam = baseJson,
            picProfileKey = "miui.focus.pic_key_notification_island_focus",
            title = "Ayşe",
            content = "Sesli arama",
            timerWhen = startedAt,
            timerSystemCurrent = now,
            appIconPkg = "com.whatsapp",
        )
        out = injectBigIslandTimerInfo(
            jsonParam = out,
            timerWhen = startedAt,
            timerSystemCurrent = now,
        )

        val pv2 = JSONObject(out).getJSONObject("param_v2")
        assertFalse(pv2.has("iconTextInfo"))

        val chatInfo = pv2.getJSONObject("chatInfo")
        assertEquals("miui.focus.pic_key_notification_island_focus", chatInfo.getString("picProfile"))
        assertEquals("com.whatsapp", chatInfo.getString("appIconPkg"))
        assertEquals("Ayşe", chatInfo.getString("title"))
        // HyperOS ModuleImageTextImViewHolder hides the chronometer unless content is empty.
        assertEquals("", chatInfo.getString("content"))
        val cardTimer = chatInfo.getJSONObject("timerInfo")
        assertEquals(1, cardTimer.getInt("timerType"))
        assertEquals(startedAt, cardTimer.getLong("timerWhen"))
        assertEquals(now, cardTimer.getLong("timerSystemCurrent"))

        val bigArea = pv2.getJSONObject("param_island").getJSONObject("bigIslandArea")
        assertFalse(bigArea.has("imageTextInfoRight"))
        val digitInfo = bigArea.getJSONObject("sameWidthDigitInfo")
        val islandTimer = digitInfo.getJSONObject("timerInfo")
        assertEquals(1, islandTimer.getInt("timerType"))
        assertEquals(startedAt, islandTimer.getLong("timerWhen"))
        assertEquals(now, islandTimer.getLong("timerSystemCurrent"))
    }

    @Test
    fun timerlessCallKeepsRightTextAndOmitsTimerInfoInChatCard() {
        val out = injectCallChatInfo(
            jsonParam = baseJson,
            picProfileKey = "miui.focus.pic_key_notification_island_focus",
            title = "Deniz",
            content = "Aramada",
            timerWhen = null,
            timerSystemCurrent = null,
            appIconPkg = "org.telegram.messenger",
        )

        val pv2 = JSONObject(out).getJSONObject("param_v2")
        assertFalse(pv2.has("iconTextInfo"))
        val chatInfo = pv2.getJSONObject("chatInfo")
        assertEquals("org.telegram.messenger", chatInfo.getString("appIconPkg"))
        assertEquals("Deniz", chatInfo.getString("title"))
        assertEquals("Aramada", chatInfo.getString("content"))
        assertNull(chatInfo.optJSONObject("timerInfo"))

        val bigArea = pv2.getJSONObject("param_island").getJSONObject("bigIslandArea")
        assertNotNull(bigArea.optJSONObject("imageTextInfoRight"))
        assertTrue(bigArea.optJSONObject("sameWidthDigitInfo") == null)
    }
}

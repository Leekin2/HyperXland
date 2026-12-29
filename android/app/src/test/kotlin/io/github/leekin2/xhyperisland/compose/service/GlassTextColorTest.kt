package io.github.leekin2.xhyperisland.compose.service

import io.github.leekin2.xhyperisland.compose.service.IslandMaterialService.Companion.TEXT_FOLLOWS_PAGE
import io.github.leekin2.xhyperisland.compose.service.IslandMaterialService.Companion.textColorAfter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassTextColorTest {
    @Test
    fun choosingGlassMakesTheTextFollowThePage() {
        assertEquals(TEXT_FOLLOWS_PAGE, textColorAfter(hadGlass = false, hasGlass = true, mode = ""))
        assertEquals(TEXT_FOLLOWS_PAGE, textColorAfter(hadGlass = false, hasGlass = true, mode = "default"))
    }

    @Test
    fun aColorTheUserChoseStays() {
        assertNull(textColorAfter(hadGlass = false, hasGlass = true, mode = "black"))
        assertNull(textColorAfter(hadGlass = true, hasGlass = false, mode = "invert_status_bar"))
    }

    @Test
    fun switchingItOffStaysOffWhileTheGlassIsAdjusted() {
        assertNull(textColorAfter(hadGlass = true, hasGlass = true, mode = ""))
        assertNull(textColorAfter(hadGlass = true, hasGlass = true, mode = TEXT_FOLLOWS_PAGE))
    }

    @Test
    fun withoutGlassTheTextIsWhiteAgain() {
        assertEquals("", textColorAfter(hadGlass = true, hasGlass = false, mode = TEXT_FOLLOWS_PAGE))
    }

    @Test
    fun choicesFromTheTextPageStayWithoutGlass() {
        assertNull(textColorAfter(hadGlass = false, hasGlass = false, mode = TEXT_FOLLOWS_PAGE))
        assertNull(textColorAfter(hadGlass = false, hasGlass = false, mode = ""))
    }
}

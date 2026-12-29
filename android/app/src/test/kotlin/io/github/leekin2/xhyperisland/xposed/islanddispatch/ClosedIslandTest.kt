package io.github.leekin2.xhyperisland.xposed.islanddispatch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosedIslandTest {
    @Test
    fun readsTheMarkOfTheIslandPart() {
        assertTrue(ClosedIsland.isMarked("""{"islandTimeout":5,"dismissIsland":true}"""))
        assertFalse(ClosedIsland.isMarked("""{"islandTimeout":5,"dismissIsland":false}"""))
        assertFalse(ClosedIsland.isMarked("""{"islandTimeout":5}"""))
    }

    @Test
    fun readsTheMarkInsideAWholeDescription() {
        assertTrue(ClosedIsland.isMarkedIn("""{"param_v2":{"param_island":{"dismissIsland":true}}}"""))
        assertFalse(ClosedIsland.isMarkedIn("""{"param_v2":{"param_island":{"dismissIsland":false}}}"""))
        assertFalse(ClosedIsland.isMarkedIn("""{"param_v2":{"business":"x"}}"""))
    }

    @Test
    fun aMessageThatOnlyMentionsTheWordIsNoMark() {
        assertFalse(ClosedIsland.isMarked("""{"title":"dismissIsland: true"}"""))
        assertFalse(ClosedIsland.isMarkedIn("""{"param_v2":{"content":"\"dismissIsland\":true","param_island":{}}}"""))
    }

    @Test
    fun missingOrBrokenDescriptionsAreNoMark() {
        for (text in listOf(null, "", "dismissIsland", "{\"dismissIsland\":", "[]")) {
            assertFalse(ClosedIsland.isMarked(text))
            assertFalse(ClosedIsland.isMarkedIn(text))
        }
    }
}

package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The field names are those of HyperOS's DynamicIslandBaseContentView and DynamicIslandSizeRepository. */
class IslandTopOffsetHookTest {

    private class SizeRepository(var statusBarDateMarginTop: Int)

    @Suppress("unused")
    private open class BaseContentView(private val sizeRepository: SizeRepository?)

    private class ContentView(repository: SizeRepository?) : BaseContentView(repository)

    private val repository = SizeRepository(20)

    /** islandViewMarginTop as the tablet's calculateBigIslandY() computes it. */
    private fun marginTop() = (100 + repository.statusBarDateMarginTop - 60) / 2

    @Test
    fun movesTheTabletIslandByTheOffsetOnlyWhileItIsPlaced() {
        val before = marginTop()
        val view = ContentView(repository)
        assertEquals(before + 12, IslandTopOffsetHook.withShiftedMargin(view, 12, ::marginTop))
        assertEquals(before - 8, IslandTopOffsetHook.withShiftedMargin(view, -8, ::marginTop))
        assertEquals(before, marginTop())

        assertThrows(IllegalStateException::class.java) {
            IslandTopOffsetHook.withShiftedMargin(view, 12) { error("HyperOS failed") }
        }
        assertEquals(before, marginTop())
    }

    @Test
    fun placesTheIslandUnchangedWhenAFieldIsMissing() {
        val before = marginTop()
        assertEquals(before, IslandTopOffsetHook.withShiftedMargin(ContentView(null), 12, ::marginTop))
        assertEquals(before, IslandTopOffsetHook.withShiftedMargin(Any(), 12, ::marginTop))
    }
}

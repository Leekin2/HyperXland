package io.github.leekin2.xhyperisland.compose.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationBarStyleTest {

    @Test
    fun pillIsFirstInDropdownOrder() {
        assertEquals(NavigationBarStyle.Pill, NavigationBarStyle.entries.first())
    }

    @Test
    fun freshInstallDefaultsToPill() {
        assertEquals(
            NavigationBarStyle.Pill,
            resolveNavigationBarStyle(stored = "", hasLegacyFlag = false, floating = false, liquidGlass = false),
        )
    }

    @Test
    fun legacyFlagsKeepPreviousStyle() {
        assertEquals(
            NavigationBarStyle.Default,
            resolveNavigationBarStyle(stored = "", hasLegacyFlag = true, floating = false, liquidGlass = false),
        )
        assertEquals(
            NavigationBarStyle.Os4,
            resolveNavigationBarStyle(stored = "", hasLegacyFlag = true, floating = true, liquidGlass = false),
        )
        assertEquals(
            NavigationBarStyle.LiquidGlass,
            resolveNavigationBarStyle(stored = "", hasLegacyFlag = true, floating = true, liquidGlass = true),
        )
    }

    @Test
    fun explicitStoredValueAlwaysWins() {
        for (style in NavigationBarStyle.entries) {
            assertEquals(
                style,
                resolveNavigationBarStyle(
                    stored = style.storedValue,
                    hasLegacyFlag = true,
                    floating = true,
                    liquidGlass = true,
                ),
            )
        }
    }
}

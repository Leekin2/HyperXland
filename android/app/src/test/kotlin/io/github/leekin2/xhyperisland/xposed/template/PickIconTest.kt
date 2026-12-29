package io.github.leekin2.xhyperisland.xposed.template

import io.github.leekin2.xhyperisland.xposed.template.core.models.pickIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickIconTest {

    @Test
    fun pictureComesFirstThenAppIconThenStatusBarIcon() {
        for (mode in listOf(null, "", "auto", "notif_large", "unknown")) {
            assertEquals("large", pickIcon(mode, "small", "large", "app"))
            assertEquals("app", pickIcon(mode, "small", null, "app"))
            assertEquals("small", pickIcon(mode, "small", null, null))
        }
    }

    @Test
    fun chosenIconComesFirstWhenItExists() {
        assertEquals("small", pickIcon("notif_small", "small", "large", "app"))
        assertEquals("app", pickIcon("app_icon", "small", "large", "app"))
    }

    @Test
    fun missingChoiceFallsBackToAnotherIconOfTheNotification() {
        assertEquals("large", pickIcon("notif_small", null, "large", "app"))
        assertEquals("app", pickIcon("notif_small", null, null, "app"))
        assertEquals("large", pickIcon("app_icon", "small", "large", null))
        assertEquals("small", pickIcon("app_icon", "small", null, null))
        assertNull(pickIcon<String>("app_icon", null, null, null))
    }
}

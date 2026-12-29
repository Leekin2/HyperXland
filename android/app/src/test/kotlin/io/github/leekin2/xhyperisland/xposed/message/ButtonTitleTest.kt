package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonTitleTest {
    @Test
    fun shortTitlesKeepTheirSize() {
        assertEquals("Reply", ButtonTitle.html("Reply", 2))
        assertEquals("Manage Notifications", ButtonTitle.html("Manage Notifications", 1))
        assertEquals("", ButtonTitle.html("", 2))
    }

    @Test
    fun longTitlesOfTwoButtonsGetSmaller() {
        assertEquals("<small>Manage Notifications</small>", ButtonTitle.html("Manage Notifications", 2))
        assertEquals("<small><small>Benachrichtigungen verwalten</small></small>",
            ButtonTitle.html("Benachrichtigungen verwalten", 2))
        assertEquals("<small>将这些消息标记为已读</small>", ButtonTitle.html("将这些消息标记为已读", 2))
    }

    @Test
    fun signsOfTheAppAreNotReadAsHtml() {
        assertEquals("A &amp; B &lt;3", ButtonTitle.html("A & B <3", 2))
    }
}

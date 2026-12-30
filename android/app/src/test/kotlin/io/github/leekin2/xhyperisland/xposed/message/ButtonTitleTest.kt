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
    fun longTitlesNeverShrinkWithSmallTags() {
        assertEquals("Okundu olarak işaretle", ButtonTitle.html("Okundu olarak işaretle", 2))
        assertEquals("Benachrichtigungen verwalten", ButtonTitle.html("Benachrichtigungen verwalten", 2))
        assertEquals("Отметить как прочитанное", ButtonTitle.html("Отметить как прочитанное", 2))
        assertEquals("将这些消息标记为已读", ButtonTitle.html("将这些消息标记为已读", 2))
    }

    @Test
    fun signsOfTheAppAreNotReadAsHtml() {
        assertEquals("A &amp; B &lt;3", ButtonTitle.html("A & B <3", 2))
    }
}

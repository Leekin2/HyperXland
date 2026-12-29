package io.github.leekin2.xhyperisland.xposed.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class DescribeErrorTest {

    private fun fail(): Nothing = throw IllegalStateException("Ayşe: gizli mesaj")

    @Test
    fun namesTheTypeAndThePlaceButNotTheMessage() {
        val error = runCatching { fail() }.exceptionOrNull()!!
        val text = describeError(error)
        assertTrue(text, text.startsWith("java.lang.IllegalStateException at DescribeErrorTest.fail:"))
        assertFalse(text, text.contains("gizli"))
    }

    @Test
    fun followsTheCause() {
        val cause = runCatching { fail() }.exceptionOrNull()!!
        val text = describeError(InvocationTargetException(cause))
        assertTrue(
            text,
            text.startsWith(
                "java.lang.reflect.InvocationTargetException < java.lang.IllegalStateException at DescribeErrorTest.fail:",
            ),
        )
    }

    @Test
    fun errorOutsideOurCodeHasNoPlace() {
        val error = RuntimeException("x").apply { stackTrace = arrayOf(StackTraceElement("android.view.View", "draw", "View.java", 1)) }
        assertEquals("java.lang.RuntimeException", describeError(error))
    }

    @Test
    fun briefTellsTheRealReasonOfAFailedReflectionCall() {
        val cause = runCatching { throw NoSuchFieldException("mIslandView") }.exceptionOrNull()!!
        val text = InvocationTargetException(cause).brief()
        assertTrue(text, text.startsWith("java.lang.reflect.InvocationTargetException < java.lang.NoSuchFieldException at "))
        assertTrue(text, text.endsWith(": mIslandView"))
    }

    @Test
    fun briefNeverSaysNull() {
        val text = ConcurrentModificationException().brief()
        assertTrue(text, text.startsWith("java.util.ConcurrentModificationException at DescribeErrorTest."))
        assertFalse(text, text.contains("null"))
    }

    @Test
    fun briefStaysOnOneShortLine() {
        val text = IllegalArgumentException("first line\nsecond line").brief()
        assertTrue(text, text.endsWith(": first line"))
        assertTrue(IllegalArgumentException("x".repeat(5_000)).brief().length < 500)
    }
}

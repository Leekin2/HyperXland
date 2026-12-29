package io.github.leekin2.xhyperisland.xposed.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MethodLookupTest {

    @Suppress("unused", "FunctionName")
    private class Host {
        fun `getScreenWidth$1`(): Float = 1f
        fun `getRoot$1`(): Int = 1
        fun getRoot(): Int = 0
        fun getRootView(): Int = 2
        fun move(distance: Int): Int = distance
    }

    private val methods = Host::class.java.declaredMethods

    @Test
    fun findsMethodsRenamedWithAnR8Suffix() {
        assertEquals("getScreenWidth$1", methods.firstNamed("getScreenWidth", 0)?.name)
    }

    @Test
    fun exactNameWinsOverTheSuffixedOne() {
        assertEquals("getRoot", methods.firstNamed("getRoot", 0)?.name)
    }

    @Test
    fun ignoresLongerNamesAndOtherParameterCounts() {
        assertNull(methods.firstNamed("getScreen", 0))
        assertNull(methods.firstNamed("move", 0))
        assertEquals("move", methods.firstNamed("move", 1)?.name)
    }
}

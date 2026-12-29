package io.github.leekin2.xhyperisland.xposed.utils

import io.github.libxposed.api.XposedInterface.Chain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.Executable

class HookGuardTest {

    private class FakeChain(
        private val method: Executable = String::class.java.getMethod("length"),
        private val initialArgs: Array<Any?> = arrayOf("orig"),
        private val onProceed: (Array<out Any?>) -> Any? = { "original" },
    ) : Chain {
        var proceedCount = 0
        var lastArgs: List<Any?> = emptyList()
        var lastReceiver: Any? = null

        override fun getExecutable(): Executable = method
        override fun getThisObject(): Any? = lastReceiver
        override fun getArgs(): List<Any?> = initialArgs.toList()
        override fun getArg(index: Int): Any? = initialArgs[index]

        override fun proceed(): Any? {
            proceedCount++
            lastArgs = initialArgs.toList()
            return onProceed(initialArgs)
        }

        override fun proceed(args: Array<out Any?>): Any? {
            proceedCount++
            lastArgs = args.toList()
            return onProceed(args)
        }

        override fun proceedWith(thisObject: Any): Any? {
            lastReceiver = thisObject
            return proceed()
        }

        override fun proceedWith(thisObject: Any, args: Array<out Any?>): Any? {
            lastReceiver = thisObject
            return proceed(args)
        }
    }

    private fun failBeforeProceed(): Nothing = throw IllegalStateException("Ali: gizli bildirim")

    private fun failAfterProceed(): Nothing = throw IllegalArgumentException("secret message")

    @Test
    fun healthyHookReturnsItsOwnResult() {
        val chain = FakeChain()
        val result = runGuarded("TestHook", chain) { guarded ->
            "${guarded.proceed()}+hook"
        }
        assertEquals("original+hook", result)
        assertEquals(1, chain.proceedCount)
    }

    @Test
    fun downstreamExceptionPropagatesUnchangedWithoutLogging() {
        val originalError = IllegalStateException("app error")
        val chain = FakeChain(onProceed = { throw originalError })
        val logs = mutableListOf<String>()
        try {
            runGuarded("TestHook", chain, { it.proceed() }, HookErrorLog { logs += it })
            fail("Original exception must propagate")
        } catch (caught: Throwable) {
            assertSame(originalError, caught)
        }
        assertTrue(logs.isEmpty())
    }

    @Test
    fun downstreamExceptionStillWinsWhenHookThrowsOnTop() {
        val originalError = IllegalStateException("app error")
        val chain = FakeChain(onProceed = { throw originalError })
        val logs = mutableListOf<String>()
        try {
            runGuarded(
                "TestHook",
                chain,
                {
                    try {
                        it.proceed()
                    } finally {
                        failAfterProceed()
                    }
                },
                HookErrorLog { logs += it },
            )
            fail("Original exception must propagate")
        } catch (caught: Throwable) {
            assertSame(originalError, caught)
        }
        assertEquals(1, logs.size)
    }

    @Test
    fun hookFailureAfterProceedReturnsOriginalResultWithoutCallingAgain() {
        val chain = FakeChain(onProceed = { "original-value" })
        val logs = mutableListOf<String>()
        val result = runGuarded(
            "TestHook",
            chain,
            {
                it.proceed()
                failAfterProceed()
            },
            HookErrorLog { logs += it },
        )
        assertEquals("original-value", result)
        assertEquals(1, chain.proceedCount)
        assertEquals(1, logs.size)
    }

    @Test
    fun hookFailureBeforeProceedCallsOriginalOnceWithInitialArgs() {
        val chain = FakeChain(initialArgs = arrayOf("a", 2), onProceed = { args -> args.joinToString("-") })
        val logs = mutableListOf<String>()
        val result = runGuarded(
            "TestHook",
            chain,
            { failBeforeProceed() },
            HookErrorLog { logs += it },
        )
        assertEquals("a-2", result)
        assertEquals(1, chain.proceedCount)
        assertEquals(listOf("a", 2), chain.lastArgs)
        assertEquals(1, logs.size)
    }

    @Test
    fun errorLogIncludesOwnerMethodTypeAndPlaceWithoutMessageAndLogsOnce() {
        val logs = mutableListOf<String>()
        val errorLog = HookErrorLog { logs += it }
        repeat(3) {
            val chain = FakeChain()
            runGuarded("MyOwner", chain, { failBeforeProceed() }, errorLog)
        }
        assertEquals(1, logs.size)
        val entry = logs.single()
        assertTrue(entry, entry.contains("MyOwner"))
        assertTrue(entry, entry.contains("String.length"))
        assertTrue(entry, entry.contains("java.lang.IllegalStateException"))
        assertTrue(entry, entry.contains("HookGuardTest.failBeforeProceed:"))
        assertFalse(entry, entry.contains("gizli"))
        assertFalse(entry, entry.contains("Ali"))
    }

    @Test
    fun proceedWithModifiedArgsPreservesChangesEvenIfHookFailsAfter() {
        val chain = FakeChain(initialArgs = arrayOf("old"), onProceed = { args -> "ran:${args[0]}" })
        val result = runGuarded(
            "TestHook",
            chain,
            {
                it.proceed(arrayOf("new"))
                failAfterProceed()
            },
            HookErrorLog {},
        )
        assertEquals("ran:new", result)
        assertEquals(1, chain.proceedCount)
        assertEquals(listOf("new"), chain.lastArgs)
    }

    @Test
    fun voidMethodReturnsNullAndIsNotInvokedTwiceOnPostProceedFailure() {
        val voidMethod = Runnable::class.java.getMethod("run")
        val chain = FakeChain(method = voidMethod, onProceed = { null })
        val result = runGuarded(
            "TestHook",
            chain,
            {
                it.proceed()
                failAfterProceed()
            },
            HookErrorLog {},
        )
        assertNull(result)
        assertEquals(1, chain.proceedCount)
    }

    @Test
    fun hookCanCatchDownstreamExceptionAndReturnFallbackValue() {
        val chain = FakeChain(onProceed = { throw IllegalStateException("app failure") })
        val result = runGuarded("TestHook", chain) { guarded ->
            try {
                guarded.proceed()
            } catch (_: IllegalStateException) {
                "fallback"
            }
        }
        assertEquals("fallback", result)
        assertEquals(1, chain.proceedCount)
    }

    @Test
    fun disarmAllUnhooksTrackedAndFutureHandles() {
        HookGuardState.resetForTesting()
        try {
            var unhookedCount = 0
            val makeHandle = {
                object : io.github.libxposed.api.XposedInterface.HookHandle {
                    override fun getExecutable(): Executable = String::class.java.getMethod("length")
                    override fun getId(): String? = null
                    override fun replaceHook(hooker: io.github.libxposed.api.XposedInterface.Hooker) = this
                    override fun unhook() {
                        unhookedCount++
                    }
                }
            }
            HookGuardState.track(makeHandle())
            HookGuardState.track(makeHandle())
            assertFalse(HookGuardState.disarmed)
            assertEquals(0, unhookedCount)

            HookGuardState.disarmAll()
            assertTrue(HookGuardState.disarmed)
            assertEquals(2, unhookedCount)

            // Tracking after disarm immediately unhooks.
            HookGuardState.track(makeHandle())
            assertEquals(3, unhookedCount)
        } finally {
            HookGuardState.resetForTesting()
        }
    }
}

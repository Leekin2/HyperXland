package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.text

import io.github.leekin2.xhyperisland.xposed.hook.IslandUpdateSteps
import io.github.leekin2.xhyperisland.xposed.hook.IslandUpdateSteps.OutcomeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandUpdateStepsTest {

    private class FakeView
    private data class FakeData(val key: String, val owned: Boolean = true)

    private val suspendedSentinel = Any()

    @Test
    fun `single-step synchronous update resets before proceed and applies on Boolean true`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val data = FakeData("msg-1")

        val inv = steps.onEnter(view, data)
        assertTrue(inv.shouldResetBeforeProceed)
        assertFalse(inv.isResume)

        val done = steps.onExit(view, inv, result = true, expectsBooleanResult = true)
        assertEquals(OutcomeKind.APPLY, done.kind)
        assertEquals(data, done.data)
    }

    @Test
    fun `single-step void return applies when method is non-boolean`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val data = FakeData("msg-void")

        val inv = steps.onEnter(view, data)
        val done = steps.onExit(view, inv, result = null, expectsBooleanResult = false)
        assertEquals(OutcomeKind.APPLY, done.kind)
        assertEquals(data, done.data)
    }

    @Test
    fun `two-step suspend resets once on start and applies on null resume without wiping state`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val data = FakeData("msg-suspend")
        val callerCont = Any()
        val stateMachineCont = Any()

        // Step 1: initial call suspends.
        val inv1 = steps.onEnter(view, data, continuation = callerCont)
        assertTrue(inv1.shouldResetBeforeProceed)
        val out1 = steps.onExit(view, inv1, result = suspendedSentinel, expectsBooleanResult = true)
        assertEquals(OutcomeKind.SUSPENDED, out1.kind)
        assertNull(out1.data)

        // Step 2: Kotlin ContinuationImpl resumes with args[0] = null and getCompletion() === callerCont.
        val inv2 = steps.onEnter(
            view = view,
            arg0Data = null,
            continuation = stateMachineCont,
            resumeOwnerContinuation = callerCont,
            isResumeContinuation = true,
        )
        assertFalse(inv2.shouldResetBeforeProceed)
        assertTrue(inv2.isResume)

        val out2 = steps.onExit(view, inv2, result = true, expectsBooleanResult = true)
        assertEquals(OutcomeKind.APPLY, out2.kind)
        assertEquals(data, out2.data)
    }

    @Test
    fun `overlapping updates ignore stale resume of first update and keep second intact`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val data1 = FakeData("msg-1")
        val data2 = FakeData("msg-2")
        val caller1 = Any()
        val caller2 = Any()
        val sm1 = Any()
        val sm2 = Any()

        // Update 1 starts and suspends.
        val inv1 = steps.onEnter(view, data1, continuation = caller1)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv1, suspendedSentinel).kind)

        // Update 2 starts while update 1 is still suspended.
        val inv2Start = steps.onEnter(view, data2, continuation = caller2)
        assertTrue(inv2Start.shouldResetBeforeProceed)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv2Start, suspendedSentinel).kind)

        // Update 2 resumes and completes.
        val inv2Resume = steps.onEnter(
            view,
            arg0Data = null,
            continuation = sm2,
            resumeOwnerContinuation = caller2,
            isResumeContinuation = true,
        )
        assertFalse(inv2Resume.shouldResetBeforeProceed)
        val out2 = steps.onExit(view, inv2Resume, true)
        assertEquals(OutcomeKind.APPLY, out2.kind)
        assertEquals(data2, out2.data)

        // Late resume of update 1 arrives: must NOT reset update 2 and must NOT apply.
        val inv1Late = steps.onEnter(
            view,
            arg0Data = null,
            continuation = sm1,
            resumeOwnerContinuation = caller1,
            isResumeContinuation = true,
        )
        assertFalse(inv1Late.shouldResetBeforeProceed)
        assertEquals(OutcomeKind.IGNORE, steps.onExit(view, inv1Late, true).kind)
    }

    @Test
    fun `overlapping stale resume arriving while second is still suspended does not hijack second`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val data1 = FakeData("msg-1")
        val data2 = FakeData("msg-2")
        val caller1 = Any()
        val caller2 = Any()

        val inv1 = steps.onEnter(view, data1, continuation = caller1)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv1, suspendedSentinel).kind)

        val inv2 = steps.onEnter(view, data2, continuation = caller2)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv2, suspendedSentinel).kind)

        // Update 1 resumes first while update 2 is still suspended -> ignored, update 2 stays pending.
        val stale1 = steps.onEnter(
            view,
            arg0Data = null,
            continuation = Any(),
            resumeOwnerContinuation = caller1,
            isResumeContinuation = true,
        )
        assertFalse(stale1.shouldResetBeforeProceed)
        assertEquals(OutcomeKind.IGNORE, steps.onExit(view, stale1, true).kind)

        // Now update 2 resumes -> still applies cleanly.
        val resume2 = steps.onEnter(
            view,
            arg0Data = null,
            continuation = Any(),
            resumeOwnerContinuation = caller2,
            isResumeContinuation = true,
        )
        assertFalse(resume2.shouldResetBeforeProceed)
        val out2 = steps.onExit(view, resume2, true)
        assertEquals(OutcomeKind.APPLY, out2.kind)
        assertEquals(data2, out2.data)
    }

    @Test
    fun `failure return false or thrown error clears pending state and never applies`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val data = FakeData("msg-fail")
        val caller = Any()

        val inv1 = steps.onEnter(view, data, continuation = caller)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv1, suspendedSentinel).kind)

        val inv2 = steps.onEnter(view, null, Any(), caller, isResumeContinuation = true)
        assertEquals(OutcomeKind.IGNORE, steps.onExit(view, inv2, false).kind)

        // Another call that throws clears pending state.
        val inv3 = steps.onEnter(view, data, continuation = caller)
        steps.onError(view, inv3)
        val inv4 = steps.onEnter(view, null, Any(), caller, isResumeContinuation = true)
        assertEquals(OutcomeKind.IGNORE, steps.onExit(view, inv4, true).kind)
    }

    @Test
    fun `genuine empty data clears previous island state and ignores completion`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()

        val inv1 = steps.onEnter(view, FakeData("msg-1"))
        assertEquals(OutcomeKind.APPLY, steps.onExit(view, inv1, true).kind)

        val clearInv = steps.onEnter(view, arg0Data = null, continuation = Any(), isResumeContinuation = false)
        assertTrue(clearInv.shouldResetBeforeProceed)
        assertFalse(clearInv.isResume)
        assertEquals(OutcomeKind.IGNORE, steps.onExit(view, clearInv, false).kind)
    }

    @Test
    fun `foreign island resets recycled view state and returns foreign data for ownership check`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val foreign = FakeData("charge", owned = false)
        val caller = Any()

        val inv1 = steps.onEnter(view, foreign, continuation = caller)
        assertTrue(inv1.shouldResetBeforeProceed)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv1, suspendedSentinel).kind)

        val inv2 = steps.onEnter(view, null, Any(), caller, isResumeContinuation = true)
        assertFalse(inv2.shouldResetBeforeProceed)
        val out = steps.onExit(view, inv2, true)
        assertEquals(OutcomeKind.APPLY, out.kind)
        assertEquals(foreign, out.data)
        assertFalse(out.data!!.owned)
    }

    @Test
    fun `falls back to currentIslandData when weak pending data was collected`() {
        val steps = IslandUpdateSteps<FakeView, FakeData>()
        val view = FakeView()
        val fallback = FakeData("msg-fallback")
        val inv1 = steps.onEnter(view, fallback, continuation = null)
        assertEquals(OutcomeKind.SUSPENDED, steps.onExit(view, inv1, suspendedSentinel).kind)

        val inv2 = steps.onEnter(view, null, continuation = null, isResumeContinuation = true)
        assertFalse(inv2.shouldResetBeforeProceed)
        val out = steps.onExit(view, inv2, true, fallbackCurrentData = { fallback })
        assertEquals(OutcomeKind.APPLY, out.kind)
        assertEquals(fallback, out.data)
    }
}

package io.github.leekin2.xhyperisland.xposed.hook

import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Pure state machine for HyperOS `DynamicIslandContentView.updateBigIslandView`, which is
 * synchronous (`boolean`) on early HyperOS 3 and a two-step Kotlin `suspend` function on
 * HyperOS 3.0.303+ / HyperOS 4 (step 1 returns `COROUTINE_SUSPENDED`, step 2 resumes with
 * `args[0] == null` and returns `Boolean.TRUE` or `Boolean.FALSE`).
 */
internal class IslandUpdateSteps<ViewT : Any, DataT : Any> {

    private data class Slot<DataT : Any>(
        val token: Any,
        var pendingData: WeakReference<DataT>?,
        var pendingContinuation: WeakReference<Any>?,
        var suspended: Boolean,
    )

    data class Invocation<DataT : Any>(
        val token: Any,
        val shouldResetBeforeProceed: Boolean,
        val isResume: Boolean,
        val expectedData: DataT?,
    )

    enum class OutcomeKind {
        /** Do not apply marquee/session (suspended, failed, stale, or cleared). */
        IGNORE,
        /** Step 1 suspended; keep pending data waiting for step 2 resume. */
        SUSPENDED,
        /** Update completed with [Completion.data]; start marquee/session now. */
        APPLY,
    }

    data class Completion<DataT : Any>(
        val kind: OutcomeKind,
        val data: DataT? = null,
    )

    private val slots = WeakHashMap<ViewT, Slot<DataT>>()

    @Synchronized
    fun onEnter(
        view: ViewT,
        arg0Data: DataT?,
        continuation: Any? = null,
        resumeOwnerContinuation: Any? = null,
        isResumeContinuation: Boolean = false,
    ): Invocation<DataT> {
        if (arg0Data != null) {
            val token = Any()
            slots[view] = Slot(
                token = token,
                pendingData = WeakReference(arg0Data),
                pendingContinuation = continuation?.let(::WeakReference),
                suspended = false,
            )
            return Invocation(
                token = token,
                shouldResetBeforeProceed = true,
                isResume = false,
                expectedData = arg0Data,
            )
        }

        val slot = slots[view]
        val pendingCont = slot?.pendingContinuation?.get()
        val continuationMatches = continuation != null && pendingCont != null &&
            (continuation === pendingCont || resumeOwnerContinuation === pendingCont)
        val resumeMatches = slot != null && slot.suspended && (
            continuationMatches || (pendingCont == null && isResumeContinuation)
            )
        if (resumeMatches) {
            return Invocation(
                token = slot.token,
                shouldResetBeforeProceed = false,
                isResume = true,
                expectedData = slot.pendingData?.get(),
            )
        }

        // A stale continuation resuming after a newer update started must not clear the active session.
        if (isResumeContinuation) {
            return Invocation(
                token = STALE_TOKEN,
                shouldResetBeforeProceed = false,
                isResume = true,
                expectedData = null,
            )
        }

        // Genuine empty update (island cleared): reset previous state and advance token.
        val token = Any()
        slots[view] = Slot(
            token = token,
            pendingData = null,
            pendingContinuation = null,
            suspended = false,
        )
        return Invocation(
            token = token,
            shouldResetBeforeProceed = true,
            isResume = false,
            expectedData = null,
        )
    }

    @Synchronized
    fun onExit(
        view: ViewT,
        invocation: Invocation<DataT>,
        result: Any?,
        expectsBooleanResult: Boolean = true,
        fallbackCurrentData: () -> DataT? = { null },
    ): Completion<DataT> {
        val slot = slots[view]
        if (slot == null || slot.token !== invocation.token) {
            return Completion(OutcomeKind.IGNORE)
        }

        if (expectsBooleanResult) {
            when (result) {
                true -> {
                    val data = invocation.expectedData ?: slot.pendingData?.get() ?: fallbackCurrentData()
                    slot.suspended = false
                    slot.pendingData = null
                    slot.pendingContinuation = null
                    return if (data != null) Completion(OutcomeKind.APPLY, data) else Completion(OutcomeKind.IGNORE)
                }
                false -> {
                    slot.suspended = false
                    slot.pendingData = null
                    slot.pendingContinuation = null
                    return Completion(OutcomeKind.IGNORE)
                }
                else -> {
                    // Non-boolean return (COROUTINE_SUSPENDED): wait for resume without starting timers yet.
                    val data = invocation.expectedData ?: slot.pendingData?.get()
                    if (data != null) {
                        slot.suspended = true
                        slot.pendingData = WeakReference(data)
                        return Completion(OutcomeKind.SUSPENDED)
                    }
                    slot.suspended = false
                    slot.pendingData = null
                    slot.pendingContinuation = null
                    return Completion(OutcomeKind.IGNORE)
                }
            }
        }

        val data = invocation.expectedData ?: slot.pendingData?.get() ?: fallbackCurrentData()
        slot.suspended = false
        slot.pendingData = null
        slot.pendingContinuation = null
        return if (data != null) Completion(OutcomeKind.APPLY, data) else Completion(OutcomeKind.IGNORE)
    }

    @Synchronized
    fun onError(view: ViewT, invocation: Invocation<DataT>) {
        val slot = slots[view] ?: return
        if (slot.token === invocation.token) {
            slot.suspended = false
            slot.pendingData = null
            slot.pendingContinuation = null
        }
    }

    @Synchronized
    fun clear(view: ViewT) {
        slots.remove(view)
    }

    companion object {
        private val STALE_TOKEN = Any()
    }
}

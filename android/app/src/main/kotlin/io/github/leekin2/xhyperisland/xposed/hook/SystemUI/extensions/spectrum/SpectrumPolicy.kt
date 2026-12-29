// Partly based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum

import android.annotation.SuppressLint
import android.content.Context

/** Pure, unit-testable policy, screen gate, session state machine, color sanitization, and frame pacing. */
internal object SpectrumPolicy {
    const val ROUTE_SESSION = "session"
    const val ROUTE_MIX = "mix"
    const val ROUTE_NONE_OFF = "none:off"
    const val REASON_IDLE = "idle"
    const val REASON_MUTED = "muted"
    const val REASON_SILENT = "silent"
    const val REASON_BLOCKED = "blocked"
    const val REASON_SERVER = "server"

    const val SESSION_PROBE_TIMEOUT_MS = 1_500L
    const val MIX_PROBE_TIMEOUT_MS = 1_500L
    const val NO_CALLBACK_TIMEOUT_MS = 1_500L
    const val SILENT_HOLD_MS = 450L
    const val SILENT_HOLD_REBIND_MS = 3_500L
    const val AUTO_RETRY_INTERVAL_MS = 10_000L
    const val MIN_STRONG_RETRY_MS = 1_000L
    const val MAX_AUTO_RETRIES = 3
    const val MIN_FRAME_INTERVAL_MS = 32L
    const val SPARSE_REFRESH_MS = 3_000L

    val SERVER_DIED_BACKOFF_MS = longArrayOf(1_000L, 3_000L, 10_000L)
    private val HOST_CHECK_DELAYS_MS = longArrayOf(100L, 200L, 400L, 800L, 1_500L, SPARSE_REFRESH_MS)

    enum class AudioPath(val prefix: String) {
        SESSION(ROUTE_SESSION),
        MIX(ROUTE_MIX),
        NONE("none"),
    }

    enum class CaptureState {
        STOPPED,
        PROBING,
        LIVE_ACTIVE,
        LIVE_SILENT_HOLD,
        MUTED_IDLE,
        FALLBACK_NATIVE,
    }

    /** Backoff schedule for checking island view visibility after a visibility/bind event. */
    fun hostCheckDelayMs(step: Int): Long =
        HOST_CHECK_DELAYS_MS[step.coerceIn(0, HOST_CHECK_DELAYS_MS.lastIndex)]

    /** Ignores a paused update from another player while the current island player is still playing. */
    fun shouldIgnorePausedMediaUpdate(
        currentKey: String?,
        currentPlaying: Boolean?,
        incomingKey: String?,
        incomingPlaying: Boolean?,
    ): Boolean {
        if (incomingPlaying != false || currentPlaying != true) return false
        if (currentKey == null || incomingKey == null) return false
        return incomingKey != currentKey
    }

    /** Lifts near-black cover colors so bars remain legible on the black Dynamic Island pill. */
    fun sanitizeCoverColor(color: Int): Int {
        if (color == 0) return 0xFFFFFFFF.toInt()
        val rgb = color and 0x00FFFFFF
        if (rgb == 0) return 0xFFFFFFFF.toInt()
        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        if ((r * 299 + g * 587 + b * 114) / 1000 < 28) return 0xFFFFFFFF.toInt()
        val alpha = (color ushr 24) and 0xFF
        return if (alpha == 0) (0xFF000000.toInt() or rgb) else color
    }

    /** Computes VSYNC wait time to cap rendering at ~30 FPS (0 means draw on next VSYNC). */
    fun frameWaitMs(nowMs: Long, lastDrawMs: Long): Long {
        if (lastDrawMs <= 0L) return 0L
        val elapsed = (nowMs - lastDrawMs).coerceAtLeast(0L)
        val remaining = MIN_FRAME_INTERVAL_MS - elapsed
        return if (remaining <= 4L) 0L else remaining
    }

    fun serverDiedBackoffMs(attempt: Int): Long {
        if (attempt <= 0) return SERVER_DIED_BACKOFF_MS[0]
        return SERVER_DIED_BACKOFF_MS[attempt.coerceAtMost(SERVER_DIED_BACKOFF_MS.lastIndex)]
    }

    /** Prefers System UI's own Application context over PluginContextWrapper. */
    @SuppressLint("PrivateApi")
    fun resolveHostContext(fallback: Context?): Context? {
        runCatching {
            val at = Class.forName("android.app.ActivityThread")
            val app = at.getMethod("currentApplication").invoke(null)
            if (app is Context) return app
        }
        return fallback?.applicationContext ?: fallback
    }
}

/**
 * Owns screen-on/off receiver registration across attached SpectrumViews.
 * Registers once when the first view attaches, stays registered across screen-off/on cycles,
 * and unregisters when the last view detaches or the setting is disabled.
 */
internal class ScreenGate(
    private val registerReceiver: () -> Unit,
    private val unregisterReceiver: () -> Unit,
    private val onInteractiveChanged: (Boolean) -> Unit,
) {
    var attachedCount: Int = 0
        private set
    var isRegistered: Boolean = false
        private set
    var isInteractive: Boolean = true
        private set

    fun onAttach(readInteractiveNow: () -> Boolean) {
        val prev = isInteractive
        isInteractive = readInteractiveNow()
        attachedCount++
        if (!isRegistered) {
            isRegistered = true
            registerReceiver()
        }
        if (prev != isInteractive) onInteractiveChanged(isInteractive)
    }

    fun onDetach() {
        if (attachedCount > 0) attachedCount--
        if (attachedCount == 0 && isRegistered) {
            isRegistered = false
            unregisterReceiver()
        }
    }

    fun onDisable() {
        attachedCount = 0
        if (isRegistered) {
            isRegistered = false
            unregisterReceiver()
        }
        isInteractive = true
    }

    fun onScreenChanged(interactive: Boolean) {
        if (isInteractive == interactive) return
        isInteractive = interactive
        onInteractiveChanged(interactive)
    }
}

/**
 * Deterministic capture state machine enforcing:
 * - Single release path: at most 1 open Visualizer at any moment.
 * - Session-first (`sessionId > 0`) with single fallback to global mix (`0`), then native Lottie (`none:<reason>`).
 * - Silent frames during `PROBING` enforce the 1.5 s probe timeout directly inside `onFrame`.
 * - Re-probing from `FALLBACK_NATIVE` keeps native Lottie visible (`showNativeFallback == true`) until
 *   real signal arrives, caps auto-retries at 3, and allows strong events / session switches after 1 s.
 * - Once a session has delivered real audio (`verifiedSessionId >= 0`), prolonged silence runs:
 *   hold (3.5 s) -> reopen session once -> try mix once -> return to session in `LIVE_SILENT_HOLD`
 *   without blacklisting the session or jumping to fake Lottie.
 */
internal class SpectrumSessionMachine(
    private val openHandle: (Int) -> Any?,
    private val closeHandle: (Any) -> Unit,
) {
    var state: SpectrumPolicy.CaptureState = SpectrumPolicy.CaptureState.STOPPED
        private set
    var audioPath: SpectrumPolicy.AudioPath = SpectrumPolicy.AudioPath.NONE
        private set
    var noneReason: String = SpectrumPolicy.REASON_IDLE
        private set
    var boundSessionId: Int = -1
        private set
    var activeHandle: Any? = null
        private set
    var nextRetryAtMs: Long = 0L
        private set

    /** True while UI should display HyperOS's native animation instead of flat bars. */
    val showNativeFallback: Boolean
        get() = state == SpectrumPolicy.CaptureState.FALLBACK_NATIVE ||
            (state == SpectrumPolicy.CaptureState.PROBING && probingFromFallback)

    /** True when the caller should schedule a timer retry while in FALLBACK_NATIVE. */
    val canScheduleAutoRetry: Boolean
        get() = state == SpectrumPolicy.CaptureState.FALLBACK_NATIVE &&
            (pendingStrongRetry || inServerDiedRecovery || autoRetries < SpectrumPolicy.MAX_AUTO_RETRIES)

    /** Single-token status report value: "session", "mix", or "none:<reason>". */
    val statusText: String
        get() = when (audioPath) {
            SpectrumPolicy.AudioPath.SESSION -> SpectrumPolicy.ROUTE_SESSION
            SpectrumPolicy.AudioPath.MIX -> SpectrumPolicy.ROUTE_MIX
            SpectrumPolicy.AudioPath.NONE -> "none:$noneReason"
        }

    private var failedSessionId: Int = -1
    private var triedMixFallback: Boolean = false
    private var lastTargetSessionId: Int = -1
    private var verifiedSessionId: Int = -1
    private var quietRecoveryStage: Int = 0 // 0=idle, 1=reopened session, 2=trying mix, 3=settled silent hold
    private var probingFromFallback: Boolean = false
    /** Every source stayed silent last time; survives screen-off, so a hopeless route never shows flat bars again. */
    private var nothingHeard: Boolean = false
    private var inServerDiedRecovery: Boolean = false
    private var pendingStrongRetry: Boolean = false
    private var autoRetries: Int = 0
    private var lastFallbackAtMs: Long = -1L
    private var startedAtMs: Long = 0L
    private var lastCallbackAtMs: Long = 0L
    private var lastSignalAtMs: Long = 0L
    private var silentHoldSinceMs: Long = 0L
    private var serverDiedAttempts: Int = 0

    fun evaluate(
        nowMs: Long,
        demanded: Boolean,
        playing: Boolean,
        muted: Boolean,
        preferredSessionId: Int,
        strongEvent: Boolean = false,
        autoRetry: Boolean = false,
        routeChanged: Boolean = false,
    ) {
        if (!demanded || !playing) {
            releaseCurrent()
            resetAllState()
            noneReason = SpectrumPolicy.REASON_IDLE
            state = SpectrumPolicy.CaptureState.STOPPED
            return
        }
        if (muted) {
            releaseCurrent()
            resetFailureState()
            probingFromFallback = nothingHeard
            verifiedSessionId = -1
            quietRecoveryStage = 0
            noneReason = SpectrumPolicy.REASON_MUTED
            state = SpectrumPolicy.CaptureState.MUTED_IDLE
            return
        }

        val targetChanged = preferredSessionId > 0 && lastTargetSessionId >= 0 && preferredSessionId != lastTargetSessionId
        if (preferredSessionId > 0) lastTargetSessionId = preferredSessionId
        val strongTrigger = strongEvent || targetChanged

        if (strongTrigger) {
            autoRetries = 0
            inServerDiedRecovery = false
            failedSessionId = -1
            triedMixFallback = false
            if (targetChanged) {
                verifiedSessionId = -1
                quietRecoveryStage = 0
            }
        }

        val desired = desiredSession(preferredSessionId, strongTrigger)

        if (activeHandle != null) {
            if (verifiedSessionId >= 0 && desired == verifiedSessionId) {
                // The song was already heard on the wanted source. Ordinary checks must not cut its quiet recovery
                // short, and a strong event repeats that recovery instead of starting over from the native animation.
                if (!strongEvent) return
                val mixMoved = routeChanged && boundSessionId == 0
                if (state != SpectrumPolicy.CaptureState.LIVE_ACTIVE || mixMoved) beginVerifiedSilentRecovery(nowMs)
                return
            }
            // Keep open Visualizer running across volume steps and unrelated events.
            if (boundSessionId == desired && !strongEvent) return
            releaseCurrent()
            triedMixFallback = false
            verifiedSessionId = -1
            quietRecoveryStage = 0
        }

        if (state == SpectrumPolicy.CaptureState.FALLBACK_NATIVE) {
            if (strongTrigger || pendingStrongRetry) {
                if (lastFallbackAtMs >= 0L && nowMs - lastFallbackAtMs < SpectrumPolicy.MIN_STRONG_RETRY_MS) {
                    pendingStrongRetry = true
                    nextRetryAtMs = lastFallbackAtMs + SpectrumPolicy.MIN_STRONG_RETRY_MS
                    return
                }
                pendingStrongRetry = false
                probingFromFallback = true
            } else if (autoRetry) {
                if (!inServerDiedRecovery && autoRetries >= SpectrumPolicy.MAX_AUTO_RETRIES) return
                if (nowMs < nextRetryAtMs) return
                if (!inServerDiedRecovery) autoRetries++
                failedSessionId = -1
                triedMixFallback = false
                probingFromFallback = true
            } else {
                return
            }
        }

        openWithFallback(nowMs, desiredSession(preferredSessionId, strongTrigger))
    }

    /** The player's own session, or the mix when that session is unknown or proved to be deaf. */
    private fun desiredSession(preferredSessionId: Int, strong: Boolean): Int = when {
        preferredSessionId > 0 -> if (preferredSessionId == failedSessionId) 0 else preferredSessionId
        // Between two tracks a player has no active session for a moment; the one just heard is still the best guess.
        !strong && verifiedSessionId > 0 -> verifiedSessionId
        else -> 0
    }

    fun onFrame(nowMs: Long, hasSignal: Boolean) {
        if (activeHandle == null) return
        lastCallbackAtMs = nowMs
        if (hasSignal) {
            // The mix plays while the session stays silent: that session is deaf, do not go back to it every check.
            if (boundSessionId == 0 && verifiedSessionId > 0) failedSessionId = verifiedSessionId
            nothingHeard = false
            lastSignalAtMs = nowMs
            silentHoldSinceMs = 0L
            verifiedSessionId = boundSessionId
            quietRecoveryStage = 0
            probingFromFallback = false
            inServerDiedRecovery = false
            autoRetries = 0
            serverDiedAttempts = 0
            state = SpectrumPolicy.CaptureState.LIVE_ACTIVE
            return
        }

        when (state) {
            SpectrumPolicy.CaptureState.PROBING -> {
                val timeout = if (boundSessionId > 0) {
                    SpectrumPolicy.SESSION_PROBE_TIMEOUT_MS
                } else {
                    SpectrumPolicy.MIX_PROBE_TIMEOUT_MS
                }
                if (nowMs - startedAtMs >= timeout) {
                    handleProbeTimeout(nowMs, SpectrumPolicy.REASON_SILENT)
                }
            }
            SpectrumPolicy.CaptureState.LIVE_ACTIVE -> {
                if (lastSignalAtMs > 0L && nowMs - lastSignalAtMs >= SpectrumPolicy.SILENT_HOLD_MS) {
                    silentHoldSinceMs = nowMs
                    state = SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD
                }
            }
            SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD -> {
                if (silentHoldSinceMs <= 0L) silentHoldSinceMs = nowMs
                if (quietRecoveryStage == 0 && nowMs - silentHoldSinceMs >= SpectrumPolicy.SILENT_HOLD_REBIND_MS) {
                    beginVerifiedSilentRecovery(nowMs)
                }
            }
            else -> Unit
        }
    }

    fun onWatchdog(nowMs: Long) {
        if (activeHandle == null) return
        if (state == SpectrumPolicy.CaptureState.PROBING) {
            val timeout = if (boundSessionId > 0) {
                SpectrumPolicy.SESSION_PROBE_TIMEOUT_MS
            } else {
                SpectrumPolicy.MIX_PROBE_TIMEOUT_MS
            }
            if (nowMs - startedAtMs < timeout) return
            handleProbeTimeout(nowMs, SpectrumPolicy.REASON_SILENT)
            return
        }
        if ((state == SpectrumPolicy.CaptureState.LIVE_ACTIVE || state == SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD) &&
            nowMs - maxOf(lastCallbackAtMs, startedAtMs) >= SpectrumPolicy.NO_CALLBACK_TIMEOUT_MS
        ) {
            val prev = boundSessionId
            releaseCurrent()
            if (prev > 0 && !triedMixFallback) {
                failedSessionId = prev
                triedMixFallback = true
                if (!openSingle(nowMs, 0)) enterFallback(nowMs, SpectrumPolicy.REASON_BLOCKED)
            } else {
                enterFallback(nowMs, SpectrumPolicy.REASON_SILENT)
            }
        }
    }

    fun onCaptureError(nowMs: Long) {
        releaseCurrent()
        quietRecoveryStage = 0
        verifiedSessionId = -1
        enterFallback(nowMs, SpectrumPolicy.REASON_BLOCKED)
    }

    fun onServerDied(nowMs: Long): Long {
        releaseCurrent()
        val delay = SpectrumPolicy.serverDiedBackoffMs(serverDiedAttempts++)
        inServerDiedRecovery = true
        probingFromFallback = true
        lastFallbackAtMs = nowMs
        nextRetryAtMs = nowMs + delay
        noneReason = SpectrumPolicy.REASON_SERVER
        state = SpectrumPolicy.CaptureState.FALLBACK_NATIVE
        return delay
    }

    fun stopAll() {
        releaseCurrent()
        resetAllState()
        noneReason = SpectrumPolicy.REASON_IDLE
        state = SpectrumPolicy.CaptureState.STOPPED
    }

    /** Single release path for every Visualizer lifecycle transition. */
    fun releaseCurrent() {
        val current = activeHandle
        activeHandle = null
        boundSessionId = -1
        audioPath = SpectrumPolicy.AudioPath.NONE
        startedAtMs = 0L
        lastCallbackAtMs = 0L
        lastSignalAtMs = 0L
        silentHoldSinceMs = 0L
        if (current != null) runCatching { closeHandle(current) }
    }

    private fun beginVerifiedSilentRecovery(nowMs: Long) {
        val target = if (verifiedSessionId > 0) verifiedSessionId else 0
        quietRecoveryStage = 1
        releaseCurrent()
        if (!openSingle(nowMs, target)) {
            quietRecoveryStage = 0
            verifiedSessionId = -1
            enterFallback(nowMs, SpectrumPolicy.REASON_BLOCKED)
        }
    }

    private fun handleProbeTimeout(nowMs: Long, reason: String) {
        // Verified-song silence recovery: hold -> reopen session once -> try mix once -> settle in LIVE_SILENT_HOLD.
        if (verifiedSessionId >= 0 && quietRecoveryStage == 1) {
            if (verifiedSessionId > 0) {
                quietRecoveryStage = 2
                releaseCurrent()
                if (!openSingle(nowMs, 0)) {
                    settleVerifiedSilentHold(nowMs)
                }
            } else {
                settleVerifiedSilentHold(nowMs)
            }
            return
        }
        if (verifiedSessionId >= 0 && quietRecoveryStage == 2) {
            settleVerifiedSilentHold(nowMs)
            return
        }

        if (boundSessionId > 0 && !triedMixFallback) {
            failedSessionId = boundSessionId
            triedMixFallback = true
            releaseCurrent()
            if (!openSingle(nowMs, 0)) {
                enterFallback(nowMs, SpectrumPolicy.REASON_BLOCKED)
            }
            return
        }
        releaseCurrent()
        enterFallback(nowMs, reason)
    }

    private fun settleVerifiedSilentHold(nowMs: Long) {
        val target = if (verifiedSessionId > 0) verifiedSessionId else 0
        quietRecoveryStage = 3
        releaseCurrent()
        if (openSingle(nowMs, target)) {
            silentHoldSinceMs = nowMs
            state = SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD
        } else {
            quietRecoveryStage = 0
            verifiedSessionId = -1
            enterFallback(nowMs, SpectrumPolicy.REASON_BLOCKED)
        }
    }

    private fun enterFallback(nowMs: Long, reason: String) {
        nothingHeard = true
        noneReason = reason
        lastFallbackAtMs = nowMs
        state = SpectrumPolicy.CaptureState.FALLBACK_NATIVE
        if (inServerDiedRecovery) {
            val delay = SpectrumPolicy.serverDiedBackoffMs(serverDiedAttempts++)
            nextRetryAtMs = nowMs + delay
        } else if (autoRetries < SpectrumPolicy.MAX_AUTO_RETRIES) {
            nextRetryAtMs = nowMs + SpectrumPolicy.AUTO_RETRY_INTERVAL_MS
        } else {
            nextRetryAtMs = Long.MAX_VALUE
        }
    }

    private fun resetFailureState() {
        failedSessionId = -1
        triedMixFallback = false
        autoRetries = 0
        serverDiedAttempts = 0
        inServerDiedRecovery = false
        pendingStrongRetry = false
        lastFallbackAtMs = -1L
        nextRetryAtMs = 0L
    }

    private fun resetAllState() {
        resetFailureState()
        lastTargetSessionId = -1
        verifiedSessionId = -1
        quietRecoveryStage = 0
        probingFromFallback = nothingHeard
    }

    private fun openWithFallback(nowMs: Long, desiredSession: Int) {
        if (desiredSession > 0) {
            if (openSingle(nowMs, desiredSession)) return
            failedSessionId = desiredSession
            triedMixFallback = true
        } else {
            triedMixFallback = true
        }
        if (!openSingle(nowMs, 0)) {
            enterFallback(nowMs, SpectrumPolicy.REASON_BLOCKED)
        }
    }

    private fun openSingle(nowMs: Long, sessionId: Int): Boolean {
        releaseCurrent()
        val handle = runCatching { openHandle(sessionId) }.getOrNull() ?: return false
        activeHandle = handle
        boundSessionId = sessionId
        audioPath = if (sessionId > 0) SpectrumPolicy.AudioPath.SESSION else SpectrumPolicy.AudioPath.MIX
        startedAtMs = nowMs
        lastCallbackAtMs = 0L
        lastSignalAtMs = 0L
        inServerDiedRecovery = false // The audio server answers again; from here on the ordinary retry limit counts.
        state = SpectrumPolicy.CaptureState.PROBING
        return true
    }
}

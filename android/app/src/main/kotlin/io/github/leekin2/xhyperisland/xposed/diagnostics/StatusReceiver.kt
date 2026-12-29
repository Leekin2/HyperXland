package io.github.leekin2.xhyperisland.xposed.diagnostics

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.xposed.OriginalHyperIslandDetector
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.MusicSpectrum
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.OwnIslandGateHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox.XiaomiReplyBoxHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.leekin2.xhyperisland.xposed.utils.safely
import java.util.concurrent.atomic.AtomicBoolean

/** Names shared by the app's status page and the hooked processes. */
internal object StatusContract {
    const val ACTION = "io.github.leekin2.xhyperisland.STATUS"
    const val VERSION_CODE = "versionCode"
    const val BUILD_TIME = "buildTime"
    const val STARTED_AT = "startedAt"
    const val HOOKS = "hooks"
    const val PROBLEMS = "problems"
    const val DECISIONS = "decisions"
    const val GATE_OPEN = "gateOpen"
    const val GATE_HOOKED = "gateHooked"
    const val GATE_DETAIL = "gateDetail"
    const val REPLY_BOX_DETAIL = "replyBoxDetail"
    const val SPECTRUM_ROUTE = "spectrumRoute"
    const val ORIGINAL_STANDBY = "originalStandby"
    const val ORIGINAL_DETECTED = "originalDetected"
}

/**
 * Answers the status page of our own app from inside a hooked process. The answer is only built when
 * asked; there is no timer. Only an app holding our signature permission can ask.
 */
internal object StatusReceiver : BroadcastReceiver() {
    private const val TAG = "HyperIsland[Status]"
    private val started = AtomicBoolean(false)

    fun start() {
        // The log notes when it was created; without this that would be the moment somebody first asks.
        StatusLog.current
        if (started.compareAndSet(false, true)) AppStart.onReady(TAG, ::register)
    }

    private fun register(app: Application) {
        app.registerReceiver(
            this,
            IntentFilter(StatusContract.ACTION),
            IslandDispatchContract.PERM,
            null,
            Context.RECEIVER_EXPORTED,
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        safely(TAG) {
            if (intent.action != StatusContract.ACTION || !isOrderedBroadcast) return@safely
            // Several processes of one app may answer the same question, so each gets its own entry.
            val answers = getResultExtras(true)
            answers.putBundle(Application.getProcessName(), snapshot(context))
            setResultExtras(answers)
            resultCode = Activity.RESULT_OK
        }
    }

    private fun snapshot(context: Context): Bundle = Bundle().apply {
        val log = StatusLog.current
        putInt(StatusContract.VERSION_CODE, BuildConfig.VERSION_CODE)
        putString(StatusContract.BUILD_TIME, BuildConfig.BUILD_TIME)
        putLong(StatusContract.STARTED_AT, log.startedAt)
        putStringArrayList(StatusContract.HOOKS, counted(log.hooks()))
        putStringArrayList(StatusContract.PROBLEMS, counted(log.problems()))
        putBoolean(StatusContract.ORIGINAL_STANDBY, OriginalHyperIslandDetector.isInStandby())
        putBoolean(StatusContract.ORIGINAL_DETECTED, OriginalHyperIslandDetector.isDetected())
        if (OwnIslandGateHook.initialized && !OriginalHyperIslandDetector.isInStandby()) {
            val gate = OwnIslandGateHook.status(context)
            putBoolean(StatusContract.GATE_OPEN, gate.open)
            putBoolean(StatusContract.GATE_HOOKED, gate.hooked)
            putString(StatusContract.GATE_DETAIL, gate.detail)
            putString(StatusContract.REPLY_BOX_DETAIL, XiaomiReplyBoxHook.statusDetail())
            putString(StatusContract.SPECTRUM_ROUTE, MusicSpectrum.audioRoute())
            putStringArrayList(
                StatusContract.DECISIONS,
                log.decisions().mapTo(ArrayList()) {
                    listOf(it.time, it.app, it.kind, it.action, it.reason, it.repeats).joinToString("|")
                },
            )
        }
    }

    private fun counted(entries: Map<String, Int>): ArrayList<String> =
        entries.mapTo(ArrayList()) { (name, count) -> if (count == 1) name else "$name x$count" }
}

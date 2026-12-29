package io.github.leekin2.xhyperisland.compose.service

import android.content.Context
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.OriginalHyperIslandPolicy
import io.github.leekin2.xhyperisland.data.OriginalModuleState
import io.github.leekin2.xhyperisland.data.ProcessStatus

internal data class OriginalModuleObservation(
    val state: OriginalModuleState,
    val detectedInProcess: Boolean,
    val systemUiStandby: Boolean,
)

/**
 * Resolves the real state of the original HyperIsland module from the app process, combining:
 * 1. Android PackageManager (installed & enabled/frozen),
 * 2. Live System UI runtime observation reported by [StatusReceiver],
 * 3. Read-only root snapshot of LSPosed's `modules_config.db` (only when installed & enabled).
 *
 * Syncs the observed LSPosed state back into core preferences (and clears stale manual confirmations
 * when the original module is detected active, frozen, or uninstalled).
 */
internal object OriginalHyperIslandProbe {

    fun inspect(
        context: Context,
        prefs: FlutterPrefsRepository,
        systemUiAnswers: List<ProcessStatus> = emptyList(),
    ): OriginalModuleObservation {
        val appInfo = runCatching {
            context.packageManager.getApplicationInfo(OriginalHyperIslandPolicy.PACKAGE_NAME, 0)
        }.getOrNull()
        val installed = appInfo != null
        val packageEnabled = appInfo?.enabled == true
        val detectedInProcess = systemUiAnswers.any { it.originalDetected }
        val systemUiStandby = systemUiAnswers.any { it.originalStandby }

        val lsposedDbEnabled = if (installed && packageEnabled && !detectedInProcess) {
            LsposedModuleReader.isModuleActiveForTarget(context)
        } else {
            null
        }

        val state = OriginalHyperIslandPolicy.resolveState(
            installed = installed,
            packageEnabled = packageEnabled,
            detectedInProcess = detectedInProcess,
            lsposedDbEnabled = lsposedDbEnabled,
        )

        syncObservedPrefs(prefs, state)

        return OriginalModuleObservation(
            state = state,
            detectedInProcess = detectedInProcess,
            systemUiStandby = systemUiStandby,
        )
    }

    private fun syncObservedPrefs(prefs: FlutterPrefsRepository, state: OriginalModuleState) {
        val stored = prefs.getString(CorePrefKeys.PREF_ORIGINAL_LSPOSED_STATE)
        val targetStored = OriginalHyperIslandPolicy.nextStoredState(stored, state)
        if (stored != targetStored) {
            prefs.putString(CorePrefKeys.PREF_ORIGINAL_LSPOSED_STATE, targetStored)
        }
        if (OriginalHyperIslandPolicy.shouldClearConfirmedOff(state) &&
            prefs.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false)
        ) {
            prefs.putBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false)
        }
    }
}

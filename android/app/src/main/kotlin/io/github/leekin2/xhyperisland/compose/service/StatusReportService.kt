package io.github.leekin2.xhyperisland.compose.service

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.XposedPrefsSyncApp
import io.github.leekin2.xhyperisland.compose.data.ConfigSectionGroups
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.core.CrashGuard
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.ModuleRun
import io.github.leekin2.xhyperisland.data.OriginalHyperIslandPolicy
import io.github.leekin2.xhyperisland.data.ProcessStatus
import io.github.leekin2.xhyperisland.data.ScopePackages
import io.github.leekin2.xhyperisland.data.StatusReport
import io.github.leekin2.xhyperisland.utils.SystemPropertyReader
import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusContract
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Collects the status report on the phone. Nothing leaves the phone unless the user shares it. */
internal object StatusReportService {
    private const val ANSWER_TIMEOUT_MS = 3_000L
    private const val SECOND_QUESTION_MS = 1_500L

    private val otherModules = listOf(
        "HyperIsland" to ScopePackages.ORIGINAL_HYPERISLAND,
        "XApps" to "io.github.leekin2.xapps",
        "HyperCeiler" to "com.sevtinge.hyperceiler",
    )

    internal data class SystemUiProbeResult(
        val run: ModuleRun,
        val original: OriginalModuleObservation,
    )

    /** Asks System UI and resolves original HyperIsland state in one pass without redundant broadcasts. */
    suspend fun probeSystemUi(
        context: Context,
        prefs: FlutterPrefsRepository,
        askSystemUiProcess: Boolean,
    ): SystemUiProbeResult = withContext(Dispatchers.IO) {
        val initialAnswers = if (askSystemUiProcess) ask(context, StatusReport.SYSTEM_UI) else emptyList()
        val observation = OriginalHyperIslandProbe.inspect(context, prefs, initialAnswers)
        val standby = isOriginalStandby(observation, prefs)
        if (!askSystemUiProcess) {
            return@withContext SystemUiProbeResult(run = ModuleRun.UNKNOWN, original = observation)
        }
        if (crashGuardActive(context, prefs)) {
            return@withContext SystemUiProbeResult(run = ModuleRun.UNKNOWN, original = observation)
        }
        val activeAnswer = initialAnswers.firstOrNull { it.decisions != null }
        if (standby) {
            val run = if (activeAnswer != null) {
                ModuleRun.of(activeAnswer, installedAt(context), BuildConfig.VERSION_CODE, BuildConfig.BUILD_TIME)
            } else {
                ModuleRun.NOT_STARTED
            }
            return@withContext SystemUiProbeResult(run = run, original = observation)
        }
        val finalAnswers = if (activeAnswer != null || initialAnswers.any { it.originalStandby }) {
            initialAnswers
        } else {
            delay(SECOND_QUESTION_MS)
            ask(context, StatusReport.SYSTEM_UI)
        }
        val finalObservation = if (finalAnswers !== initialAnswers && finalAnswers.any { it.originalDetected }) {
            OriginalHyperIslandProbe.inspect(context, prefs, finalAnswers)
        } else {
            observation
        }
        val finalActive = finalAnswers.firstOrNull { it.decisions != null }
        val run = ModuleRun.of(finalActive, installedAt(context), BuildConfig.VERSION_CODE, BuildConfig.BUILD_TIME)
        SystemUiProbeResult(run = run, original = finalObservation)
    }

    /** Asks only System UI. While it starts it cannot answer for a moment, so silence is asked twice. */
    suspend fun moduleRun(context: Context, prefs: FlutterPrefsRepository): ModuleRun =
        probeSystemUi(context, prefs, askSystemUiProcess = true).run

    suspend fun create(context: Context, prefs: FlutterPrefsRepository): StatusReport = withContext(Dispatchers.IO) {
        val connected = XposedPrefsSyncApp.awaitReady()
        val framework = if (connected) {
            runCatching { (context.applicationContext as XposedPrefsSyncApp).getFrameworkInfo() }.getOrNull()
        } else {
            null
        }
        val scope = framework?.let { (it["scope"] as? List<*>)?.filterIsInstance<String>().orEmpty() }
        val asked = scope.orEmpty().filter { it != context.packageName && ScopePackages.isInstalled(context, it) }
        val processes = coroutineScope {
            (asked + StatusReport.SYSTEM_UI).distinct()
                .map { packageName -> async { packageName to ask(context, packageName) } }
                .awaitAll()
                .toMap()
        }
        val defaults = prefs.defaultConfigSettings()
        val systemUiAnswers = processes[StatusReport.SYSTEM_UI].orEmpty()
        val originalObservation = OriginalHyperIslandProbe.inspect(context, prefs, systemUiAnswers)
        val originalStandby = isOriginalStandby(originalObservation, prefs)
        StatusReport(
            createdAt = System.currentTimeMillis(),
            installedAt = installedAt(context),
            phoneStartedAt = System.currentTimeMillis() - SystemClock.elapsedRealtime(),
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            buildTime = BuildConfig.BUILD_TIME,
            framework = framework?.let { "${it["frameworkName"]} ${it["frameworkVersion"]} (${it["frameworkVersionCode"]})" }
                .orEmpty(),
            apiVersion = (framework?.get("apiVersion") as? Number)?.toInt() ?: 0,
            // Needs root, so it is only asked when the module is on and System UI stays silent all the same.
            lsposedSafeMode = when {
                systemUiAnswers.isNotEmpty() -> false
                StatusReport.SYSTEM_UI in scope.orEmpty() -> RestartScopeService.lsposedSafeMode()
                else -> null
            },
            scope = scope,
            device = device(context),
            focusProtocol = Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0),
            chosenApps = prefs.enabledAppCount(),
            messageIslandTimeoutSecs = defaults.timeout,
            messageIslandScroll = defaults.marquee,
            messageIslandHideAfterScroll = defaults.marqueeAutoHide,
            enabledSettings = enabledSettings(prefs),
            otherModules = otherModules.map { (name, packageName) -> name to version(context, packageName) },
            originalStandby = originalStandby,
            originalState = originalObservation.state,
            originalDetectedInProcess = originalObservation.detectedInProcess,
            crashGuardActive = crashGuardActive(context, prefs),
            processes = processes,
        )
    }

    private fun device(context: Context): List<Pair<String, String>> = listOf(
        "Model" to "${Build.MODEL} (${SystemPropertyReader.get("ro.product.marketname").ifBlank { "-" }})",
        "Device" to SystemPropertyReader.get("ro.product.mod_device").ifBlank { Build.DEVICE },
        "HyperOS" to "${SystemPropertyReader.get("ro.mi.os.version.name").ifBlank { "-" }}, ${Build.VERSION.INCREMENTAL}",
        "Region" to SystemPropertyReader.get("ro.miui.region"),
        "Android" to "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})",
        "Language" to Locale.getDefault().toLanguageTag(),
        "System UI" to version(context, StatusReport.SYSTEM_UI).orEmpty(),
        "System UI plugin" to version(context, "miui.systemui.plugin").orEmpty(),
    )

    private fun installedAt(context: Context): Long =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)

    private fun version(context: Context, packageName: String): String? = runCatching {
        val info = context.packageManager.getPackageInfo(packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrNull()

    private fun isOriginalStandby(
        observation: OriginalModuleObservation,
        prefs: FlutterPrefsRepository,
    ): Boolean = OriginalHyperIslandPolicy.shouldStandby(
        state = observation.state,
        runWithOriginal = prefs.getBoolean(CorePrefKeys.PREF_RUN_WITH_ORIGINAL, false),
        confirmedOff = prefs.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false),
    )

    private fun crashGuardActive(context: Context, prefs: FlutterPrefsRepository): Boolean = runCatching {
        CrashGuard.isActive(
            trippedAt = Settings.Global.getString(context.contentResolver, CrashGuard.GLOBAL_KEY)?.toLongOrNull() ?: 0L,
            resetAt = prefs.getLong(CorePrefKeys.PREF_GUARD_RESET_AT, 0L),
            installedAt = installedAt(context),
        )
    }.getOrDefault(false)

    /** Only keys written in our own code; keys made from package names never get here. */
    private fun enabledSettings(prefs: FlutterPrefsRepository): List<String> =
        ConfigSectionGroups.flatMap { it.allExactKeys }.distinct().filter { key ->
            runCatching { prefs.getBoolean(key, false) }.getOrDefault(false)
        }

    private suspend fun ask(context: Context, packageName: String): List<ProcessStatus> {
        val answers = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
            suspendCancellableCoroutine<Bundle?> { continuation ->
                val result = object : BroadcastReceiver() {
                    override fun onReceive(receiverContext: Context, intent: Intent) {
                        val extras = if (resultCode == Activity.RESULT_OK) getResultExtras(false) else null
                        if (continuation.isActive) continuation.resume(extras)
                    }
                }
                context.sendOrderedBroadcast(
                    Intent(StatusContract.ACTION).setPackage(packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                    null,
                    result,
                    Handler(Looper.getMainLooper()),
                    Activity.RESULT_CANCELED,
                    null,
                    null,
                )
            }
        } ?: return emptyList()
        return answers.keySet().sorted().mapNotNull { process ->
            answers.getBundle(process)?.let { toStatus(process, it) }
        }
    }

    private fun toStatus(process: String, answer: Bundle) = ProcessStatus(
        process = process,
        versionCode = answer.getInt(StatusContract.VERSION_CODE),
        buildTime = answer.getString(StatusContract.BUILD_TIME).orEmpty(),
        startedAt = answer.getLong(StatusContract.STARTED_AT),
        hooks = answer.getStringArrayList(StatusContract.HOOKS).orEmpty(),
        problems = answer.getStringArrayList(StatusContract.PROBLEMS).orEmpty(),
        decisions = answer.getStringArrayList(StatusContract.DECISIONS),
        gateOpen = answer.getBoolean(StatusContract.GATE_OPEN),
        gateHooked = answer.getBoolean(StatusContract.GATE_HOOKED),
        gateDetail = answer.getString(StatusContract.GATE_DETAIL).orEmpty(),
        replyBoxDetail = answer.getString(StatusContract.REPLY_BOX_DETAIL).orEmpty(),
        spectrumRoute = answer.getString(StatusContract.SPECTRUM_ROUTE).orEmpty(),
        originalStandby = answer.getBoolean(StatusContract.ORIGINAL_STANDBY),
        originalDetected = answer.getBoolean(StatusContract.ORIGINAL_DETECTED),
    )
}

package io.github.leekin2.xhyperisland.compose.page.home

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import io.github.leekin2.xhyperisland.XposedPrefsSyncApp
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledAppsRepository
import io.github.leekin2.xhyperisland.compose.service.HomeSystemInfo
import io.github.leekin2.xhyperisland.compose.service.StatusReportService
import io.github.leekin2.xhyperisland.compose.service.SystemInfoProvider
import io.github.leekin2.xhyperisland.core.CrashGuard
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.ModuleRun
import io.github.leekin2.xhyperisland.data.OriginalHyperIslandPolicy
import io.github.leekin2.xhyperisland.data.OriginalModuleState
import io.github.leekin2.xhyperisland.data.ScopePackages
import io.github.leekin2.xhyperisland.utils.DevelopmentEnvironmentInfoProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ModuleState(
    val active: Boolean,
    val serviceConnected: Boolean = false,
    val framework: String = "",
    val frameworkVersion: String = "",
    val frameworkVersionCode: Int = 0,
    val apiVersion: Int = 0,
    val hasSystemUiScope: Boolean = false,
    val run: ModuleRun = ModuleRun.UNKNOWN,
)

internal enum class HomeStatusKind {
    Unknown,
    Working,
    Standby,
    Inactive,
}

internal enum class HomeAlertKind {
    LsposedUnavailable,
    VersionUnsupported,
    SystemUiScopeMissing,
    CrashGuard,
    SystemNotSupported,
    OriginalHyperIsland,
    OriginalHyperIslandUnknown,
    OriginalHyperIslandDisabled,
    ModuleNotStarted,
    OldVersionRunning,
    Android15Limited,
}

internal enum class HomeAlertAction {
    RestartSystemUi,
    RetryCrashGuard,
    ImportOriginal,
    StartWithoutOriginal,
}

internal data class HomeAlertModel(
    val kind: HomeAlertKind,
    val action: HomeAlertAction? = null,
)

internal data class HomeStatusInput(
    val status: ModuleState?,
    val info: HomeSystemInfo?,
    val crashGuardActive: Boolean,
    val originalState: OriginalModuleState,
    val runWithOriginal: Boolean,
    val originalConfirmedOff: Boolean = false,
)

internal data class HomeStatusDecision(
    val kind: HomeStatusKind,
    val showTestAction: Boolean,
    val alert: HomeAlertModel?,
)

internal data class HomeAppsPreview(
    val count: Int,
    val previewPackages: List<String>,
)

/** Pure decision for the home stage status line and single alert card. */
internal fun decideHomeStatus(input: HomeStatusInput): HomeStatusDecision {
    val status = input.status
    val info = input.info
    if (status == null || info == null) {
        return HomeStatusDecision(
            kind = HomeStatusKind.Unknown,
            showTestAction = false,
            alert = null,
        )
    }
    val onStandby = OriginalHyperIslandPolicy.shouldStandby(
        state = input.originalState,
        runWithOriginal = input.runWithOriginal,
        confirmedOff = input.originalConfirmedOff,
    )
    val alert = when {
        !status.serviceConnected -> HomeAlertModel(
            kind = HomeAlertKind.LsposedUnavailable,
            action = HomeAlertAction.RestartSystemUi,
        )
        status.apiVersion < HOME_MIN_SUPPORTED_API -> HomeAlertModel(
            kind = HomeAlertKind.VersionUnsupported,
        )
        !status.hasSystemUiScope -> HomeAlertModel(
            kind = HomeAlertKind.SystemUiScopeMissing,
            action = HomeAlertAction.RestartSystemUi,
        )
        input.crashGuardActive -> HomeAlertModel(
            kind = HomeAlertKind.CrashGuard,
            action = HomeAlertAction.RetryCrashGuard,
        )
        info.focusProtocolVersion < HOME_REQUIRED_FOCUS_PROTOCOL -> HomeAlertModel(
            kind = HomeAlertKind.SystemNotSupported,
        )
        onStandby && input.originalState == OriginalModuleState.UNKNOWN -> HomeAlertModel(
            kind = HomeAlertKind.OriginalHyperIslandUnknown,
            action = HomeAlertAction.StartWithoutOriginal,
        )
        onStandby -> HomeAlertModel(
            kind = HomeAlertKind.OriginalHyperIsland,
            action = HomeAlertAction.ImportOriginal,
        )
        status.run == ModuleRun.NOT_STARTED -> HomeAlertModel(
            kind = HomeAlertKind.ModuleNotStarted,
            action = HomeAlertAction.RestartSystemUi,
        )
        status.run == ModuleRun.OLD_VERSION -> HomeAlertModel(
            kind = HomeAlertKind.OldVersionRunning,
            action = HomeAlertAction.RestartSystemUi,
        )
        input.originalState == OriginalModuleState.LSPOSED_DISABLED -> HomeAlertModel(
            kind = HomeAlertKind.OriginalHyperIslandDisabled,
        )
        info.androidSdkVersion == HOME_ANDROID_15_SDK -> HomeAlertModel(
            kind = HomeAlertKind.Android15Limited,
        )
        else -> null
    }
    val kind = when {
        !status.active || info.focusProtocolVersion < HOME_REQUIRED_FOCUS_PROTOCOL -> HomeStatusKind.Inactive
        input.crashGuardActive || onStandby -> HomeStatusKind.Standby
        status.run == ModuleRun.NOT_STARTED -> HomeStatusKind.Inactive
        else -> HomeStatusKind.Working
    }
    return HomeStatusDecision(
        kind = kind,
        showTestAction = kind == HomeStatusKind.Working,
        alert = alert,
    )
}

/** Filters enabled packages against installed apps so uninstalled packages are neither counted nor shown. */
internal fun buildHomeAppsPreview(
    enabledPackages: Set<String>,
    installedOrderedPackages: List<String>,
    selfPackageName: String,
    excludedPackages: Set<String>,
    maxIcons: Int = HOME_MAX_PREVIEW_ICONS,
): HomeAppsPreview {
    if (enabledPackages.isEmpty() || installedOrderedPackages.isEmpty()) {
        return HomeAppsPreview(count = 0, previewPackages = emptyList())
    }
    val valid = installedOrderedPackages.filter { pkg ->
        pkg != selfPackageName && pkg !in excludedPackages && pkg in enabledPackages
    }
    return HomeAppsPreview(
        count = valid.size,
        previewPackages = valid.take(maxIcons),
    )
}

internal fun isDownloadsRowVisible(downloadsInstalled: Boolean): Boolean = downloadsInstalled

internal enum class HomeMessageStay {
    Short,
    Normal,
    KeepUntilRead,
    Custom,
}

internal enum class HomeTimeoutSlot {
    Short5,
    Normal10,
    Custom,
    KeepUntilRead,
}

internal fun resolveHomeMessageStay(timeoutSecs: Long, keepUntilRead: Boolean): HomeMessageStay = when {
    keepUntilRead -> HomeMessageStay.KeepUntilRead
    timeoutSecs == 5L -> HomeMessageStay.Short
    timeoutSecs == 10L -> HomeMessageStay.Normal
    else -> HomeMessageStay.Custom
}

internal fun resolveHomeTimeoutSlot(timeoutSecs: Long, keepUntilRead: Boolean): HomeTimeoutSlot = when {
    keepUntilRead -> HomeTimeoutSlot.KeepUntilRead
    timeoutSecs == 5L -> HomeTimeoutSlot.Short5
    timeoutSecs == 10L -> HomeTimeoutSlot.Normal10
    else -> HomeTimeoutSlot.Custom
}

internal fun isCustomHomeTimeout(timeoutSecs: Long): Boolean = timeoutSecs != 5L && timeoutSecs != 10L

@Stable
internal class HomeOverviewState(private val prefs: FlutterPrefsRepository) {
    var status by mutableStateOf<ModuleState?>(null)
        private set
    var systemInfo by mutableStateOf<HomeSystemInfo?>(null)
        private set
    var appsPreview by mutableStateOf(HomeAppsPreview(count = 0, previewPackages = emptyList()))
        private set
    var appIcons by mutableStateOf<Map<String, ImageBitmap?>>(emptyMap())
        private set
    var islandReplyEnabled by mutableStateOf(prefs.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false))
        private set
    var copyCodeEnabled by mutableStateOf(prefs.getBoolean(CorePrefKeys.PREF_COPY_CODE, false))
        private set
    var recentMessagesEnabled by mutableStateOf(prefs.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false))
        private set
    var downloadsEnabled by mutableStateOf(DOWNLOAD_MANAGER_PACKAGE in prefs.enabledPackages())
        private set
    var defaultTimeoutSecs by mutableStateOf(prefs.getLong(PREF_DEFAULT_TIMEOUT, 5L))
        private set
    var keepUntilReadEnabled by mutableStateOf(prefs.getBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, false))
        private set
    var downloadsInstalled by mutableStateOf(false)
        private set
    var runWithOriginal by mutableStateOf(prefs.getBoolean(CorePrefKeys.PREF_RUN_WITH_ORIGINAL, false))
        private set
    var originalConfirmedOff by mutableStateOf(prefs.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false))
        private set
    var originalHyperIslandState by mutableStateOf(OriginalModuleState.NOT_INSTALLED)
        private set
    var crashGuardActive by mutableStateOf(false)
        private set
    var whitelistRevision by mutableIntStateOf(0)
        private set

    private val refreshMutex = Mutex()
    private val appsMutex = Mutex()

    fun updateIslandReply(enabled: Boolean) {
        islandReplyEnabled = enabled
        prefs.putBoolean(CorePrefKeys.PREF_ISLAND_REPLY, enabled)
    }

    fun updateCopyCode(enabled: Boolean) {
        copyCodeEnabled = enabled
        prefs.putBoolean(CorePrefKeys.PREF_COPY_CODE, enabled)
    }

    fun updateRecentMessages(enabled: Boolean) {
        recentMessagesEnabled = enabled
        prefs.putBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, enabled)
    }

    fun updateKeepUntilRead(enabled: Boolean) {
        keepUntilReadEnabled = enabled
        prefs.putBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, enabled)
    }

    fun updateTimeoutSeconds(seconds: Long) {
        val clamped = seconds.coerceAtLeast(1L)
        defaultTimeoutSecs = clamped
        keepUntilReadEnabled = false
        prefs.putLong(PREF_DEFAULT_TIMEOUT, clamped)
        prefs.putBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, false)
    }

    fun updateDownloads(enabled: Boolean) {
        downloadsEnabled = enabled
        prefs.setAppEnabled(DOWNLOAD_MANAGER_PACKAGE, enabled)
    }

    fun updateMessageStay(choice: HomeMessageStay) {
        when (choice) {
            HomeMessageStay.Short -> {
                defaultTimeoutSecs = 5L
                keepUntilReadEnabled = false
                prefs.putLong(PREF_DEFAULT_TIMEOUT, 5L)
                prefs.putBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, false)
            }
            HomeMessageStay.Normal -> {
                defaultTimeoutSecs = 10L
                keepUntilReadEnabled = false
                prefs.putLong(PREF_DEFAULT_TIMEOUT, 10L)
                prefs.putBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, false)
            }
            HomeMessageStay.KeepUntilRead -> {
                keepUntilReadEnabled = true
                prefs.putBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, true)
            }
            HomeMessageStay.Custom -> Unit
        }
    }

    fun resetCrashGuard() {
        prefs.putLong(CorePrefKeys.PREF_GUARD_RESET_AT, System.currentTimeMillis())
        crashGuardActive = false
        // The running System UI skipped every hook; the module comes back only after its restart.
        status = status?.copy(run = ModuleRun.NOT_STARTED)
    }

    fun confirmOriginalOff() {
        prefs.putBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, true)
        originalConfirmedOff = true
        // The running System UI stayed on standby while LSPosed status was unknown; restart activates it.
        if (status?.run != ModuleRun.RUNNING) {
            status = status?.copy(run = ModuleRun.NOT_STARTED)
        }
    }

    fun onPreferenceChanged(key: String) {
        when (key) {
            PREF_GENERIC_WHITELIST -> {
                downloadsEnabled = DOWNLOAD_MANAGER_PACKAGE in prefs.enabledPackages()
                whitelistRevision++
            }
            CorePrefKeys.PREF_ISLAND_REPLY -> {
                islandReplyEnabled = prefs.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)
            }
            CorePrefKeys.PREF_COPY_CODE -> {
                copyCodeEnabled = prefs.getBoolean(CorePrefKeys.PREF_COPY_CODE, false)
            }
            CorePrefKeys.PREF_RECENT_MESSAGES -> {
                recentMessagesEnabled = prefs.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false)
            }
            CorePrefKeys.PREF_RUN_WITH_ORIGINAL -> {
                runWithOriginal = prefs.getBoolean(CorePrefKeys.PREF_RUN_WITH_ORIGINAL, false)
            }
            CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF -> {
                originalConfirmedOff = prefs.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false)
            }
            PREF_DEFAULT_TIMEOUT -> {
                defaultTimeoutSecs = prefs.getLong(PREF_DEFAULT_TIMEOUT, 5L)
            }
            PREF_DEFAULT_KEEP_UNTIL_READ -> {
                keepUntilReadEnabled = prefs.getBoolean(PREF_DEFAULT_KEEP_UNTIL_READ, false)
            }
        }
    }

    suspend fun refreshApps(context: Context) = appsMutex.withLock {
        val repo = InstalledAppsRepository(context.applicationContext)
        val enabled = prefs.enabledPackages()
        val preview = withContext(Dispatchers.IO) {
            val cached = repo.cachedApps()
            val apps = if (cached.isNotEmpty()) cached else runCatching { repo.load(false) }.getOrDefault(emptyList())
            val orderedPackages = if (apps.isNotEmpty()) {
                apps.map { it.packageName }
            } else {
                enabled.filter { ScopePackages.isInstalled(context, it) }.sorted()
            }
            buildHomeAppsPreview(
                enabledPackages = enabled,
                installedOrderedPackages = orderedPackages,
                selfPackageName = context.packageName,
                excludedPackages = InstalledAppsRepository.EXCLUDED_PACKAGES,
            )
        }
        appsPreview = preview
        // Populate already-cached icons synchronously, then decode missing icons off the main thread.
        val cachedIcons = preview.previewPackages.associateWith { repo.cachedIcon(it) }
        appIcons = cachedIcons
        if (preview.previewPackages.any { cachedIcons[it] == null }) {
            val loadedIcons = withContext(Dispatchers.IO) {
                preview.previewPackages.associateWith { pkg -> cachedIcons[pkg] ?: repo.loadIcon(pkg) }
            }
            appIcons = loadedIcons
        }
    }

    private data class RefreshResult(
        val info: HomeSystemInfo,
        val status: ModuleState,
        val originalState: OriginalModuleState,
        val originalConfirmedOff: Boolean,
        val crashGuardActive: Boolean,
        val downloadsInstalled: Boolean,
    )

    suspend fun refresh(context: Context) = refreshMutex.withLock {
        coroutineScope {
            // Reading the app list takes a while on the first start; the status line must not wait for it.
            launch { refreshApps(context) }
            refreshStatus(context)
        }
    }

    private suspend fun refreshStatus(context: Context) {
        val refreshed = withContext(Dispatchers.IO) {
            val info = SystemInfoProvider.load(context)
            val downloadsPresent = ScopePackages.isInstalled(context, DOWNLOAD_MANAGER_PACKAGE)
            val guardTrippedAt = runCatching {
                Settings.Global.getString(context.contentResolver, CrashGuard.GLOBAL_KEY)?.toLongOrNull()
            }.getOrNull() ?: 0L
            val guardResetAt = prefs.getLong(CorePrefKeys.PREF_GUARD_RESET_AT, 0L)
            val installedAt = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)
            val guardActive = CrashGuard.isActive(guardTrippedAt, guardResetAt, installedAt)
            val connected = XposedPrefsSyncApp.awaitReady()
            if (!connected) {
                val probe = StatusReportService.probeSystemUi(context, prefs, askSystemUiProcess = false)
                return@withContext RefreshResult(
                    info = info,
                    status = ModuleState(active = false),
                    originalState = probe.original.state,
                    originalConfirmedOff = prefs.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false),
                    crashGuardActive = guardActive,
                    downloadsInstalled = downloadsPresent,
                )
            }
            val app = context.applicationContext as XposedPrefsSyncApp
            val frameworkInfo = runCatching { app.getFrameworkInfo() }.getOrDefault(emptyMap())
            val apiVersion = (frameworkInfo["apiVersion"] as? Number)?.toInt() ?: 0
            val scopePackages = (frameworkInfo["scope"] as? List<*>)
                ?.filterIsInstance<String>()
                .orEmpty()
            val hasSystemUiScope = HOME_SYSTEM_UI_PACKAGE in scopePackages
            val probe = StatusReportService.probeSystemUi(context, prefs, askSystemUiProcess = hasSystemUiScope)
            RefreshResult(
                info = info,
                status = ModuleState(
                    active = apiVersion >= HOME_MIN_SUPPORTED_API && hasSystemUiScope,
                    serviceConnected = true,
                    framework = frameworkInfo["frameworkName"]?.toString().orEmpty(),
                    frameworkVersion = frameworkInfo["frameworkVersion"]?.toString().orEmpty(),
                    frameworkVersionCode = (frameworkInfo["frameworkVersionCode"] as? Number)?.toInt() ?: 0,
                    apiVersion = apiVersion,
                    hasSystemUiScope = hasSystemUiScope,
                    run = probe.run,
                ),
                originalState = probe.original.state,
                originalConfirmedOff = prefs.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false),
                crashGuardActive = guardActive,
                downloadsInstalled = downloadsPresent,
            )
        }
        systemInfo = refreshed.info
        status = refreshed.status
        originalHyperIslandState = refreshed.originalState
        originalConfirmedOff = refreshed.originalConfirmedOff
        crashGuardActive = refreshed.crashGuardActive
        downloadsInstalled = refreshed.downloadsInstalled
    }
}

@Composable
internal fun rememberHomeOverviewState(prefs: FlutterPrefsRepository): HomeOverviewState {
    val state = remember(prefs) { HomeOverviewState(prefs) }
    DisposableEffect(prefs, state) {
        val removeListener = prefs.addChangeListener(state::onPreferenceChanged)
        onDispose(removeListener)
    }
    return state
}

internal const val HOME_SYSTEM_UI_PACKAGE = "com.android.systemui"
internal const val DOWNLOAD_MANAGER_PACKAGE = "com.android.providers.downloads"
internal const val HOME_MIN_SUPPORTED_API = DevelopmentEnvironmentInfoProvider.MIN_SUPPORTED_API
internal const val HOME_REQUIRED_FOCUS_PROTOCOL = 3
internal const val HOME_ANDROID_15_SDK = 35
internal const val HOME_MAX_PREVIEW_ICONS = 4
private const val PREF_GENERIC_WHITELIST = "pref_generic_whitelist"
private const val PREF_DEFAULT_TIMEOUT = "pref_default_timeout"
private const val PREF_DEFAULT_KEEP_UNTIL_READ = "pref_default_keep_until_read"

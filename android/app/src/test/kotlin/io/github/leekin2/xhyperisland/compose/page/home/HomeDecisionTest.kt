package io.github.leekin2.xhyperisland.compose.page.home

import io.github.leekin2.xhyperisland.compose.service.HomeSystemInfo
import io.github.leekin2.xhyperisland.data.ModuleRun
import io.github.leekin2.xhyperisland.data.OriginalModuleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDecisionTest {

    private fun readyStatus() = ModuleState(
        active = true,
        serviceConnected = true,
        framework = "LSPosed",
        frameworkVersion = "1.9",
        frameworkVersionCode = 7000,
        apiVersion = HOME_MIN_SUPPORTED_API,
        hasSystemUiScope = true,
    )

    private fun readyInfo(
        focusProtocol: Int = HOME_REQUIRED_FOCUS_PROTOCOL,
        sdk: Int = 36,
    ) = HomeSystemInfo(
        systemVersion = "OS3.0",
        appVersion = "0.1.0",
        appVersionCode = 1,
        deviceModel = "Model",
        focusProtocolVersion = focusProtocol,
        androidSdkVersion = sdk,
    )

    @Test
    fun unknownWhileLoadingStatusOrSystemInfo() {
        val noStatus = decideHomeStatus(
            HomeStatusInput(null, readyInfo(), false, OriginalModuleState.NOT_INSTALLED, false),
        )
        assertEquals(HomeStatusKind.Unknown, noStatus.kind)
        assertFalse(noStatus.showTestAction)
        assertNull(noStatus.alert)

        val noInfo = decideHomeStatus(
            HomeStatusInput(readyStatus(), null, false, OriginalModuleState.NOT_INSTALLED, false),
        )
        assertEquals(HomeStatusKind.Unknown, noInfo.kind)
        assertFalse(noInfo.showTestAction)
        assertNull(noInfo.alert)
    }

    @Test
    fun workingWhenHealthy() {
        val result = decideHomeStatus(
            HomeStatusInput(readyStatus(), readyInfo(), false, OriginalModuleState.NOT_INSTALLED, false),
        )
        assertEquals(HomeStatusKind.Working, result.kind)
        assertTrue(result.showTestAction)
        assertNull(result.alert)
    }

    @Test
    fun aModuleThatHasNotStartedIsNeverCalledWorking() {
        val silent = decideHomeStatus(
            HomeStatusInput(
                readyStatus().copy(run = ModuleRun.NOT_STARTED),
                readyInfo(),
                false,
                OriginalModuleState.NOT_INSTALLED,
                false,
            ),
        )
        assertEquals(HomeStatusKind.Inactive, silent.kind)
        assertFalse(silent.showTestAction)
        assertEquals(HomeAlertKind.ModuleNotStarted, silent.alert?.kind)
        assertEquals(HomeAlertAction.RestartSystemUi, silent.alert?.action)
    }

    @Test
    fun anUpdateThatStillNeedsARestartKeepsWorkingButSaysSo() {
        val old = decideHomeStatus(
            HomeStatusInput(
                readyStatus().copy(run = ModuleRun.OLD_VERSION),
                readyInfo(),
                false,
                OriginalModuleState.NOT_INSTALLED,
                false,
            ),
        )
        assertEquals(HomeStatusKind.Working, old.kind)
        assertEquals(HomeAlertKind.OldVersionRunning, old.alert?.kind)
        assertEquals(HomeAlertAction.RestartSystemUi, old.alert?.action)
    }

    @Test
    fun aRestartIsNotSuggestedWhereItWouldNotHelp() {
        val status = readyStatus().copy(run = ModuleRun.NOT_STARTED)
        val guard = decideHomeStatus(HomeStatusInput(status, readyInfo(), true, OriginalModuleState.NOT_INSTALLED, false))
        assertEquals(HomeAlertKind.CrashGuard, guard.alert?.kind)
        val original = decideHomeStatus(HomeStatusInput(status, readyInfo(), false, OriginalModuleState.LSPOSED_ENABLED, false))
        assertEquals(HomeAlertKind.OriginalHyperIsland, original.alert?.kind)
        val unknown = decideHomeStatus(HomeStatusInput(status, readyInfo(), false, OriginalModuleState.UNKNOWN, false))
        assertEquals(HomeAlertKind.OriginalHyperIslandUnknown, unknown.alert?.kind)
        val unsupported = decideHomeStatus(
            HomeStatusInput(status, readyInfo(focusProtocol = 2), false, OriginalModuleState.NOT_INSTALLED, false),
        )
        assertEquals(HomeAlertKind.SystemNotSupported, unsupported.alert?.kind)
    }

    @Test
    fun lsposedUnavailableTakesTopPriorityWithRestartAction() {
        val result = decideHomeStatus(
            HomeStatusInput(
                status = ModuleState(active = false, serviceConnected = false),
                info = readyInfo(focusProtocol = 0, sdk = HOME_ANDROID_15_SDK),
                crashGuardActive = true,
                originalState = OriginalModuleState.LSPOSED_ENABLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Inactive, result.kind)
        assertFalse(result.showTestAction)
        assertEquals(HomeAlertKind.LsposedUnavailable, result.alert?.kind)
        assertEquals(HomeAlertAction.RestartSystemUi, result.alert?.action)
    }

    @Test
    fun unsupportedApiShowsVersionAlertWithoutAction() {
        val result = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(active = false, apiVersion = HOME_MIN_SUPPORTED_API - 1),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.NOT_INSTALLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Inactive, result.kind)
        assertEquals(HomeAlertKind.VersionUnsupported, result.alert?.kind)
        assertNull(result.alert?.action)
    }

    @Test
    fun missingSystemUiScopeShowsRestartAction() {
        val result = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(active = false, hasSystemUiScope = false),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.NOT_INSTALLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Inactive, result.kind)
        assertEquals(HomeAlertKind.SystemUiScopeMissing, result.alert?.kind)
        assertEquals(HomeAlertAction.RestartSystemUi, result.alert?.action)
    }

    @Test
    fun crashGuardSetsStandbyWithRetryAction() {
        val result = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus(),
                info = readyInfo(),
                crashGuardActive = true,
                originalState = OriginalModuleState.LSPOSED_ENABLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Standby, result.kind)
        assertFalse(result.showTestAction)
        assertEquals(HomeAlertKind.CrashGuard, result.alert?.kind)
        assertEquals(HomeAlertAction.RetryCrashGuard, result.alert?.action)
    }

    @Test
    fun lowFocusProtocolSetsInactiveWithSystemNotSupportedAlert() {
        val result = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus(),
                info = readyInfo(focusProtocol = 2),
                crashGuardActive = false,
                originalState = OriginalModuleState.LSPOSED_ENABLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Inactive, result.kind)
        assertFalse(result.showTestAction)
        assertEquals(HomeAlertKind.SystemNotSupported, result.alert?.kind)
        assertNull(result.alert?.action)
    }

    @Test
    fun originalHyperIslandHandlesAllFiveStatesAndOneTapStart() {
        val activeStandby = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus(),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.LSPOSED_ENABLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Standby, activeStandby.kind)
        assertFalse(activeStandby.showTestAction)
        assertEquals(HomeAlertKind.OriginalHyperIsland, activeStandby.alert?.kind)
        assertEquals(HomeAlertAction.ImportOriginal, activeStandby.alert?.action)

        // Confirmed-off must NOT bypass a confirmed active original module.
        val activeIgnoresStaleConfirm = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus(),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.LSPOSED_ENABLED,
                runWithOriginal = false,
                originalConfirmedOff = true,
            ),
        )
        assertEquals(HomeStatusKind.Standby, activeIgnoresStaleConfirm.kind)
        assertEquals(HomeAlertKind.OriginalHyperIsland, activeIgnoresStaleConfirm.alert?.kind)

        val override = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus(),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.LSPOSED_ENABLED,
                runWithOriginal = true,
            ),
        )
        assertEquals(HomeStatusKind.Working, override.kind)
        assertTrue(override.showTestAction)
        assertNull(override.alert)

        // Installed but off in LSPosed -> works normally and reports the real state.
        val disabledInLsposed = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(run = ModuleRun.RUNNING),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.LSPOSED_DISABLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Working, disabledInLsposed.kind)
        assertTrue(disabledInLsposed.showTestAction)
        assertEquals(HomeAlertKind.OriginalHyperIslandDisabled, disabledInLsposed.alert?.kind)
        assertNull(disabledInLsposed.alert?.action)

        // Frozen package -> works normally with no alert.
        val frozen = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(run = ModuleRun.RUNNING),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.PACKAGE_DISABLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Working, frozen.kind)
        assertNull(frozen.alert)

        // Unknown LSPosed state -> standby with one-tap start action.
        val unknownStandby = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(run = ModuleRun.NOT_STARTED),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.UNKNOWN,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Standby, unknownStandby.kind)
        assertFalse(unknownStandby.showTestAction)
        assertEquals(HomeAlertKind.OriginalHyperIslandUnknown, unknownStandby.alert?.kind)
        assertEquals(HomeAlertAction.StartWithoutOriginal, unknownStandby.alert?.action)

        // After tapping the one-tap action while System UI hasn't restarted yet -> shows Restart System UI.
        val afterOneTap = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(run = ModuleRun.NOT_STARTED),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.UNKNOWN,
                runWithOriginal = false,
                originalConfirmedOff = true,
            ),
        )
        assertEquals(HomeStatusKind.Inactive, afterOneTap.kind)
        assertEquals(HomeAlertKind.ModuleNotStarted, afterOneTap.alert?.kind)
        assertEquals(HomeAlertAction.RestartSystemUi, afterOneTap.alert?.action)

        // After System UI restarts -> working normally.
        val afterRestart = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus().copy(run = ModuleRun.RUNNING),
                info = readyInfo(),
                crashGuardActive = false,
                originalState = OriginalModuleState.UNKNOWN,
                runWithOriginal = false,
                originalConfirmedOff = true,
            ),
        )
        assertEquals(HomeStatusKind.Working, afterRestart.kind)
        assertTrue(afterRestart.showTestAction)
        assertNull(afterRestart.alert)
    }

    @Test
    fun android15StaysWorkingWithLimitedAlert() {
        val result = decideHomeStatus(
            HomeStatusInput(
                status = readyStatus(),
                info = readyInfo(sdk = HOME_ANDROID_15_SDK),
                crashGuardActive = false,
                originalState = OriginalModuleState.NOT_INSTALLED,
                runWithOriginal = false,
            ),
        )
        assertEquals(HomeStatusKind.Working, result.kind)
        assertTrue(result.showTestAction)
        assertEquals(HomeAlertKind.Android15Limited, result.alert?.kind)
        assertNull(result.alert?.action)
    }

    @Test
    fun appsPreviewFiltersUninstalledExcludedAndCapsIconsAtFour() {
        val enabled = setOf(
            "com.removed.app",
            "com.android.systemui",
            "io.github.leekin2.xhyperisland",
            "com.app.a",
            "com.app.b",
            "com.app.c",
            "com.app.d",
            "com.app.e",
        )
        val installed = listOf(
            "com.android.systemui",
            "io.github.leekin2.xhyperisland",
            "com.app.a",
            "com.app.b",
            "com.app.c",
            "com.app.d",
            "com.app.e",
            "com.other.app",
        )
        val preview = buildHomeAppsPreview(
            enabledPackages = enabled,
            installedOrderedPackages = installed,
            selfPackageName = "io.github.leekin2.xhyperisland",
            excludedPackages = setOf("com.android.systemui", "com.android.providers.downloads.ui"),
        )
        assertEquals(5, preview.count)
        assertEquals(listOf("com.app.a", "com.app.b", "com.app.c", "com.app.d"), preview.previewPackages)
        assertTrue(isDownloadsRowVisible(true))
        assertFalse(isDownloadsRowVisible(false))
    }

    @Test
    fun messageStayMapsExistingTimeoutAndKeepUntilReadWithoutOverwritingCustomValues() {
        assertEquals(HomeMessageStay.Short, resolveHomeMessageStay(5L, keepUntilRead = false))
        assertEquals(HomeMessageStay.Normal, resolveHomeMessageStay(10L, keepUntilRead = false))
        assertEquals(HomeMessageStay.KeepUntilRead, resolveHomeMessageStay(5L, keepUntilRead = true))
        assertEquals(HomeMessageStay.KeepUntilRead, resolveHomeMessageStay(15L, keepUntilRead = true))
        assertEquals(HomeMessageStay.Custom, resolveHomeMessageStay(7L, keepUntilRead = false))
        assertEquals(HomeMessageStay.Custom, resolveHomeMessageStay(20L, keepUntilRead = false))
    }

    @Test
    fun timeoutSlotPreservesCustomDurationAndKeepUntilReadState() {
        assertEquals(HomeTimeoutSlot.Short5, resolveHomeTimeoutSlot(5L, keepUntilRead = false))
        assertEquals(HomeTimeoutSlot.Normal10, resolveHomeTimeoutSlot(10L, keepUntilRead = false))
        assertEquals(HomeTimeoutSlot.Custom, resolveHomeTimeoutSlot(15L, keepUntilRead = false))
        assertEquals(HomeTimeoutSlot.Custom, resolveHomeTimeoutSlot(1L, keepUntilRead = false))
        assertEquals(HomeTimeoutSlot.KeepUntilRead, resolveHomeTimeoutSlot(5L, keepUntilRead = true))
        assertEquals(HomeTimeoutSlot.KeepUntilRead, resolveHomeTimeoutSlot(15L, keepUntilRead = true))

        assertFalse(isCustomHomeTimeout(5L))
        assertFalse(isCustomHomeTimeout(10L))
        assertTrue(isCustomHomeTimeout(15L))
        assertTrue(isCustomHomeTimeout(3L))
    }
}

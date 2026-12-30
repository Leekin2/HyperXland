package io.github.leekin2.xhyperisland.data

import io.github.leekin2.xhyperisland.data.StatusReport.Finding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusReportTest {

    private val systemUi = ProcessStatus(
        process = StatusReport.SYSTEM_UI,
        versionCode = 1,
        buildTime = "b1",
        startedAt = 10L,
        problems = listOf("note: Some[Hook] at Hook.find:1 x3"),
        decisions = listOf("0|A|MESSAGE|SHOW|show|1", "1000|B|LIVE|LEAVE|live_duplicate|9"),
        gateOpen = true,
        gateHooked = true,
        gateDetail = "gates[ok]",
    )

    private val healthy = StatusReport(
        createdAt = 20L,
        installedAt = 5L,
        phoneStartedAt = 1L,
        appVersion = "0.1.0",
        versionCode = 1,
        buildTime = "b1",
        framework = "LSPosed 2.0 (1)",
        apiVersion = 102,
        lsposedSafeMode = false,
        scope = listOf(StatusReport.SYSTEM_UI, "com.android.providers.downloads"),
        device = listOf("Model" to "X", "Region" to ""),
        focusProtocol = 3,
        chosenApps = 2,
        enabledSettings = listOf("pref_b", "pref_a"),
        otherModules = listOf("XApps" to "1.0", "HyperIsland" to null),
        originalStandby = false,
        crashGuardActive = false,
        processes = mapOf(StatusReport.SYSTEM_UI to listOf(systemUi)),
    )

    private fun answering(status: ProcessStatus?) =
        healthy.copy(processes = mapOf(StatusReport.SYSTEM_UI to listOfNotNull(status)))

    @Test
    fun `a healthy phone has no problem`() {
        assertEquals(
            listOf(Finding.SYSTEM_UI_READY, Finding.ISLAND_OPEN, Finding.APPS_CHOSEN),
            healthy.findings(),
        )
    }

    @Test
    fun `only the cause is named when System UI cannot answer`() {
        val silent = answering(null)
        assertEquals(Finding.SYSTEM_UI_SILENT, silent.findings().first())
        assertEquals(Finding.LSPOSED_MISSING, silent.copy(scope = null).findings().first())
        assertEquals(Finding.SCOPE_MISSING, silent.copy(scope = emptyList()).findings().first())
        assertEquals(Finding.ORIGINAL_ACTIVE, silent.copy(originalStandby = true).findings().first())
        assertEquals(Finding.CRASH_GUARD, silent.copy(crashGuardActive = true).findings().first())
        assertEquals(Finding.SYSTEM_UI_SILENT, silent.copy(lsposedSafeMode = null).findings().first())
        val safeMode = silent.copy(lsposedSafeMode = true)
        assertEquals(Finding.LSPOSED_SAFE_MODE, safeMode.findings().first())
        assertEquals(Finding.LSPOSED_SAFE_MODE, safeMode.copy(crashGuardActive = true).findings().first())
        assertEquals(1, safeMode.findings().count { it.problem })
        assertEquals(1, silent.findings().count { it.problem })
    }

    @Test
    fun `an island switched off by the phone is named`() {
        fun finding(detail: String) =
            answering(systemUi.copy(gateOpen = false, gateDetail = detail)).findings().first()
        assertEquals(Finding.ISLAND_SWITCHED_OFF, finding("window=true feature=false property=false protocol=3"))
        assertEquals(Finding.ISLAND_SWITCHED_OFF, finding("window=true feature=false property=0 protocol=3"))
        assertEquals(Finding.ISLAND_PLUGIN_OFF, finding("window=true feature=false property=1 protocol=3"))
        assertEquals(Finding.ISLAND_PLUGIN_OFF, finding("window=true feature=false property=unset protocol=3"))
        assertEquals(Finding.ISLAND_CLOSED, finding("window=false feature=false property=1 protocol=3"))
        assertEquals(Finding.ISLAND_CLOSED, finding("window=true feature=true property=1 protocol=3"))
    }

    @Test
    fun `an old module in System UI asks for a restart`() {
        assertEquals(Finding.SYSTEM_UI_OLD, answering(systemUi.copy(startedAt = 4L)).findings().first())
        val findings = answering(systemUi.copy(buildTime = "b0")).findings()
        assertEquals(Finding.SYSTEM_UI_OLD, findings.first())
        assertTrue(Finding.SYSTEM_UI_READY !in findings)
    }

    @Test
    fun `the home page learns whether the module runs`() {
        fun run(status: ProcessStatus?) = ModuleRun.of(status, installedAt = 5L, versionCode = 1, buildTime = "b1")
        assertEquals(ModuleRun.RUNNING, run(systemUi))
        assertEquals(ModuleRun.NOT_STARTED, run(null))
        assertEquals(ModuleRun.OLD_VERSION, run(systemUi.copy(startedAt = 4L)))
        assertEquals(ModuleRun.OLD_VERSION, run(systemUi.copy(versionCode = 0)))
    }

    @Test
    fun `a closed gate tells an old phone from an unknown version`() {
        val closed = answering(systemUi.copy(gateOpen = false))
        assertEquals(Finding.ISLAND_CLOSED, closed.findings().first())
        assertEquals(Finding.ISLAND_UNSUPPORTED, closed.copy(focusProtocol = 2).findings().first())
    }

    @Test
    fun `notes are not errors`() {
        assertEquals(0, healthy.errorCount())
        val failed = answering(systemUi.copy(problems = listOf("failure: Own A.b failed: java.lang.NullPointerException")))
        assertTrue(Finding.HOOK_ERRORS in failed.findings())
    }

    @Test
    fun `the text lists processes and newest decisions first`() {
        val lines = healthy.toText().lines()
        assertEquals("HyperXland status report", lines.first())
        assertTrue("- com.android.providers.downloads: no answer (not running or not hooked)" in lines)
        assertTrue("Region: unknown" in lines)
        assertTrue("Framework: LSPosed 2.0 (1), API 102, safe mode no" in lines)
        assertTrue(healthy.copy(lsposedSafeMode = null).toText().contains("API 102, safe mode unknown"))
        assertTrue(healthy.copy(lsposedSafeMode = true).toText().contains("API 102, safe mode yes"))
        assertTrue(lines.any { it.startsWith("Phone started: ") })
        assertTrue("Message islands: 5 s, scroll on, hide after scroll off" in lines)
        assertTrue("Settings on: pref_a, pref_b" in lines)
        assertTrue(lines.last().endsWith(" A MESSAGE SHOW show"))
        assertTrue(lines[lines.size - 2].endsWith(" B LIVE LEAVE live_duplicate x9"))
    }

    @Test
    fun `message island effective settings line reflects configured values`() {
        val custom = healthy.copy(
            messageIslandTimeoutSecs = 9,
            messageIslandScroll = false,
            messageIslandHideAfterScroll = "1_override",
        )
        assertTrue(
            "Message islands: 9 s, scroll off, hide after scroll 1_override" in custom.toText().lines(),
        )
    }

    @Test
    fun `original hyperisland states are distinguished in findings and text`() {
        val withOriginal = healthy.copy(otherModules = listOf("HyperIsland" to "3.3.9 (339)", "XApps" to null))

        val disabled = withOriginal.copy(
            originalStandby = false,
            originalState = OriginalModuleState.LSPOSED_DISABLED,
        )
        assertTrue(Finding.ORIGINAL_DISABLED in disabled.findings())
        assertTrue(disabled.findings().none { it.problem })
        assertTrue(disabled.toText().contains("HyperIsland 3.3.9 (339) (off in LSPosed)"))

        val active = withOriginal.copy(
            originalStandby = true,
            originalState = OriginalModuleState.LSPOSED_ENABLED,
            originalDetectedInProcess = true,
            processes = mapOf(
                StatusReport.SYSTEM_UI to listOf(
                    systemUi.copy(decisions = null, originalStandby = true, originalDetected = true),
                ),
            ),
        )
        assertEquals(Finding.ORIGINAL_ACTIVE, active.findings().first())
        assertTrue(active.toText().contains("HyperIsland 3.3.9 (339) (active in System UI)"))
        assertTrue(active.toText().contains("STANDBY (original detected)"))

        val unknown = withOriginal.copy(
            originalStandby = true,
            originalState = OriginalModuleState.UNKNOWN,
            processes = mapOf(StatusReport.SYSTEM_UI to emptyList()),
        )
        assertEquals(Finding.ORIGINAL_UNKNOWN, unknown.findings().first())
        assertTrue(unknown.toText().contains("HyperIsland 3.3.9 (339) (LSPosed status unknown)"))

        val frozen = withOriginal.copy(
            originalStandby = false,
            originalState = OriginalModuleState.PACKAGE_DISABLED,
        )
        assertTrue(frozen.findings().none { it.problem })
        assertTrue(frozen.toText().contains("HyperIsland 3.3.9 (339) (frozen)"))
    }
}

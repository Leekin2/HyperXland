package io.github.leekin2.xhyperisland.data

import io.github.leekin2.xhyperisland.compose.service.LsposedModuleReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalHyperIslandPolicyTest {

    @Test
    fun resolvesAllFiveStatesCorrectly() {
        assertEquals(
            OriginalModuleState.NOT_INSTALLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = false,
                packageEnabled = false,
                detectedInProcess = true,
                lsposedDbEnabled = true,
            ),
        )
        assertEquals(
            OriginalModuleState.PACKAGE_DISABLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = false,
                detectedInProcess = false,
                lsposedDbEnabled = true,
            ),
        )
        assertEquals(
            OriginalModuleState.LSPOSED_DISABLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = true,
                detectedInProcess = false,
                lsposedDbEnabled = false,
            ),
        )
        assertEquals(
            OriginalModuleState.LSPOSED_ENABLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = true,
                detectedInProcess = false,
                lsposedDbEnabled = true,
            ),
        )
        assertEquals(
            OriginalModuleState.UNKNOWN,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = true,
                detectedInProcess = false,
                lsposedDbEnabled = null,
            ),
        )
    }

    @Test
    fun inProcessDetectionOverridesStaleDisabledUnknownOrFrozen() {
        assertEquals(
            OriginalModuleState.LSPOSED_ENABLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = true,
                detectedInProcess = true,
                lsposedDbEnabled = false,
            ),
        )
        assertEquals(
            OriginalModuleState.LSPOSED_ENABLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = true,
                detectedInProcess = true,
                lsposedDbEnabled = null,
            ),
        )
        assertEquals(
            OriginalModuleState.LSPOSED_ENABLED,
            OriginalHyperIslandPolicy.resolveState(
                installed = true,
                packageEnabled = false,
                detectedInProcess = true,
                lsposedDbEnabled = false,
            ),
        )
    }

    @Test
    fun standbyDecisionCoversAllFiveStatesAndFlags() {
        // Not installed / frozen / disabled in LSPosed -> always run normally
        assertFalse(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.NOT_INSTALLED, false, false))
        assertFalse(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.PACKAGE_DISABLED, false, false))
        assertFalse(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.LSPOSED_DISABLED, false, false))

        // Enabled in LSPosed -> standby even if confirmedOff was previously set; only runWithOriginal overrides
        assertTrue(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.LSPOSED_ENABLED, false, false))
        assertTrue(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.LSPOSED_ENABLED, false, true))
        assertFalse(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.LSPOSED_ENABLED, true, false))

        // Unknown -> standby by default; one-tap confirmedOff or runWithOriginal starts xHyperIsland
        assertTrue(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.UNKNOWN, false, false))
        assertFalse(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.UNKNOWN, false, true))
        assertFalse(OriginalHyperIslandPolicy.shouldStandby(OriginalModuleState.UNKNOWN, true, false))
    }

    @Test
    fun runtimeDetectorArmsWheneverInstalledUnlessCoexisting() {
        assertFalse(OriginalHyperIslandPolicy.shouldArmRuntimeDetector(OriginalModuleState.NOT_INSTALLED, false))
        assertTrue(OriginalHyperIslandPolicy.shouldArmRuntimeDetector(OriginalModuleState.PACKAGE_DISABLED, false))
        assertTrue(OriginalHyperIslandPolicy.shouldArmRuntimeDetector(OriginalModuleState.LSPOSED_DISABLED, false))
        assertTrue(OriginalHyperIslandPolicy.shouldArmRuntimeDetector(OriginalModuleState.LSPOSED_ENABLED, false))
        assertTrue(OriginalHyperIslandPolicy.shouldArmRuntimeDetector(OriginalModuleState.UNKNOWN, false))
        assertFalse(OriginalHyperIslandPolicy.shouldArmRuntimeDetector(OriginalModuleState.LSPOSED_ENABLED, true))
    }

    @Test
    fun confirmedOffClearsWhenOriginalReEnabledFrozenOrRemoved() {
        assertTrue(OriginalHyperIslandPolicy.shouldClearConfirmedOff(OriginalModuleState.LSPOSED_ENABLED))
        assertTrue(OriginalHyperIslandPolicy.shouldClearConfirmedOff(OriginalModuleState.NOT_INSTALLED))
        assertTrue(OriginalHyperIslandPolicy.shouldClearConfirmedOff(OriginalModuleState.PACKAGE_DISABLED))
        assertFalse(OriginalHyperIslandPolicy.shouldClearConfirmedOff(OriginalModuleState.UNKNOWN))
        assertFalse(OriginalHyperIslandPolicy.shouldClearConfirmedOff(OriginalModuleState.LSPOSED_DISABLED))
    }

    @Test
    fun storedStateRoundTripsCleanly() {
        assertEquals(true, OriginalHyperIslandPolicy.parseStoredLsposedState("enabled"))
        assertEquals(false, OriginalHyperIslandPolicy.parseStoredLsposedState("disabled"))
        assertNull(OriginalHyperIslandPolicy.parseStoredLsposedState("unknown"))
        assertNull(OriginalHyperIslandPolicy.parseStoredLsposedState(""))
        assertEquals("enabled", OriginalHyperIslandPolicy.toStoredLsposedState(OriginalModuleState.LSPOSED_ENABLED))
        assertEquals("disabled", OriginalHyperIslandPolicy.toStoredLsposedState(OriginalModuleState.LSPOSED_DISABLED))
        assertEquals("unknown", OriginalHyperIslandPolicy.toStoredLsposedState(OriginalModuleState.UNKNOWN))
        assertEquals("unknown", OriginalHyperIslandPolicy.toStoredLsposedState(OriginalModuleState.NOT_INSTALLED))
    }

    @Test
    fun detectsLsposedV2V1AndUnknownSchemas() {
        assertEquals(
            LsposedDbSchema.V2,
            OriginalHyperIslandPolicy.detectSchema(
                tables = setOf("modules", "modules_state", "scope"),
                moduleColumns = setOf("module_pkg_name", "apk_path"),
                moduleStateColumns = setOf("module_pkg_name", "user_id", "enabled", "scope_request_blocked"),
                scopeColumns = setOf("module_pkg_name", "app_pkg_name", "user_id"),
            ),
        )
        assertEquals(
            LsposedDbSchema.V1,
            OriginalHyperIslandPolicy.detectSchema(
                tables = setOf("modules", "scope"),
                moduleColumns = setOf("mid", "module_pkg_name", "apk_path", "enabled"),
                moduleStateColumns = emptySet(),
                scopeColumns = setOf("mid", "app_pkg_name", "user_id"),
            ),
        )
        assertEquals(
            LsposedDbSchema.UNKNOWN,
            OriginalHyperIslandPolicy.detectSchema(
                tables = setOf("something_else"),
                moduleColumns = emptySet(),
                moduleStateColumns = emptySet(),
                scopeColumns = emptySet(),
            ),
        )
    }

    @Test
    fun activeInLsposedRequiresBothEnabledAndSystemUiScope() {
        assertTrue(OriginalHyperIslandPolicy.isActiveInLsposed(moduleEnabled = true, scopedToTarget = true))
        assertFalse(OriginalHyperIslandPolicy.isActiveInLsposed(moduleEnabled = true, scopedToTarget = false))
        assertFalse(OriginalHyperIslandPolicy.isActiveInLsposed(moduleEnabled = false, scopedToTarget = true))
        assertFalse(OriginalHyperIslandPolicy.isActiveInLsposed(moduleEnabled = null, scopedToTarget = true))
    }

    @Test
    fun runtimeSignalMatcherDistinguishesOriginalFromXHyperIsland() {
        assertTrue(
            OriginalHyperIslandPolicy.matchesOriginalSignal(
                actions = listOf("io.github.hyperisland.ACTION_SHOW_ISLAND"),
            ),
        )
        assertTrue(
            OriginalHyperIslandPolicy.matchesOriginalSignal(
                receiverClassName = "io.github.hyperisland.xposed.islanddispatch.receiver.IslandDispatcherReceiver\$1",
            ),
        )
        assertTrue(
            OriginalHyperIslandPolicy.matchesOriginalSignal(
                permission = "io.github.hyperisland.SEND_ISLAND",
            ),
        )
        assertFalse(
            OriginalHyperIslandPolicy.matchesOriginalSignal(
                actions = listOf("io.github.leekin2.xhyperisland.ACTION_SHOW_ISLAND"),
                receiverClassName = "io.github.leekin2.xhyperisland.xposed.diagnostics.StatusReceiver",
                permission = "io.github.leekin2.xhyperisland.SEND_ISLAND",
            ),
        )
        val originalStack = arrayOf(
            StackTraceElement("io.github.hyperisland.xposed.hook.IslandDispatcherHook", "intercept", null, 42),
        )
        val ownStack = arrayOf(
            StackTraceElement("io.github.leekin2.xhyperisland.xposed.hook.IslandDispatcherHook", "intercept", null, 42),
        )
        assertTrue(OriginalHyperIslandPolicy.hasOriginalStackFrame(originalStack))
        assertFalse(OriginalHyperIslandPolicy.hasOriginalStackFrame(ownStack))
    }

    @Test
    fun snapshotPayloadParserValidatesFramingAndRejectsCorruption() {
        val db = byteArrayOf(1, 2, 3, 4)
        val wal = byteArrayOf(9, 8, 7)
        val payload = "4:3\n".toByteArray() + db + wal
        val parsed = LsposedModuleReader.parseSnapshotPayload(payload)
        assertNotNull(parsed)
        assertArrayEquals(db, parsed!!.db)
        assertArrayEquals(wal, parsed.wal)

        val noWal = LsposedModuleReader.parseSnapshotPayload("4:0\n".toByteArray() + db)
        assertNotNull(noWal)
        assertArrayEquals(db, noWal!!.db)
        assertEquals(0, noWal.wal.size)

        assertNull(LsposedModuleReader.parseSnapshotPayload("10:0\n".toByteArray() + db))
        assertNull(LsposedModuleReader.parseSnapshotPayload("0:0\n".toByteArray()))
        assertNull(LsposedModuleReader.parseSnapshotPayload("bad".toByteArray()))
    }

    @Test
    fun failedReadKeepsKnownDisabledButDropsKnownEnabled() {
        val next = OriginalHyperIslandPolicy::nextStoredState
        assertEquals(OriginalHyperIslandPolicy.STORED_DISABLED, next("disabled", OriginalModuleState.UNKNOWN))
        assertEquals(OriginalHyperIslandPolicy.STORED_UNKNOWN, next("enabled", OriginalModuleState.UNKNOWN))
        assertEquals(OriginalHyperIslandPolicy.STORED_UNKNOWN, next(null, OriginalModuleState.UNKNOWN))
        assertEquals(OriginalHyperIslandPolicy.STORED_ENABLED, next("disabled", OriginalModuleState.LSPOSED_ENABLED))
        assertEquals(OriginalHyperIslandPolicy.STORED_UNKNOWN, next("disabled", OriginalModuleState.NOT_INSTALLED))
    }
}

package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.message.ProgressState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNotifPolicyTest {

    @Test
    fun singleClusterIdSelectsExactDownloadEvenWithMultipleActive() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = listOf(42L),
            verifiedNamedRowId = null,
            saysMultiFile = false,
            activeIds = listOf(42L, 43L),
        )
        assertEquals(42L, sel.downloadId)
        assertEquals(listOf(42L), sel.targetIds)
        assertFalse(sel.isMultiFile)
        assertTrue(sel.reliable)
        assertTrue(DownloadNotifPolicy.shouldAttachActions(isComplete = false, isFailed = false, selection = sel))
    }

    @Test
    fun multiClusterIdsSelectsExactGroupTargets() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = listOf(10L, 11L, 10L),
            verifiedNamedRowId = null,
            saysMultiFile = false,
            activeIds = listOf(10L, 11L, 12L),
        )
        assertEquals(10L, sel.downloadId)
        assertEquals(listOf(10L, 11L), sel.targetIds)
        assertTrue(sel.isMultiFile)
        assertTrue(sel.reliable)
    }

    @Test
    fun verifiedNamedRowSelectsSingleDownload() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = emptyList(),
            verifiedNamedRowId = 7L,
            saysMultiFile = false,
            activeIds = listOf(7L, 8L),
        )
        assertEquals(7L, sel.downloadId)
        assertEquals(listOf(7L), sel.targetIds)
        assertFalse(sel.isMultiFile)
        assertTrue(sel.reliable)
    }

    @Test
    fun explicitMultiFileFlagKeepsChineseRomAggregateBehavior() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = emptyList(),
            verifiedNamedRowId = null,
            saysMultiFile = true,
            activeIds = listOf(1L, 2L),
        )
        assertNull(sel.downloadId)
        assertTrue(sel.targetIds.isEmpty())
        assertTrue(sel.isMultiFile)
        assertTrue(sel.reliable)
    }

    @Test
    fun soleActiveDownloadIsUsedWhenUnambiguous() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = emptyList(),
            verifiedNamedRowId = null,
            saysMultiFile = false,
            activeIds = listOf(99L),
        )
        assertEquals(99L, sel.downloadId)
        assertEquals(listOf(99L), sel.targetIds)
        assertFalse(sel.isMultiFile)
        assertTrue(sel.reliable)
    }

    @Test
    fun uncertainIdentityWithMultipleActiveLeavesNotificationWithoutActions() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = emptyList(),
            verifiedNamedRowId = null,
            saysMultiFile = false,
            activeIds = listOf(1L, 2L),
        )
        assertNull(sel.downloadId)
        assertTrue(sel.targetIds.isEmpty())
        assertFalse(sel.isMultiFile)
        assertFalse(sel.reliable)
        assertFalse(DownloadNotifPolicy.shouldAttachActions(isComplete = false, isFailed = false, selection = sel))
    }

    @Test
    fun completedOrFailedNeverAttachActions() {
        val sel = DownloadNotifPolicy.selectTarget(
            clusterIds = listOf(5L),
            verifiedNamedRowId = null,
            saysMultiFile = false,
            activeIds = emptyList(),
        )
        assertFalse(DownloadNotifPolicy.shouldAttachActions(isComplete = true, isFailed = false, selection = sel))
        assertFalse(DownloadNotifPolicy.shouldAttachActions(isComplete = false, isFailed = true, selection = sel))
    }

    @Test
    fun channelRecognitionCoversCnAndGlobalActive1() {
        assertTrue(DownloadNotifPolicy.isDownloadChannel("active"))
        assertTrue(DownloadNotifPolicy.isDownloadChannel("active1"))
        assertTrue(DownloadNotifPolicy.isDownloadChannel("ACTIVE2"))
        assertTrue(DownloadNotifPolicy.isDownloadChannel("waiting"))
        assertTrue(DownloadNotifPolicy.isDownloadChannel("complete"))
        assertTrue(DownloadNotifPolicy.isDownloadChannel("miui_download_progress"))
        assertFalse(DownloadNotifPolicy.isDownloadChannel(""))
        assertFalse(DownloadNotifPolicy.isDownloadChannel("chat_messages"))
    }

    @Test
    fun pausedChannelSelectionPrefersExistingProviderChannels() {
        assertEquals("active1", DownloadNotifPolicy.selectPausedChannel("active", setOf("active1")))
        assertEquals("active", DownloadNotifPolicy.selectPausedChannel(null, setOf("active")))
        assertEquals("active1", DownloadNotifPolicy.selectPausedChannel(null, setOf("active1", "active")))
        assertEquals("download_ch", DownloadNotifPolicy.selectPausedChannel("download_ch", setOf("download_ch", "active1")))
        assertEquals("active", DownloadNotifPolicy.selectPausedChannel(null, emptySet()))
    }

    @Test
    fun statusMappingAndResolutionPreferProviderStatus() {
        assertEquals(ProgressState.DOWNLOADING, DownloadNotifPolicy.mapProviderStatus(DownloadNotifPolicy.STATUS_PENDING))
        assertEquals(ProgressState.DOWNLOADING, DownloadNotifPolicy.mapProviderStatus(DownloadNotifPolicy.STATUS_RUNNING))
        assertEquals(ProgressState.PAUSED, DownloadNotifPolicy.mapProviderStatus(DownloadNotifPolicy.STATUS_PAUSED_BY_APP))
        assertEquals(ProgressState.WAITING, DownloadNotifPolicy.mapProviderStatus(195))
        assertEquals(ProgressState.COMPLETE, DownloadNotifPolicy.mapProviderStatus(200))
        assertEquals(ProgressState.FAILED, DownloadNotifPolicy.mapProviderStatus(404))

        assertEquals(
            ProgressState.PAUSED,
            DownloadNotifPolicy.resolveState(
                providerStatus = DownloadNotifPolicy.STATUS_PAUSED_BY_APP,
                isMultiFile = false,
                title = "file.bin",
                text = "Downloading",
            ),
        )
        assertEquals(
            ProgressState.DOWNLOADING,
            DownloadNotifPolicy.resolveState(
                providerStatus = DownloadNotifPolicy.STATUS_PAUSED_BY_APP,
                isMultiFile = true,
                title = "2 files",
                text = "Downloading",
            ),
        )
    }

    @Test
    fun tagIdExtractionHandlesNumericAndTypedTags() {
        assertEquals(42L, DownloadNotifPolicy.extractIdFromTag("42"))
        assertEquals(42L, DownloadNotifPolicy.extractIdFromTag("3:42"))
        assertEquals(-1L, DownloadNotifPolicy.extractIdFromTag("1:com.android.chrome"))
        assertEquals(-1L, DownloadNotifPolicy.extractIdFromTag(null))
    }

    @Test
    fun controlPausedOverridesWaitingToRetryStatus() {
        assertTrue(DownloadNotifPolicy.isPaused(194, DownloadNotifPolicy.CONTROL_PAUSED))
        assertFalse(DownloadNotifPolicy.isPaused(194, DownloadNotifPolicy.CONTROL_RUN))
        assertFalse(DownloadNotifPolicy.isActive(192, DownloadNotifPolicy.CONTROL_PAUSED))
        assertTrue(DownloadNotifPolicy.isActive(192, DownloadNotifPolicy.CONTROL_RUN))
        assertEquals(
            ProgressState.PAUSED,
            DownloadNotifPolicy.mapProviderStatus(194, DownloadNotifPolicy.CONTROL_PAUSED),
        )
        assertEquals(
            ProgressState.PAUSED,
            DownloadNotifPolicy.resolveState(
                providerStatus = 194,
                providerControl = DownloadNotifPolicy.CONTROL_PAUSED,
                isMultiFile = false,
                title = "dosya1.bin",
                text = "25 seconds left",
            ),
        )
    }

    @Test
    fun pausedOverlayClearsOnlyWhenTrackedTargetResumesOrLegacyAggregateActive() {
        assertFalse(DownloadNotifPolicy.shouldClearPausedOverlay(listOf(57L), listOf(58L)))
        assertTrue(DownloadNotifPolicy.shouldClearPausedOverlay(listOf(57L), listOf(57L, 58L)))
        assertTrue(DownloadNotifPolicy.shouldClearPausedOverlay(emptyList(), listOf(58L)))
        assertFalse(DownloadNotifPolicy.shouldClearPausedOverlay(listOf(57L), emptyList()))
    }

    @Test
    fun clusterTagCacheStoresBoundedCleanIdsPerTag() {
        val cache = DownloadNotifPolicy.ClusterTagCache(maxEntries = 2)
        cache.put("1:com.android.chrome", longArrayOf(10L, 11L, 10L, -1L))
        assertEquals(listOf(10L, 11L), cache.get("1:com.android.chrome"))

        cache.put("1:org.mozilla.firefox", longArrayOf(20L))
        // Touch chrome entry so firefox becomes the eldest entry.
        assertEquals(listOf(10L, 11L), cache.get("1:com.android.chrome"))
        cache.put("1:com.whatsapp", longArrayOf(30L))
        assertEquals(2, cache.size())
        assertTrue(cache.get("1:org.mozilla.firefox").isEmpty())
        assertEquals(listOf(10L, 11L), cache.get("1:com.android.chrome"))
        assertEquals(listOf(30L), cache.get("1:com.whatsapp"))

        cache.remove("1:com.android.chrome")
        assertTrue(cache.get("1:com.android.chrome").isEmpty())
        cache.clear()
        assertEquals(0, cache.size())
    }

    @Test
    fun pausedStateLabelUsesModuleTextForSupported13LanguagesOnly() {
        val supported = listOf(
            "en", "en-US", "tr", "tr-TR", "zh", "zh-CN", "ar", "ar-SA",
            "ja-JP", "pt-BR", "ru-RU", "es-ES", "hi-IN", "bn-BD", "id-ID", "in-ID", "de-DE", "fr-FR",
        )
        for (tag in supported) {
            assertTrue("Expected supported language: $tag", DownloadNotifPolicy.preferModulePausedStateLabel(tag))
        }
        for (unsupported in listOf("ko-KR", "pl-PL", "it-IT", "zh-TW", "zh-Hant", "")) {
            assertFalse("Expected ROM label for: $unsupported", DownloadNotifPolicy.preferModulePausedStateLabel(unsupported))
        }
        assertTrue(DownloadNotifPolicy.preferModulePausedStateLabel("ko-KR", chosenAppLocaleTag = "tr"))
    }

    @Test
    fun multiDownloadPausedTargetsMergeAndReleaseWithoutDroppingOtherPausedTasks() {
        assertEquals(listOf(1L), DownloadNotifPolicy.mergePausedTargets(emptyList(), listOf(1L)))
        assertEquals(listOf(1L, 2L), DownloadNotifPolicy.mergePausedTargets(listOf(1L), listOf(2L)))
        assertEquals(listOf(1L, 2L), DownloadNotifPolicy.mergePausedTargets(listOf(1L, 2L), listOf(2L)))

        // Resuming or cancelling #2 leaves #1 paused.
        assertEquals(
            listOf(1L),
            DownloadNotifPolicy.remainingPausedTargets(listOf(1L, 2L), listOf(2L), isAll = false),
        )
        // Cancelling active #2 while only #1 is paused keeps #1 untouched.
        assertEquals(
            listOf(1L),
            DownloadNotifPolicy.remainingPausedTargets(listOf(1L), listOf(2L), isAll = false),
        )
        // Resuming #1 clears the paused set.
        assertTrue(
            DownloadNotifPolicy.remainingPausedTargets(listOf(1L), listOf(1L), isAll = false).isEmpty(),
        )
        // Resume/cancel all clears everything.
        assertTrue(
            DownloadNotifPolicy.remainingPausedTargets(listOf(1L, 2L), emptyList(), isAll = true).isEmpty(),
        )
    }

    @Test
    fun restorePausedOverlayAfterClearDoesNotReviveForgottenRowsOnFreshProcess() {
        // Fresh process with no in-process snapshot and no visible overlay before cancelAll -> NEVER revive.
        assertFalse(
            DownloadNotifPolicy.shouldRestorePausedOverlay(
                hasInProcessSnapshot = false,
                hadVisibleOverlayBeforeClear = false,
                epochMatches = true,
            ),
        )
        // Fresh process where overlay WAS visibly on screen right before cancelAll -> restore.
        assertTrue(
            DownloadNotifPolicy.shouldRestorePausedOverlay(
                hasInProcessSnapshot = false,
                hadVisibleOverlayBeforeClear = true,
                epochMatches = true,
            ),
        )
        // In-process snapshot exists -> restore.
        assertTrue(
            DownloadNotifPolicy.shouldRestorePausedOverlay(
                hasInProcessSnapshot = true,
                hadVisibleOverlayBeforeClear = false,
                epochMatches = true,
            ),
        )
        // Epoch changed (e.g. user pressed Resume/Cancel within 250 ms) -> NEVER restore.
        assertFalse(
            DownloadNotifPolicy.shouldRestorePausedOverlay(
                hasInProcessSnapshot = true,
                hadVisibleOverlayBeforeClear = true,
                epochMatches = false,
            ),
        )
    }
}

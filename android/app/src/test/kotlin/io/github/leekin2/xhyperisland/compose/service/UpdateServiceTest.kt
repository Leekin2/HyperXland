package io.github.leekin2.xhyperisland.compose.service

import io.github.leekin2.xhyperisland.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateServiceTest {
    @Test
    fun isNewerDetectsHigherVersion() {
        assertTrue(UpdateService.isNewer("0.2.0", "0.1.0"))
        assertTrue(UpdateService.isNewer("1.0.0", "0.9.9"))
        assertTrue(UpdateService.isNewer("0.1.1", "0.1.0"))
    }

    @Test
    fun isNewerReturnsFalseForEqualOrOlder() {
        assertFalse(UpdateService.isNewer("0.1.0", "0.1.0"))
        assertFalse(UpdateService.isNewer("0.0.9", "0.1.0"))
        assertFalse(UpdateService.isNewer("0.1.0", "0.2.0"))
    }

    @Test
    fun isNewerHandlesVPrefix() {
        assertTrue(UpdateService.isNewer("v0.2.0", "0.1.0"))
        assertTrue(UpdateService.isNewer("v0.2.0", "v0.1.0"))
        assertFalse(UpdateService.isNewer("v0.1.0", "0.1.0"))
        assertFalse(UpdateService.isNewer("v0.0.9", "v0.1.0"))
    }

    @Test
    fun isNewerHandlesMissingParts() {
        assertTrue(UpdateService.isNewer("0.2", "0.1.0"))
        assertTrue(UpdateService.isNewer("1", "0.9.9"))
        assertFalse(UpdateService.isNewer("0.1", "0.1.0"))
        assertFalse(UpdateService.isNewer("0.1.0", "0.2"))
    }

    @Test
    fun availableOnlyWithAProjectRepo() {
        assertEquals(BuildConfig.PROJECT_REPO.isNotBlank(), UpdateService.available)
    }
}

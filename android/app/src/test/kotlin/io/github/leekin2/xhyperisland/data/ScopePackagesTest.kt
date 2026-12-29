package io.github.leekin2.xhyperisland.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopePackagesTest {

    @Test
    fun globalRomIsReadFromModDevice() {
        assertTrue(ScopePackages.isGlobalRom("xuanyuan_global"))
        assertTrue(ScopePackages.isGlobalRom("xuanyuan_eea_global"))
        assertFalse(ScopePackages.isGlobalRom("xuanyuan"))
        assertFalse(ScopePackages.isGlobalRom(""))
    }

    @Test
    fun missingPackageHidesTheRow() {
        val installed = setOf("com.android.systemui")
        assertTrue(ScopePackages.visible(listOf("com.android.systemui"), installed, globalRom = false))
        assertFalse(ScopePackages.visible(listOf("com.miui.screenrecorder"), installed, globalRom = false))
    }

    @Test
    fun rowWithoutPackageAlwaysShows() {
        assertTrue(ScopePackages.visible(emptyList(), emptySet(), globalRom = true))
    }

    @Test
    fun pushServiceIsHiddenOnGlobalRomEvenWhenInstalled() {
        val installed = setOf(ScopePackages.XMSF)
        assertTrue(ScopePackages.visible(listOf(ScopePackages.XMSF), installed, globalRom = false))
        assertFalse(ScopePackages.visible(listOf(ScopePackages.XMSF), installed, globalRom = true))
        assertFalse(ScopePackages.usable(ScopePackages.XMSF, installed, globalRom = true))
    }

    @Test
    fun anyUsablePackageKeepsAMultiPackageRow() {
        val installed = setOf("com.android.systemui")
        assertTrue(ScopePackages.visible(listOf("com.miui.screenshot", "com.android.systemui"), installed, globalRom = true))
    }

    @Test
    fun clipboardToastPackageMatchesHyperOsVersion() {
        assertEquals(ScopePackages.PERMISSION_MANAGER, ScopePackages.clipboardToastPackage(3))
        assertEquals(ScopePackages.SECURITY_CENTER, ScopePackages.clipboardToastPackage(4))
        assertEquals(ScopePackages.SECURITY_CENTER, ScopePackages.clipboardToastPackage(0))

        val both = setOf(ScopePackages.SECURITY_CENTER, ScopePackages.PERMISSION_MANAGER)
        assertTrue(ScopePackages.usable(ScopePackages.PERMISSION_MANAGER, both, globalRom = true, hyperOsMajor = 3))
        assertFalse(ScopePackages.usable(ScopePackages.SECURITY_CENTER, both, globalRom = true, hyperOsMajor = 3))
        assertTrue(ScopePackages.usable(ScopePackages.SECURITY_CENTER, both, globalRom = false, hyperOsMajor = 4))
        assertFalse(ScopePackages.usable(ScopePackages.PERMISSION_MANAGER, both, globalRom = false, hyperOsMajor = 4))
    }
}

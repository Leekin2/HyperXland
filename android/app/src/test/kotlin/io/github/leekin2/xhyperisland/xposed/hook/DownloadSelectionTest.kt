package io.github.leekin2.xhyperisland.xposed.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSelectionTest {

    @Test
    fun matchesDownloadsProviderWithWhitespace() {
        assertTrue(isDownloadsSelected("com.android.providers.downloads"))
        assertTrue(isDownloadsSelected("com.foo, com.android.providers.downloads , com.bar"))
        assertTrue(isDownloadsSelected("  com.android.providers.downloads\n"))
    }

    @Test
    fun rejectsEmptyListAndUiPackage() {
        assertFalse(isDownloadsSelected(null))
        assertFalse(isDownloadsSelected(""))
        assertFalse(isDownloadsSelected("   ,  , "))
        assertFalse(isDownloadsSelected("com.android.providers.downloads.ui"))
        assertFalse(isDownloadsSelected("com.foo, com.android.providers.downloads.ui"))
    }
}

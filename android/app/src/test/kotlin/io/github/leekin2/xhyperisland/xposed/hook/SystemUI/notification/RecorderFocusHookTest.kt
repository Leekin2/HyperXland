package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderFocusHookTest {
    @Test
    fun onlyTheRecorderIsLetThrough() {
        assertTrue(RecorderFocusHook.isForRecorder(listOf("com.miui.screenrecorder")))
        assertTrue(RecorderFocusHook.isForRecorder(listOf(Any(), "com.miui.screenrecorder", Any())))
        assertFalse(RecorderFocusHook.isForRecorder(listOf("com.example.other", "com.miui.screenrecorder")))
        assertFalse(RecorderFocusHook.isForRecorder(listOf(Any(), null)))
    }
}

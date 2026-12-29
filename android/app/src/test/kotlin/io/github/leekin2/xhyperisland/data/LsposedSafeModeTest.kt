package io.github.leekin2.xhyperisland.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LsposedSafeModeTest {

    private val counted = "[ 2026-12-28T05:27:46.652  0:  4543:  4686 W/LSPosedService-SafeMode ] " +
        "System UI crashed 1 time(s), still below the threshold"
    private val entered = "[ 2026-12-28T08:57:48.880  0:  4543:  4650 E/LSPosedService-SafeMode ] " +
        "System UI crashed too many times, stop all modules and enter safe mode ..."

    @Test
    fun `the log tells when LSPosed gave up`() {
        assertTrue(LsposedSafeMode.isOn("$counted\n$entered\n"))
        assertTrue(LsposedSafeMode.isOn(entered))
    }

    @Test
    fun `one crash alone is not safe mode`() {
        assertFalse(LsposedSafeMode.isOn(counted))
        assertFalse(LsposedSafeMode.isOn(""))
    }

    @Test
    fun `the tool of newer versions tells it too`() {
        fun status(answer: String) = "LSPosed 2.2.3 (7992)\nAPI: 102\nDeveloper mode: yes\nSafe mode: $answer\n"
        assertTrue(LsposedSafeMode.isOn(status("yes")))
        assertFalse(LsposedSafeMode.isOn(status("no")))
    }
}

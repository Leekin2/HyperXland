package io.github.leekin2.xhyperisland.xposed.utils

import io.github.leekin2.xhyperisland.xposed.maskPersonal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogMaskTest {
    @Test
    fun phoneNumberInChannelIdIsHidden() {
        val masked = maskPersonal("com.whatsapp/905550001122@s.whatsapp.net_3 | kind=MESSAGE")
        assertFalse(masked.contains("905550001122"))
        assertTrue(masked.startsWith("com.whatsapp/#"))
        assertTrue(masked.endsWith(" | kind=MESSAGE"))
    }

    @Test
    fun chatIdInKeyIsHiddenButStaysComparable() {
        val first = maskPersonal("key=0|org.telegram.messenger|1234567890|null|10234")
        val again = maskPersonal("key=0|org.telegram.messenger|1234567890|null|10234")
        val other = maskPersonal("key=0|org.telegram.messenger|1234567891|null|10234")
        assertFalse(first.contains("1234567890"))
        assertTrue(first.endsWith("|null|10234"))
        assertEquals(first, again)
        assertNotEquals(first, other)
    }

    @Test
    fun addressesAndTokensAreHidden() {
        val masked = maskPersonal(
            "failed http://ev.example.org:8123/api/image?token=abc123 mail a.b@example.com " +
                "dev AA:BB:CC:11:22:33 Unable to resolve host \"ev.example.org\": none",
        )
        listOf("example", "abc123", "AA:BB", "a.b@").forEach { assertFalse(it, masked.contains(it)) }
        assertTrue(masked.contains("Unable to resolve host #"))
    }

    @Test
    fun technicalValuesStayReadable() {
        val line = "id=300 when=1798390801234 color=#FFE040FB size=1440x3200 cl=123456 reason=low_importance"
        assertEquals(line, maskPersonal(line))
    }

    @Test
    fun connectionErrorsHideBothEnds() {
        listOf(
            "failed to connect to ev.example.org/85.105.1.2 (port 8123) from /192.168.1.4 (port 40312) after 10000ms",
            "failed to connect to ev.example.org/2a02:e0:12::1 (port 443) from /2a02:e0:34::2 (port 40312) after 10000ms",
        ).forEach { line ->
            val masked = maskPersonal(line)
            listOf("example", "85.105", "192.168", "2a02").forEach { assertFalse(masked, masked.contains(it)) }
            assertTrue(masked, masked.startsWith("failed to connect to #"))
            assertTrue(masked, masked.endsWith(" after 10000ms"))
        }
    }
}

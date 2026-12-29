package io.github.leekin2.xhyperisland.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class LocalNetworkTest {

    private fun nearby(address: String) = LocalNetwork.isNearby(InetAddress.getByName(address))

    private fun server(url: String, vararg found: String) =
        LocalNetwork.isNearbyServer(url) { found.map(InetAddress::getByName) }

    @Test
    fun homeAddressesAreNearby() {
        listOf(
            "192.168.1.20", "10.0.0.5", "172.16.0.1", "172.31.255.254", "169.254.10.10",
            "100.64.0.1", "100.127.255.254", "fe80::1", "fd12:3456::1", "::ffff:192.168.1.20",
        ).forEach { assertTrue(it, nearby(it)) }
    }

    @Test
    fun internetAddressesAreNot() {
        listOf("8.8.8.8", "172.32.0.1", "172.15.0.1", "100.63.255.255", "100.128.0.1", "192.169.0.1", "2001:4860:4860::8888")
            .forEach { assertFalse(it, nearby(it)) }
    }

    @Test
    fun thePhoneItselfIsLocalButNeedsNoPermission() {
        listOf("127.0.0.1", "::1").forEach {
            assertTrue(it, LocalNetwork.isLocal(InetAddress.getByName(it)))
            assertFalse(it, nearby(it))
        }
    }

    @Test
    fun hostIsReadFromEveryUsualSpelling() {
        assertEquals("192.168.1.20", LocalNetwork.hostOf("192.168.1.20:8123"))
        assertEquals("homeassistant.local", LocalNetwork.hostOf(" http://homeassistant.local:8123/ "))
        assertEquals("ha.example.com", LocalNetwork.hostOf("wss://ha.example.com/api/websocket"))
        assertEquals("home_server", LocalNetwork.hostOf("http://home_server:8123"))
        assertEquals("[fd12::1]", LocalNetwork.hostOf("http://[fd12::1]:8123"))
        assertNull(LocalNetwork.hostOf("  "))
        assertNull(LocalNetwork.hostOf("http://"))
    }

    @Test
    fun aNameIsJudgedByItsAddress() {
        assertTrue(server("https://ha.example.com", "192.168.1.20"))
        assertFalse(server("https://ha.example.com", "203.0.113.7"))
        assertTrue(server("http://ha.example.com", "203.0.113.7", "192.168.1.20"))
        assertFalse(server("http://localhost:11434", "127.0.0.1"))
    }

    @Test
    fun aHomeNameThatCannotBeLookedUpCountsAsNearby() {
        val fails: (String) -> List<InetAddress> = { throw UnknownHostException(it) }
        assertTrue(LocalNetwork.isNearbyServer("http://homeassistant.local:8123", fails))
        assertTrue(LocalNetwork.isNearbyServer("http://nas:8123", fails))
        assertFalse(LocalNetwork.isNearbyServer("https://ha.example.com", fails))
        assertFalse(LocalNetwork.isNearbyServer("", fails))
    }
}

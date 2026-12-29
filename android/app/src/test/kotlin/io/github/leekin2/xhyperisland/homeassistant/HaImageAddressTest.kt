package io.github.leekin2.xhyperisland.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HaImageAddressTest {

    private val picture = "/api/image_proxy/image.room?token=abc"

    @Test
    fun picturesOfTheServerFollowItsAddress() {
        mapOf(
            "192.168.1.5:8123" to "http://192.168.1.5:8123",
            "http://192.168.1.5:8123/" to "http://192.168.1.5:8123",
            "ws://192.168.1.5:8123/api/websocket" to "http://192.168.1.5:8123",
            "wss://ha.example.com" to "https://ha.example.com",
            "https://ha.example.com:8443/api/websocket/" to "https://ha.example.com:8443",
        ).forEach { (server, root) -> assertEquals(HaImageAddress(root + picture, true), HaImageAddress.of(server, picture)) }
        assertEquals("http://nas:8123/local/a.png", HaImageAddress.of("nas:8123", "local/a.png").url)
    }

    @Test
    fun aProxyPrefixIsNotDoubled() {
        val server = "https://example.com/ha/api/websocket"
        assertEquals("https://example.com/ha$picture", HaImageAddress.of(server, picture).url)
        assertEquals("https://example.com/ha/local/a.png", HaImageAddress.of(server, "/ha/local/a.png").url)
        assertEquals("https://example.com/ha/hallo.png", HaImageAddress.of(server, "/hallo.png").url)
    }

    @Test
    fun theTokenStaysWithTheServer() {
        val server = "https://ha.example.com"
        assertTrue(HaImageAddress.of(server, "https://ha.example.com/local/a.png").own)
        assertTrue(HaImageAddress.of(server, "https://HA.example.com:443/local/a.png").own)
        listOf(
            "https://i.scdn.co/image/cover.jpg",
            "http://ha.example.com/local/a.png",
            "https://ha.example.com:8443/local/a.png",
            "https://ha.example.com.evil.net/a.png",
            "https://ha.example.com@evil.net/a.png",
            "https://evil.net\\@ha.example.com/a.png",
        ).forEach { other ->
            val address = HaImageAddress.of(server, other)
            assertEquals(other, address.url)
            assertFalse(other, address.own)
        }
    }
}

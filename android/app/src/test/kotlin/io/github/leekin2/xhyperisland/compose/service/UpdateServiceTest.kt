package io.github.leekin2.xhyperisland.compose.service

import com.sun.net.httpserver.HttpServer
import io.github.leekin2.xhyperisland.BuildConfig
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    @Test
    fun fetchFollowsRedirectsAndSendsHyperXlandUserAgent() {
        for (code in listOf(301, 302, 307, 308)) {
            val userAgentAtTarget = AtomicReference<String?>()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                val base = "http://127.0.0.1:${server.address.port}"
                server.createContext("/repos/Leekin2/xHyperIsland/releases/latest") { exchange ->
                    exchange.responseHeaders.add("Location", "$base/repos/Leekin2/HyperXland/releases/latest")
                    exchange.sendResponseHeaders(code, -1)
                    exchange.close()
                }
                server.createContext("/repos/Leekin2/HyperXland/releases/latest") { exchange ->
                    userAgentAtTarget.set(exchange.requestHeaders.getFirst("User-Agent"))
                    val body = """{"tag_name":"v1.2.0","html_url":"https://github.com/Leekin2/HyperXland/releases/tag/v1.2.0","body":"Notes"}"""
                        .toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                server.start()

                val update = UpdateService.fetchIfNewerFromUrl(
                    apiUrl = "$base/repos/Leekin2/xHyperIsland/releases/latest",
                    currentVersion = "1.1",
                    fallbackReleaseUrl = "https://github.com/Leekin2/xHyperIsland/releases",
                )
                assertNotNull("Expected update after HTTP $code redirect", update)
                assertEquals("1.2.0", update!!.version)
                assertEquals("https://github.com/Leekin2/HyperXland/releases/tag/v1.2.0", update.releaseUrl)
                assertEquals("Notes", update.changelog)
                assertEquals("HyperXland/1.1", userAgentAtTarget.get())
            } finally {
                server.stop(0)
            }
        }
    }

    @Test
    fun fetchFailsOnRedirectLoop() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/loop") { exchange ->
                exchange.responseHeaders.add("Location", "$base/loop")
                exchange.sendResponseHeaders(308, -1)
                exchange.close()
            }
            server.start()

            try {
                UpdateService.fetchIfNewerFromUrl(
                    apiUrl = "$base/loop",
                    currentVersion = "1.1",
                    fallbackReleaseUrl = "https://github.com/Leekin2/xHyperIsland/releases",
                )
                fail("Expected IOException for redirect loop")
            } catch (_: IOException) {
                // Expected.
            }
        } finally {
            server.stop(0)
        }
    }
}

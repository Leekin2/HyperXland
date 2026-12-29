package io.github.leekin2.xhyperisland.core.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.ProtocolException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.concurrent.thread

class SmallHttpTest {

    private fun reply(text: String, maxBytes: Int = 1000) =
        SmallHttp.readReply(text.toByteArray(Charsets.ISO_8859_1).inputStream(), maxBytes)

    /** Answers one request on this computer and returns what the client sent. */
    private fun serve(answer: String, waitMs: Long = 0, call: (Int) -> HttpReply): Pair<String, Result<HttpReply>> {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            var request = ""
            val worker = thread {
                runCatching {
                    server.accept().use { socket ->
                        val input = socket.getInputStream()
                        val seen = StringBuilder()
                        while (!seen.contains("\r\n\r\n")) seen.append(input.read().toChar())
                        val length = Regex("Content-Length: (\\d+)").find(seen)?.groupValues?.get(1)?.toInt() ?: 0
                        repeat(length) { seen.append(input.read().toChar()) }
                        request = seen.toString()
                        Thread.sleep(waitMs)
                        socket.getOutputStream().apply { write(answer.toByteArray(Charsets.ISO_8859_1)); flush() }
                    }
                }
            }
            val result = runCatching { call(server.localPort) }
            worker.join(5_000)
            return request to result
        }
    }

    @Test
    fun postSendsHeadersAndBodyAndReadsTheReply() {
        val (request, result) = serve("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok") { port ->
            SmallHttp.request(
                "http://127.0.0.1:$port/v1/chat/completions?a=b", mapOf("Authorization" to "Bearer key"),
                "{}".toByteArray(), timeoutMs = 3_000, maxBytes = 100,
            )
        }
        assertEquals("ok", result.getOrThrow().text())
        assertTrue(result.getOrThrow().ok)
        assertTrue(request, request.startsWith("POST /v1/chat/completions?a=b HTTP/1.1\r\nHost: 127.0.0.1:"))
        assertTrue(request, "\r\nAuthorization: Bearer key\r\n" in request)
        assertTrue(request, request.endsWith("\r\n\r\n{}"))
    }

    @Test
    fun anErrorCodeKeepsItsBody() {
        val (_, result) = serve("HTTP/1.1 400 Bad Request\r\n\r\n{\"error\":1}") { port ->
            SmallHttp.request("http://127.0.0.1:$port", emptyMap(), timeoutMs = 3_000, maxBytes = 100)
        }
        assertEquals(400, result.getOrThrow().code)
        assertFalse(result.getOrThrow().ok)
        assertEquals("{\"error\":1}", result.getOrThrow().text())
    }

    @Test
    fun aSlowServerDoesNotHoldTheCaller() {
        val start = System.nanoTime()
        val (_, result) = serve("HTTP/1.1 200 OK\r\n\r\n", waitMs = 1_500) { port ->
            SmallHttp.request("http://127.0.0.1:$port/", emptyMap(), timeoutMs = 300, maxBytes = 100)
        }
        assertTrue(result.exceptionOrNull().toString(), result.exceptionOrNull() is SocketTimeoutException)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 4_000)
    }

    @Test
    fun aReplyThatTricklesInIsGivenUp() {
        var now = 1_000L
        val input = SmallHttp.LimitedInput(ByteArray(100).inputStream(), limitMs = 400L) { now }
        val buffer = ByteArray(10)
        assertEquals(10, input.read(buffer))
        now += 399
        assertEquals(10, input.read(buffer))
        now += 1
        assertThrows(SocketTimeoutException::class.java) { input.read(buffer) }
    }

    @Test
    fun plainHttpNeverGoesToTheInternet() {
        listOf("http://8.8.8.8/v1/chat/completions", "HTTP://[2001:4860:4860::8888]:11434/").forEach {
            assertThrows(PlainHttpRefusedException::class.java) {
                SmallHttp.request(it, mapOf("Authorization" to "Bearer key"), "{}".toByteArray(), timeoutMs = 300, maxBytes = 100)
            }
        }
    }

    @Test
    fun theFirstLineAndTheHeadersCannotBeBroken() {
        val head = SmallHttp.head(URL("http://192.168.1.5:8123/local/my photo\u00e7.png"), emptyMap(), null)
        assertTrue(head, head.startsWith("GET /local/my%20photo%C3%A7.png HTTP/1.1\r\nHost: 192.168.1.5:8123\r\n"))
        assertTrue(SmallHttp.head(URL("http://192.168.1.5"), emptyMap(), null).startsWith("GET / HTTP/1.1\r\nHost: 192.168.1.5\r\n"))
        assertThrows(IllegalArgumentException::class.java) {
            SmallHttp.head(URL("http://192.168.1.5/"), mapOf("Authorization" to "Bearer a\r\nX: y"), null)
        }
    }

    @Test
    fun chunksAndInterimRepliesAreRead() {
        val chunked = "HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4;x=y\r\nwiki\r\n5\r\npedia\r\n0\r\n\r\n"
        assertEquals("wikipedia", reply(chunked).text())
        assertArrayEquals(ByteArray(0), reply("HTTP/1.1 204 No Content\r\n\r\n").body)
        assertEquals("to the end", reply("HTTP/1.0 200 OK\r\n\r\nto the end").text())
    }

    @Test
    fun brokenRepliesAreRefused() {
        assertThrows(EOFException::class.java) { reply("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nshort") }
        assertThrows(EOFException::class.java) { reply("HTTP/1.1 200 OK\r\nX: ") }
        assertThrows(ProtocolException::class.java) { reply("hello\r\n\r\n") }
        assertThrows(ProtocolException::class.java) { reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n") }
        assertThrows(ProtocolException::class.java) { reply("HTTP/1.1 100 Continue\r\n\r\n".repeat(6)) }
        assertThrows(ProtocolException::class.java) { reply("HTTP/1.1 200 OK\r\n" + "A: b\r\n".repeat(200) + "\r\n") }
    }

    @Test
    fun aReplyThatIsTooLargeIsRefusedInEveryForm() {
        val body = "x".repeat(20)
        listOf(
            "HTTP/1.1 200 OK\r\nContent-Length: 20\r\n\r\n$body",
            "HTTP/1.1 200 OK\r\nContent-Length: 99999999999\r\n\r\n$body",
            "HTTP/1.1 200 OK\r\n\r\n$body",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n14\r\n$body\r\n0\r\n\r\n",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n7fffffff\r\n$body",
        ).forEach { text ->
            val error = assertThrows(IOException::class.java) { reply(text, maxBytes = 10) }
            assertEquals("reply too large", error.message)
        }
        assertEquals(20, reply("HTTP/1.1 200 OK\r\nContent-Length: 20\r\n\r\n$body", maxBytes = 20).body.size)
    }
}

package io.github.leekin2.xhyperisland.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class HaErrorTest {

    @Test
    fun handshakeStatusCodesMapToExpectedKinds() {
        assertEquals(HaError.Kind.NOT_FOUND, HaWebSocketClient.classifyHandshake("HTTP/1.1 404 Not Found").kind)
        assertEquals(HaError.Kind.BLOCKED, HaWebSocketClient.classifyHandshake("HTTP/1.1 401 Unauthorized").kind)
        assertEquals(HaError.Kind.BLOCKED, HaWebSocketClient.classifyHandshake("HTTP/1.1 403 Forbidden").kind)
        assertEquals(HaError.Kind.GATEWAY, HaWebSocketClient.classifyHandshake("HTTP/1.1 502 Bad Gateway").kind)
        assertEquals(HaError.Kind.GATEWAY, HaWebSocketClient.classifyHandshake("HTTP/1.1 503 Service Unavailable").kind)
        assertEquals(HaError.Kind.HANDSHAKE, HaWebSocketClient.classifyHandshake("HTTP/1.1 500 Internal Server Error").kind)
    }

    @Test
    fun networkExceptionsMapToExpectedKinds() {
        assertEquals(HaError.Kind.TLS, HaWebSocketClient.classifyThrowable(SSLPeerUnverifiedException("bad cert")).kind)
        assertEquals(HaError.Kind.TLS, HaWebSocketClient.classifyThrowable(SSLHandshakeException("handshake")).kind)
        assertEquals(HaError.Kind.TLS, HaWebSocketClient.classifyThrowable(SSLException("ssl")).kind)
        assertEquals(HaError.Kind.DNS, HaWebSocketClient.classifyThrowable(UnknownHostException("ha.local")).kind)
        assertEquals(
            HaError.Kind.TIMEOUT,
            HaWebSocketClient.classifyThrowable(SocketTimeoutException("timed out"), authenticated = false).kind,
        )
        assertEquals(
            HaError.Kind.HEARTBEAT,
            HaWebSocketClient.classifyThrowable(SocketTimeoutException("read timed out"), authenticated = true).kind,
        )
        assertEquals(HaError.Kind.REFUSED, HaWebSocketClient.classifyThrowable(ConnectException("refused")).kind)
        assertEquals(HaError.Kind.CLOSED, HaWebSocketClient.classifyThrowable(EOFException("eof")).kind)
        assertEquals(HaError.Kind.ADDRESS, HaWebSocketClient.classifyThrowable(IllegalArgumentException("bad")).kind)
    }

    @Test
    fun errorLogFormatExcludesSensitiveExceptionMessages() {
        val err = HaWebSocketClient.classifyThrowable(
            UnknownHostException("https://secret-host.example.com:8123"),
        )
        val formatted = err.formatForLog()
        assertTrue(formatted.startsWith("DNS"))
        assertFalse(formatted.contains("secret-host"))
        assertFalse(formatted.contains("8123"))
    }
}

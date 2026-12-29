package io.github.leekin2.xhyperisland.homeassistant

import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.SecureRandom
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal class HaWebSocketClient(
    private val rawUrl: String,
    private val accessToken: String,
    private val listener: Listener,
) {

    interface Listener {
        fun onAuthenticated()
        fun onJson(message: org.json.JSONObject)
        fun onFailure(error: HaError)
        fun onStopped()
    }

    private val writeLock = Any()
    private val pending = ArrayDeque<String>()

    @Volatile private var socket: Socket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var authenticated = false
    @Volatile private var stopped = false
    @Volatile private var finished = false
    private var thread: Thread? = null
    private var heartbeatThread: Thread? = null

    fun start() {
        if (thread != null) return
        thread = Thread({ run() }, THREAD_NAME).apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        stopped = true
        runCatching { socket?.close() }
    }

    fun send(text: String) {
        synchronized(writeLock) {
            if (stopped) return
            if (!authenticated) {
                pending.addLast(text)
                return
            }
        }
        writeText(text)
    }

    private fun run() {
        try {
            val resolved = resolveTarget(rawUrl)

            val connection = if (resolved.secure) secureSocket() else Socket()
            connection.tcpNoDelay = true
            connection.connect(InetSocketAddress(resolved.host, resolved.port), CONNECT_TIMEOUT_MS)
            socket = connection
            connection.soTimeout = HANDSHAKE_TIMEOUT_MS

            val input = BufferedInputStream(connection.getInputStream())
            val stream = BufferedOutputStream(connection.getOutputStream())
            output = stream

            handshake(input, stream, resolved)
            writeFrame(OPCODE_TEXT, authFrame().toByteArray(Charsets.UTF_8))

            connection.soTimeout = READ_TIMEOUT_MS
            startHeartbeat()

            readLoop(input)
            if (!stopped) fail(HaError(HaError.Kind.CLOSED, "disconnected"))
        } catch (t: Throwable) {
            if (stopped) {
                notifyStopped()
            } else {
                fail(classifyThrowable(t, authenticated))
            }
        } finally {
            heartbeatThread?.interrupt()
            heartbeatThread = null
            runCatching { socket?.close() }
            socket = null
            output = null
        }
    }

    /** A bare SSL socket accepts a certificate issued for any host, and the token goes out right after. */
    private fun secureSocket(): Socket {
        val socket = SSLSocketFactory.getDefault().createSocket() as SSLSocket
        socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        return socket
    }

    private fun resolveTarget(raw: String): Target {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw HaErrorException(HaError(HaError.Kind.ADDRESS, "empty"))
        val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val uri = runCatching { URI(withScheme) }
            .getOrElse { throw HaErrorException(HaError(HaError.Kind.ADDRESS, "syntax")) }
        val secure = when (uri.scheme?.lowercase()) {
            "https", "wss" -> true
            "http", "ws" -> false
            else -> throw HaErrorException(HaError(HaError.Kind.ADDRESS, "scheme"))
        }
        val host = uri.host ?: authorityHost(uri)
        if (host.isNullOrBlank()) {
            throw HaErrorException(HaError(HaError.Kind.ADDRESS, "missing_host"))
        }
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
        return Target(host, port, websocketPath(uri.path.orEmpty()), secure)
    }

    private fun authorityHost(uri: URI): String? {
        val authority = uri.authority ?: uri.schemeSpecificPart ?: return null
        return authority.substringAfterLast('@').substringBefore(':').takeIf { it.isNotBlank() }
    }

    private data class Target(val host: String, val port: Int, val path: String, val secure: Boolean)

    private fun websocketPath(path: String): String {
        val normalized = if (path.isBlank()) "" else path.trimEnd('/')
        return if (normalized.endsWith(WEBSOCKET_PATH)) normalized else normalized + WEBSOCKET_PATH
    }

    private fun authFrame(): String =
        "{\"type\":\"auth\",\"access_token\":${org.json.JSONObject.quote(accessToken)}}"

    private fun startHeartbeat() {
        if (heartbeatThread != null) return
        heartbeatThread = Thread({
            while (!stopped && !finished) {
                try {
                    Thread.sleep(HEARTBEAT_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (stopped || finished) break
                if (!authenticated) continue
                try {
                    writeFrame(OPCODE_PING, HEARTBEAT_PAYLOAD)
                } catch (t: Throwable) {
                    fail(HaError(HaError.Kind.HEARTBEAT, t.javaClass.simpleName))
                    break
                }
            }
        }, HEARTBEAT_THREAD_NAME).apply {
            isDaemon = true
            start()
        }
    }

    private fun handshake(input: InputStream, stream: OutputStream, target: Target) {
        val random = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = Base64.encodeToString(random, Base64.NO_WRAP)
        val defaultPort = if (target.secure) 443 else 80
        val hostHeader = if (target.port == defaultPort) {
            target.host
        } else {
            "${target.host}:${target.port}"
        }
        val request = buildString {
            append("GET ").append(target.path).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: ").append(key).append("\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("\r\n")
        }
        stream.write(request.toByteArray(Charsets.US_ASCII))
        stream.flush()

        val statusLine = readLine(input)
            ?: throw HaErrorException(HaError(HaError.Kind.HANDSHAKE, "no_response"))
        if (!statusLine.contains(" 101")) {
            throw HaErrorException(classifyHandshake(statusLine))
        }
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
        }
    }

    private fun readLoop(input: InputStream) {
        val message = ByteArrayOutputStream()
        while (!stopped) {
            val first = input.read()
            if (first < 0) throw EOFException("eof")
            val fin = first and 0x80 != 0
            val opcode = first and 0x0F
            val second = input.read()
            if (second < 0) throw EOFException("eof")
            val masked = second and 0x80 != 0
            var length = (second and 0x7F).toLong()
            if (length == 126L) {
                length = readUnsigned(input, 2)
            } else if (length == 127L) {
                length = readUnsigned(input, 8)
            }
            if (length < 0 || length > MAX_PAYLOAD_BYTES) {
                throw HaErrorException(HaError(HaError.Kind.PROTOCOL, "payload_too_large"))
            }
            val maskKey = if (masked) readFully(input, 4) else null
            val payload = readFully(input, length.toInt())
            if (maskKey != null) {
                for (index in payload.indices) {
                    payload[index] = (payload[index].toInt() xor maskKey[index and 3].toInt()).toByte()
                }
            }
            when (opcode) {
                OPCODE_TEXT, OPCODE_BINARY, OPCODE_CONTINUATION -> {
                    if (message.size() + payload.size > MAX_PAYLOAD_BYTES) {
                        throw HaErrorException(HaError(HaError.Kind.PROTOCOL, "message_too_large"))
                    }
                    message.write(payload)
                    if (fin) {
                        val text = message.toString(Charsets.UTF_8.name())
                        message.reset()
                        dispatch(text)
                    }
                }
                OPCODE_PING -> writeFrame(OPCODE_PONG, payload)
                OPCODE_PONG -> Unit
                OPCODE_CLOSE -> throw HaErrorException(classifyClose(payload))
                else -> Unit
            }
        }
    }

    private fun classifyClose(payload: ByteArray): HaError {
        if (payload.size < 2) return HaError(HaError.Kind.CLOSED, "close")
        val code = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        val kind = when (code) {
            1002, 1003, 1009 -> HaError.Kind.PROTOCOL
            else -> HaError.Kind.CLOSED
        }
        return HaError(kind, "close_$code")
    }

    private fun dispatch(text: String) {
        val json = runCatching { org.json.JSONObject(text) }.getOrNull() ?: return
        when (json.optString("type")) {
            "auth_required" -> Unit
            "auth_ok" -> {
                authenticated = true
                flushPending()
                listener.onAuthenticated()
            }
            "auth_invalid" -> {
                throw HaErrorException(HaError(HaError.Kind.AUTH, "auth_invalid"))
            }
        }
        listener.onJson(json)
    }

    private fun flushPending() {
        val queued = synchronized(writeLock) {
            if (pending.isEmpty()) return
            pending.toList().also { pending.clear() }
        }
        queued.forEach(::writeText)
    }

    private fun writeText(text: String) = writeFrame(OPCODE_TEXT, text.toByteArray(Charsets.UTF_8))

    private fun writeFrame(opcode: Int, payload: ByteArray) {
        val stream = output ?: return
        val frame = ByteArrayOutputStream(payload.size + 14)
        frame.write(0x80 or opcode)
        when {
            payload.size < 126 -> frame.write(0x80 or payload.size)
            payload.size < 0x10000 -> {
                frame.write(0x80 or 126)
                frame.write((payload.size ushr 8) and 0xFF)
                frame.write(payload.size and 0xFF)
            }
            else -> {
                frame.write(0x80 or 127)
                var shift = 56
                while (shift >= 0) {
                    frame.write(((payload.size.toLong() ushr shift) and 0xFF).toInt())
                    shift -= 8
                }
            }
        }
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        frame.write(mask)
        for (index in payload.indices) {
            frame.write((payload[index].toInt() xor mask[index and 3].toInt()) and 0xFF)
        }
        synchronized(writeLock) {
            stream.write(frame.toByteArray())
            stream.flush()
        }
    }

    private fun fail(error: HaError) {
        if (finished) return
        finished = true
        listener.onFailure(error)
    }

    private fun notifyStopped() {
        if (finished) return
        finished = true
        listener.onStopped()
    }

    private fun readFully(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buffer, offset, count - offset)
            if (read < 0) throw EOFException("eof")
            offset += read
        }
        return buffer
    }

    private fun readUnsigned(input: InputStream, bytes: Int): Long {
        val raw = readFully(input, bytes)
        var value = 0L
        raw.forEach { value = (value shl 8) or (it.toLong() and 0xFF) }
        return value
    }

    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) return buffer.takeIf { it.size() > 0 }?.toString(Charsets.ISO_8859_1.name())
            if (byte == '\n'.code) break
            if (byte != '\r'.code) buffer.write(byte)
            if (buffer.size() > MAX_HEADER_LINE) {
                throw HaErrorException(HaError(HaError.Kind.PROTOCOL, "header_too_long"))
            }
        }
        return buffer.toString(Charsets.ISO_8859_1.name())
    }

    internal class HaErrorException(val error: HaError) : IllegalStateException(error.formatForLog())

    internal companion object {
        private const val THREAD_NAME = "HyperIsland-HA-WS"
        private const val HEARTBEAT_THREAD_NAME = "HyperIsland-HA-Ping"
        private const val WEBSOCKET_PATH = "/api/websocket"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val HANDSHAKE_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 75_000
        private const val HEARTBEAT_INTERVAL_MS = 25_000L
        private val HEARTBEAT_PAYLOAD = ByteArray(0)
        private const val MAX_PAYLOAD_BYTES = 8 * 1024 * 1024
        private const val MAX_HEADER_LINE = 8 * 1024
        private const val OPCODE_CONTINUATION = 0x0
        private const val OPCODE_TEXT = 0x1
        private const val OPCODE_BINARY = 0x2
        private const val OPCODE_CLOSE = 0x8
        private const val OPCODE_PING = 0x9
        private const val OPCODE_PONG = 0xA
        private val STATUS_CODE_REGEX = Regex("""\b(\d{3})\b""")

        fun classifyHandshake(statusLine: String): HaError {
            val code = STATUS_CODE_REGEX.find(statusLine.substringAfter(' ', statusLine))
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
            return when (code) {
                404 -> HaError(HaError.Kind.NOT_FOUND, "404")
                401, 403 -> HaError(HaError.Kind.BLOCKED, code.toString())
                502, 503, 504 -> HaError(HaError.Kind.GATEWAY, code.toString())
                else -> HaError(HaError.Kind.HANDSHAKE, code?.toString() ?: "invalid_status")
            }
        }

        fun classifyThrowable(t: Throwable, authenticated: Boolean = false): HaError = when (t) {
            is HaErrorException -> t.error
            is SSLPeerUnverifiedException -> HaError(HaError.Kind.TLS, "peer_unverified")
            is SSLHandshakeException -> HaError(HaError.Kind.TLS, "handshake")
            is SSLException -> HaError(HaError.Kind.TLS, "ssl")
            is UnknownHostException -> HaError(HaError.Kind.DNS, "unknown_host")
            is SocketTimeoutException -> if (authenticated) {
                HaError(HaError.Kind.HEARTBEAT, "read_timeout")
            } else {
                HaError(HaError.Kind.TIMEOUT, "timeout")
            }
            is ConnectException -> HaError(HaError.Kind.REFUSED, "refused")
            is EOFException -> HaError(HaError.Kind.CLOSED, "eof")
            is IllegalArgumentException -> HaError(HaError.Kind.ADDRESS, "invalid_address")
            else -> HaError(HaError.Kind.UNKNOWN, t.javaClass.simpleName)
        }
    }
}

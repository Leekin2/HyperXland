package io.github.leekin2.xhyperisland.core.net

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL

internal class HttpReply(val code: Int, val body: ByteArray) {
    val ok: Boolean get() = code in 200..299
    fun text(): String = body.toString(Charsets.UTF_8)
}

/** http:// was asked for a server on the internet, where anyone on the way could read along. */
internal class PlainHttpRefusedException : IOException("http:// is only used in the home network")

/**
 * One request and one reply of limited size: POST when there is a body, GET otherwise.
 *
 * Android refuses http:// in System UI and in this app for every host except localhost, but servers at home
 * often speak nothing else. Those requests go over a socket of their own, and only inside the home network.
 */
internal object SmallHttp {

    private const val BUFFER = 8 * 1024
    private const val MAX_LINE = 8 * 1024
    private const val MAX_HEADERS = 100
    private const val MAX_INTERIM_REPLIES = 5
    private const val MAX_ADDRESSES = 2
    private const val SLOW_REPLY_FACTOR = 4L

    fun request(
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null,
        timeoutMs: Int,
        maxBytes: Int,
    ): HttpReply {
        val target = URL(url)
        return if (target.protocol.equals("http", ignoreCase = true)) {
            plain(target, headers, body, timeoutMs, maxBytes)
        } else {
            system(target, headers, body, timeoutMs, maxBytes)
        }
    }

    private fun system(target: URL, headers: Map<String, String>, body: ByteArray?, timeoutMs: Int, maxBytes: Int): HttpReply {
        val connection = target.openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            headers.forEach(connection::setRequestProperty)
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            HttpReply(code, stream?.use { readToEnd(LimitedInput(it, SLOW_REPLY_FACTOR * timeoutMs), maxBytes) } ?: ByteArray(0))
        } finally {
            connection.disconnect()
        }
    }

    private fun plain(target: URL, headers: Map<String, String>, body: ByteArray?, timeoutMs: Int, maxBytes: Int): HttpReply {
        val addresses = LocalNetwork.addresses(target.host).filter(LocalNetwork::isLocal)
        if (addresses.isEmpty()) throw PlainHttpRefusedException()
        val port = if (target.port > 0) target.port else target.defaultPort
        return connect(addresses, port, timeoutMs).use { socket ->
            val output = BufferedOutputStream(socket.getOutputStream())
            output.write(head(target, headers, body).toByteArray(Charsets.ISO_8859_1))
            if (body != null) output.write(body)
            output.flush()
            readReply(BufferedInputStream(TimedInput(socket, timeoutMs), BUFFER), maxBytes)
        }
    }

    private fun connect(addresses: List<InetAddress>, port: Int, timeoutMs: Int): Socket {
        var failure: IOException? = null
        for (address in addresses.take(MAX_ADDRESSES)) {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(address, port), timeoutMs)
                return socket
            } catch (e: IOException) {
                runCatching { socket.close() }
                failure = e
            }
        }
        throw failure ?: ConnectException()
    }

    internal fun head(target: URL, headers: Map<String, String>, body: ByteArray?): String = buildString {
        append(if (body == null) "GET " else "POST ").append(path(target)).append(" HTTP/1.1\r\n")
        append("Host: ").append(target.host)
        if (target.port > 0 && target.port != target.defaultPort) append(':').append(target.port)
        append("\r\nConnection: close\r\nAccept-Encoding: identity\r\n")
        headers.forEach { (name, value) ->
            require(value.none { it == '\r' || it == '\n' }) { "line break in $name" }
            append(name).append(": ").append(value).append("\r\n")
        }
        if (body != null) append("Content-Length: ").append(body.size).append("\r\n")
        append("\r\n")
    }

    /** Spaces, line breaks and non-English letters are not allowed in the first line of a request. */
    private fun path(target: URL): String {
        val file = target.file.ifEmpty { "/" }.let { if (it.startsWith("/")) it else "/$it" }
        return buildString {
            for (byte in file.toByteArray(Charsets.UTF_8)) {
                val value = byte.toInt() and 0xFF
                if (value in 0x21..0x7E) append(value.toChar()) else append('%').append("%02X".format(value))
            }
        }
    }

    internal fun readReply(input: InputStream, maxBytes: Int): HttpReply {
        repeat(MAX_INTERIM_REPLIES) {
            val code = readLine(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw ProtocolException("status line")
            val headers = readHeaders(input)
            if (code in 100..199) return@repeat
            if (code == 204 || code == 304) return HttpReply(code, ByteArray(0))
            val length = headers["content-length"]?.toLongOrNull()
            val body = when {
                headers["transfer-encoding"].orEmpty().contains("chunked", ignoreCase = true) -> readChunked(input, maxBytes)
                length != null -> readExactly(input, length, maxBytes)
                else -> readToEnd(input, maxBytes)
            }
            return HttpReply(code, body)
        }
        throw ProtocolException("no final reply")
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = HashMap<String, String>()
        repeat(MAX_HEADERS) {
            val line = readLine(input)
            if (line.isEmpty()) return headers
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
        }
        throw ProtocolException("too many headers")
    }

    private fun readChunked(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = readLine(input).substringBefore(';').trim().toIntOrNull(16)
            if (size == null || size < 0) throw ProtocolException("chunk size")
            if (size == 0) return out.toByteArray()
            copy(input, out, size, maxBytes)
            if (readLine(input).isNotEmpty()) throw ProtocolException("chunk end")
        }
    }

    private fun readExactly(input: InputStream, length: Long, maxBytes: Int): ByteArray {
        if (length < 0) throw ProtocolException("length")
        if (length > maxBytes) throw tooLarge()
        val out = ByteArrayOutputStream(length.toInt())
        copy(input, out, length.toInt(), maxBytes)
        return out.toByteArray()
    }

    private fun readToEnd(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            if (read > maxBytes - out.size()) throw tooLarge()
            out.write(buffer, 0, read)
        }
    }

    private fun copy(input: InputStream, out: ByteArrayOutputStream, count: Int, maxBytes: Int) {
        if (count > maxBytes - out.size()) throw tooLarge()
        val buffer = ByteArray(BUFFER)
        var left = count
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size))
            if (read < 0) throw EOFException("reply cut off")
            out.write(buffer, 0, read)
            left -= read
        }
    }

    private fun readLine(input: InputStream): String {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) throw EOFException("reply cut off")
            if (byte == '\n'.code) return line.toString(Charsets.ISO_8859_1.name()).removeSuffix("\r")
            line.write(byte)
            if (line.size() > MAX_LINE) throw ProtocolException("line too long")
        }
    }

    private fun tooLarge() = IOException("reply too large")

    /** A server that sends a little now and then must not hold the caller for ever. */
    internal class LimitedInput(
        input: InputStream,
        limitMs: Long,
        private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    ) : FilterInputStream(input) {
        private val end = nowMs() + limitMs

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (nowMs() >= end) throw SocketTimeoutException("timeout")
            return super.read(buffer, offset, length)
        }
    }

    /** Gives up when the whole reply takes too long, not only when a single read does. */
    private class TimedInput(private val socket: Socket, timeoutMs: Int) : FilterInputStream(socket.getInputStream()) {
        private val end = System.nanoTime() + timeoutMs * 1_000_000L

        override fun read(): Int {
            setTimeout()
            return super.read()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            setTimeout()
            return super.read(buffer, offset, length)
        }

        private fun setTimeout() {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) throw SocketTimeoutException("timeout")
            socket.soTimeout = left.toInt()
        }
    }
}

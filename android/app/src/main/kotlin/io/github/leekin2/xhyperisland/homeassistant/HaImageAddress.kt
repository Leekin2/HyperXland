package io.github.leekin2.xhyperisland.homeassistant

import java.net.URL

/**
 * Where a picture named by Home Assistant is fetched from. A picture can also point to another site (an album
 * cover, for example); [own] is true only for the server the user entered, the one place the access token may go.
 */
internal data class HaImageAddress(val url: String, val own: Boolean) {

    companion object {
        private const val SOCKET_PATH = "/api/websocket"

        /** [server] is the address typed by the user, [picture] the `entity_picture` of an entity. */
        fun of(server: String, picture: String): HaImageAddress {
            val base = httpBase(server)
            if (picture.startsWith("http://", ignoreCase = true) || picture.startsWith("https://", ignoreCase = true)) {
                val origin = origin(picture)
                return HaImageAddress(picture, own = origin != null && origin == origin(base))
            }
            val path = if (picture.startsWith("/")) picture else "/$picture"
            // Behind a reverse proxy the server may already have put its path prefix in front.
            val prefix = base.substringAfter("://").substringAfter('/', "")
            val root = if (prefix.isEmpty()) base else base.removeSuffix("/$prefix")
            return HaImageAddress(if (prefix.isNotEmpty() && path.startsWith("/$prefix/")) root + path else base + path, own = true)
        }

        /** The same server for pictures: http(s) instead of ws(s), without the path of the web socket. */
        private fun httpBase(server: String): String {
            val url = server.trim().trimEnd('/')
            val secure = url.startsWith("wss://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
            return (if (secure) "https://" else "http://") + url.substringAfter("://").removeSuffix(SOCKET_PATH).trimEnd('/')
        }

        /** Scheme, host and port, or null for an address that two parsers could read differently. */
        private fun origin(url: String): String? {
            val parsed = runCatching { URL(url) }.getOrNull() ?: return null
            if (parsed.host.isNullOrEmpty() || parsed.authority.any { it == '@' || it == '\\' || it.isWhitespace() }) return null
            val port = if (parsed.port > 0) parsed.port else parsed.defaultPort
            return "${parsed.protocol}://${parsed.host}:$port".lowercase()
        }
    }
}

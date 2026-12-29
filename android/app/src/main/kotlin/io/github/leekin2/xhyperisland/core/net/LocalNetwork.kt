package io.github.leekin2.xhyperisland.core.net

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/** Tells servers in the home network from servers on the internet. */
internal object LocalNetwork {

    private val HOME_SUFFIXES = listOf(".local", ".lan", ".home", ".internal", ".home.arpa")

    /** The phone itself or a device in the home network. */
    fun isLocal(address: InetAddress): Boolean = address.isLoopbackAddress || isNearby(address)

    /** Link-local, private, shared (100.64.0.0/10, used by Tailscale) and unique local addresses; Android 17 guards them with a permission. */
    fun isNearby(address: InetAddress): Boolean {
        if (address.isLoopbackAddress) return false
        if (address.isLinkLocalAddress || address.isSiteLocalAddress) return true
        val bytes = address.address
        return when (address) {
            is Inet4Address -> bytes[0].toInt() == 100 && (bytes[1].toInt() and 0xC0) == 0x40
            is Inet6Address -> (bytes[0].toInt() and 0xFE) == 0xFC
            else -> false
        }
    }

    /** Whether the server typed by the user is in the home network. Looks the name up: not for the main thread. */
    fun isNearbyServer(url: String, lookUp: (String) -> List<InetAddress> = ::addresses): Boolean {
        val host = hostOf(url) ?: return false
        val found = runCatching { lookUp(host) }.getOrDefault(emptyList())
        if (found.isNotEmpty()) return found.any(::isNearby)
        // Without the permission even looking up a home name can fail.
        return ('.' !in host && ':' !in host) || HOME_SUFFIXES.any { host.endsWith(it, ignoreCase = true) }
    }

    /** The host of an address typed by the user; the scheme may be missing. */
    fun hostOf(url: String): String? {
        val text = url.trim()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(if ("://" in text) text else "http://$text") }.getOrNull() ?: return null
        // URI knows no host for names with an underscore, such as http://home_server:8123.
        val host = uri.host ?: uri.authority?.substringAfterLast('@')?.substringBefore(':')
        return host?.takeIf { it.isNotBlank() }
    }

    fun addresses(host: String): List<InetAddress> = InetAddress.getAllByName(host).toList()
}

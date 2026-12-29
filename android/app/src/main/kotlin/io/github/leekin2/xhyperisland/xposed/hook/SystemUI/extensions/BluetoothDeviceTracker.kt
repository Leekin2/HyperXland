package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

/** One Bluetooth broadcast, together with what had to be asked from the Bluetooth service. */
internal data class BluetoothSignal(
    val kind: Kind,
    val address: String,
    val name: String? = null,
    val paired: Boolean = true,
    /** The radio of this link, as in `BluetoothDevice.EXTRA_TRANSPORT`; 0 when the broadcast does not say. */
    val transport: Int = 0,
    /** Whether any link to the device is open now; null when the system did not answer. */
    val linked: Boolean? = null,
    val battery: Int? = null,
) {
    enum class Kind { LINK_UP, LINK_DOWN, PAIRED, BATTERY }
}

/**
 * Turns the raw Bluetooth broadcasts into news worth an island. Dual-mode devices open and close one
 * link per radio, and apps open links to sensors that were never paired; neither is news by itself.
 */
internal class BluetoothDeviceTracker {

    enum class News { CONNECTED, DISCONNECTED, BATTERY }

    private class Device {
        var name: String? = null
        var links = 0
        var connected: Boolean? = null
        var battery: Int? = null
    }

    private class Report(val news: News, val address: String, val name: String, val atMillis: Long)

    private val devices = HashMap<String, Device>()
    private var lastReport: Report? = null

    fun name(address: String): String? = devices[address]?.name

    /** The level reported since the device connected; an older one may be long out of date. */
    fun battery(address: String): Int? = devices[address]?.battery

    fun onSignal(signal: BluetoothSignal, nowMillis: Long): News? {
        val known = devices[signal.address]
        if (known == null && !signal.paired) return null
        val device = known ?: Device().also { devices[signal.address] = it }
        signal.name?.let { device.name = it }
        val news = when (signal.kind) {
            BluetoothSignal.Kind.LINK_UP -> linkUp(device, signal)
            BluetoothSignal.Kind.LINK_DOWN -> linkDown(device, signal)
            BluetoothSignal.Kind.PAIRED -> if (signal.linked == true) connect(device) else null
            BluetoothSignal.Kind.BATTERY -> battery(device, signal)
        }
        return news?.takeUnless { isOtherHalf(it, signal.address, device.name, nowMillis) }
    }

    private fun linkUp(device: Device, signal: BluetoothSignal): News? {
        if (!signal.paired) return null
        val radio = radio(signal.transport)
        // The same radio cannot connect twice: the end of the earlier link was missed.
        if (device.links and radio != 0) {
            device.links = 0
            device.connected = false
        }
        device.links = device.links or radio
        signal.battery?.let { device.battery = it }
        return connect(device)
    }

    private fun connect(device: Device): News? {
        if (device.connected == true) return null
        device.connected = true
        return News.CONNECTED
    }

    private fun linkDown(device: Device, signal: BluetoothSignal): News? {
        device.links = device.links and radio(signal.transport).inv()
        if (signal.linked ?: (device.links != 0)) return null
        val wasConnected = device.connected != false
        device.links = 0
        device.battery = null
        device.connected = false
        return if (wasConnected) News.DISCONNECTED else null
    }

    private fun battery(device: Device, signal: BluetoothSignal): News? {
        // A device that was already connected when System UI started.
        if (device.connected == null) device.connected = signal.linked
        if (device.connected != true) return null
        val changed = signal.battery != device.battery
        device.battery = signal.battery
        return if (changed && signal.battery != null) News.BATTERY else null
    }

    /** Some earbuds are two paired devices with one name, which connect and disconnect together. */
    private fun isOtherHalf(news: News, address: String, name: String?, nowMillis: Long): Boolean {
        if (news == News.BATTERY || name == null) return false
        val last = lastReport
        if (last != null && last.news == news && last.name == name && last.address != address &&
            nowMillis - last.atMillis in 0..SAME_NEWS_MILLIS
        ) {
            return true
        }
        lastReport = Report(news, address, name, nowMillis)
        return false
    }

    private companion object {
        const val SAME_NEWS_MILLIS = 5_000L
        const val CLASSIC = 1
        const val LOW_ENERGY = 2

        fun radio(transport: Int): Int = when (transport) {
            CLASSIC, LOW_ENERGY -> transport
            else -> CLASSIC or LOW_ENERGY
        }
    }
}

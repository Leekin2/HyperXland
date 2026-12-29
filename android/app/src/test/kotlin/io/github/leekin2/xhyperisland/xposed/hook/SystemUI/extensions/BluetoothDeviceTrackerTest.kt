package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.BluetoothDeviceTracker.News
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.BluetoothSignal.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BluetoothDeviceTrackerTest {

    private val tracker = BluetoothDeviceTracker()
    private var now = 0L

    private fun send(
        kind: Kind,
        address: String = HEADSET,
        name: String? = null,
        paired: Boolean = true,
        transport: Int = CLASSIC,
        linked: Boolean? = kind != Kind.LINK_DOWN,
        battery: Int? = null,
        afterMillis: Long = 100,
    ): News? {
        now += afterMillis
        return tracker.onSignal(BluetoothSignal(kind, address, name, paired, transport, linked, battery), now)
    }

    @Test
    fun `a second radio is not a second connection`() {
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, transport = LOW_ENERGY))
        assertNull(send(Kind.LINK_UP, transport = CLASSIC))
        assertNull(send(Kind.LINK_DOWN, transport = LOW_ENERGY, linked = true))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, transport = CLASSIC))
    }

    @Test
    fun `links that end together are reported once`() {
        send(Kind.LINK_UP, transport = LOW_ENERGY)
        send(Kind.LINK_UP, transport = CLASSIC)
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, transport = LOW_ENERGY))
        assertNull(send(Kind.LINK_DOWN, transport = CLASSIC))
    }

    @Test
    fun `the radios decide when the system does not answer`() {
        send(Kind.LINK_UP, transport = LOW_ENERGY, linked = null)
        send(Kind.LINK_UP, transport = CLASSIC, linked = null)
        assertNull(send(Kind.LINK_DOWN, transport = LOW_ENERGY, linked = null))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, transport = CLASSIC, linked = null))
    }

    @Test
    fun `broadcasts without a radio still work`() {
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, transport = 0, linked = null))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, transport = 0, linked = null))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, transport = 0, linked = null))
    }

    @Test
    fun `sensors that were never paired stay quiet`() {
        assertNull(send(Kind.LINK_UP, name = "Thermometer", paired = false))
        assertNull(send(Kind.BATTERY, paired = false, battery = 80))
        assertNull(send(Kind.LINK_DOWN, paired = false))
        assertNull(tracker.name(HEADSET))
    }

    @Test
    fun `a device is announced once it is paired`() {
        assertNull(send(Kind.LINK_UP, paired = false))
        assertEquals(News.CONNECTED, send(Kind.PAIRED, name = "Buds"))
        assertNull(send(Kind.LINK_UP, transport = LOW_ENERGY))
        assertNull(send(Kind.PAIRED))
    }

    @Test
    fun `pairing without a link is not a connection`() {
        assertNull(send(Kind.PAIRED, linked = false))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP))
    }

    @Test
    fun `a device that is unpaired while connected still says goodbye`() {
        send(Kind.LINK_UP, name = "Buds")
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, paired = false))
        assertEquals("Buds", tracker.name(HEADSET))
        assertNull(send(Kind.LINK_UP, paired = false))
    }

    @Test
    fun `one device does not borrow the battery of another`() {
        send(Kind.LINK_UP, address = HEADSET)
        send(Kind.BATTERY, address = HEADSET, battery = 40)
        send(Kind.LINK_UP, address = WATCH)
        assertEquals(40, tracker.battery(HEADSET))
        assertNull(tracker.battery(WATCH))
    }

    @Test
    fun `one device that leaves does not silence another`() {
        send(Kind.LINK_UP, address = HEADSET)
        send(Kind.LINK_UP, address = WATCH)
        send(Kind.LINK_DOWN, address = HEADSET)
        assertEquals(News.BATTERY, send(Kind.BATTERY, address = WATCH, battery = 70))
        assertNull(send(Kind.BATTERY, address = HEADSET, battery = 70, linked = false))
    }

    @Test
    fun `the battery of the last connection is forgotten`() {
        send(Kind.LINK_UP)
        send(Kind.BATTERY, battery = 20)
        send(Kind.LINK_DOWN)
        send(Kind.LINK_UP)
        assertNull(tracker.battery(HEADSET))
        assertEquals(News.BATTERY, send(Kind.BATTERY, battery = 20))
    }

    @Test
    fun `only a new level is news`() {
        send(Kind.LINK_UP, battery = 90)
        assertEquals(90, tracker.battery(HEADSET))
        assertNull(send(Kind.BATTERY, battery = 90))
        assertEquals(News.BATTERY, send(Kind.BATTERY, battery = 80))
        assertNull(send(Kind.BATTERY, battery = null))
        assertNull(tracker.battery(HEADSET))
    }

    @Test
    fun `devices connected before System UI started are recognised`() {
        assertEquals(News.BATTERY, send(Kind.BATTERY, address = HEADSET, battery = 60, linked = true))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, address = HEADSET))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, address = WATCH))
        assertNull(send(Kind.BATTERY, address = CAR, battery = 60, linked = false))
    }

    @Test
    fun `a missed end does not hide the next connection`() {
        assertEquals(News.CONNECTED, send(Kind.LINK_UP))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP))
    }

    @Test
    fun `a name that is missing later is remembered`() {
        send(Kind.LINK_UP, name = "Buds")
        send(Kind.LINK_DOWN, name = null)
        assertEquals("Buds", tracker.name(HEADSET))
        send(Kind.LINK_UP, name = "My buds")
        assertEquals("My buds", tracker.name(HEADSET))
    }

    @Test
    fun `two earbuds with one name are one device to the user`() {
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, address = LEFT, name = "Buds"))
        assertNull(send(Kind.LINK_UP, address = RIGHT, name = "Buds", afterMillis = 1_500))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN, address = RIGHT, afterMillis = 60_000))
        assertNull(send(Kind.LINK_DOWN, address = LEFT, afterMillis = 1_500))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, address = LEFT, afterMillis = 1_500))
    }

    @Test
    fun `devices with different names are both announced`() {
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, address = HEADSET, name = "Buds"))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, address = WATCH, name = "Watch"))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, address = CAR, name = null))
    }

    @Test
    fun `quick reconnects of the same device are reported`() {
        assertEquals(News.CONNECTED, send(Kind.LINK_UP, name = "Buds"))
        assertEquals(News.DISCONNECTED, send(Kind.LINK_DOWN))
        assertEquals(News.CONNECTED, send(Kind.LINK_UP))
    }

    private companion object {
        const val CLASSIC = 1
        const val LOW_ENERGY = 2
        const val HEADSET = "00:00:00:00:00:01"
        const val WATCH = "00:00:00:00:00:02"
        const val CAR = "00:00:00:00:00:03"
        const val LEFT = "00:00:00:00:00:04"
        const val RIGHT = "00:00:00:00:00:05"
    }
}

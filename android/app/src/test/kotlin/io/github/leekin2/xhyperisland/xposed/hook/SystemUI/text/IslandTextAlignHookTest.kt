package io.github.leekin2.xhyperisland.xposed.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.ref.WeakReference

class IslandTextAlignHookTest {

    private class FakeArea(val name: String) {
        val layoutListeners = mutableListOf<Any>()
    }

    private class FakeHost {
        var translationResetCount = 0
    }

    private class FakeRoot {
        var attachListenerCount = 0
    }

    private fun newRegistry() = TextAlignSlotRegistry<FakeRoot, FakeHost, FakeArea, Any>(
        addLayout = { area, listener -> area.layoutListeners.add(listener) },
        removeLayout = { area, listener -> area.layoutListeners.remove(listener) },
        addAttach = { root -> root.attachListenerCount++ },
        removeAttach = { root -> root.attachListenerCount = (root.attachListenerCount - 1).coerceAtLeast(0) },
        resetHost = { host -> host.translationResetCount++ },
    )

    @Test
    fun detachAndRebindDoesNotStackAttachOrLayoutListeners() {
        val registry = newRegistry()
        val root = FakeRoot()
        val host = FakeHost()
        val area = FakeArea("left")

        repeat(10) {
            registry.bind(root, host, area, side = 1) { Any() }
            assertEquals(1, root.attachListenerCount)
            assertEquals(1, area.layoutListeners.size)
            registry.release(root)
            assertEquals(0, root.attachListenerCount)
            assertEquals(0, area.layoutListeners.size)
        }
        assertEquals("a view that comes back without a bind keeps its position", 0, host.translationResetCount)

        registry.bind(root, host, area, side = 1) { Any() }
        registry.release(root, reset = true)
        assertEquals(1, host.translationResetCount)
    }

    @Test
    fun replacingTextHostOrAreaRemovesPreviousLayoutListener() {
        val registry = newRegistry()
        val root = FakeRoot()
        val host1 = FakeHost()
        val host2 = FakeHost()
        val area1 = FakeArea("left")
        val area2 = FakeArea("right")

        registry.bind(root, host1, area1, side = 1) { Any() }
        assertEquals(1, area1.layoutListeners.size)
        assertEquals(1, root.attachListenerCount)

        // Same root gets a new text host inside the same area
        registry.bind(root, host2, area1, side = 1) { Any() }
        assertEquals(1, area1.layoutListeners.size)
        assertEquals(1, root.attachListenerCount)

        assertEquals(1, host1.translationResetCount)

        // Same root moves to another area
        registry.bind(root, host2, area2, side = 2) { Any() }
        assertEquals(0, area1.layoutListeners.size)
        assertEquals(1, area2.layoutListeners.size)
        assertEquals(1, root.attachListenerCount)
    }

    @Test
    fun entryDoesNotStronglyRetainWeakHashMapKey() {
        val registry = newRegistry()
        val host = FakeHost()
        val area = FakeArea("left")
        var root: FakeRoot? = FakeRoot()
        val rootRef = WeakReference(root)

        val entry = registry.bind(root!!, host, area, side = 1) { Any() }
        assertNotNull(entry.textHostRef.get())
        assertEquals(1, registry.snapshot().size)

        root = null
        repeat(8) {
            System.gc()
            System.runFinalization()
            if (rootRef.get() == null && registry.snapshot().isEmpty()) return@repeat
            Thread.sleep(20L)
        }
        assertNull("WeakHashMap key should be collectable when no external ref exists", rootRef.get())
        assertEquals(0, registry.snapshot().size)
    }
}

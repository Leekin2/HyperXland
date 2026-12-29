package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import com.android.systemui.statusbar.notification.mediaisland.MiuiIslandMediaController
import com.android.systemui.statusbar.notification.mediaisland.MiuiIslandMediaControllerImpl
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MediaIslandControllerTest {
    /** A System UI in which the classes with the names [missing] do not exist. */
    private class SystemUi(private vararg val missing: Class<*>) : ClassLoader(MediaIslandControllerTest::class.java.classLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> =
            if (missing.any { it.name == name }) throw ClassNotFoundException(name) else super.loadClass(name, resolve)
    }

    @Test
    fun prefersTheUsualName() {
        assertSame(MiuiIslandMediaControllerImpl::class.java, MediaIslandController.find(SystemUi()))
    }

    @Test
    fun findsTheNameOfAndroid15() {
        val systemUi = SystemUi(MiuiIslandMediaControllerImpl::class.java)
        assertSame(MiuiIslandMediaController::class.java, MediaIslandController.find(systemUi))
    }

    @Test
    fun namesTheUsualClassWhenThereIsNone() {
        try {
            MediaIslandController.find(SystemUi(MiuiIslandMediaControllerImpl::class.java, MiuiIslandMediaController::class.java))
            fail("no class expected")
        } catch (e: ClassNotFoundException) {
            assertTrue(e.message.orEmpty(), e.message.orEmpty().endsWith("MiuiIslandMediaControllerImpl"))
        }
    }
}

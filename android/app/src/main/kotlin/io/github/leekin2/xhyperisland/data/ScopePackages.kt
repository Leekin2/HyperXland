package io.github.leekin2.xhyperisland.data

import android.content.Context
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.utils.SystemPropertyReader

/** Which system-app rows and restart targets make sense on this phone. */
internal object ScopePackages {
    const val XMSF = "com.xiaomi.xmsf"
    const val SECURITY_CENTER = "com.miui.securitycenter"
    const val PERMISSION_MANAGER = "com.lbe.security.miui"
    const val ORIGINAL_HYPERISLAND = "io.github.hyperisland"

    /** `ro.product.mod_device` ends in `_global` on Global ROMs, where the push service has no island role. */
    fun isGlobalRom(modDevice: String): Boolean = modDevice.contains("_global", ignoreCase = true)

    /** HyperOS 3 shows clipboard toasts from Permission Manager; HyperOS 4 moved them to Security Center. */
    fun clipboardToastPackage(hyperOsMajor: Int = HyperOsVersionUtil.getMajorVersion()): String =
        if (hyperOsMajor == 3) PERMISSION_MANAGER else SECURITY_CENTER

    /** A row with no package (our own feature) always shows; otherwise one of its packages must be usable. */
    fun visible(
        packages: Collection<String>,
        installed: Set<String>,
        globalRom: Boolean,
        hyperOsMajor: Int = HyperOsVersionUtil.getMajorVersion(),
    ): Boolean =
        packages.isEmpty() || packages.any { usable(it, installed, globalRom, hyperOsMajor) }

    fun usable(
        packageName: String,
        installed: Set<String>,
        globalRom: Boolean,
        hyperOsMajor: Int = HyperOsVersionUtil.getMajorVersion(),
    ): Boolean {
        if (packageName !in installed) return false
        if (globalRom && packageName == XMSF) return false
        if (packageName == PERMISSION_MANAGER && hyperOsMajor != 3) return false
        if (packageName == SECURITY_CENTER && hyperOsMajor == 3) return false
        return true
    }

    fun installed(context: Context, packages: Collection<String>): Set<String> =
        packages.filterTo(mutableSetOf()) { isInstalled(context, it) }

    fun isInstalled(context: Context, packageName: String): Boolean =
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess

    // Never changes while the phone is on; an empty value makes the reader start a process.
    private val globalRomNow by lazy { isGlobalRom(SystemPropertyReader.get("ro.product.mod_device")) }

    fun isGlobalRom(): Boolean = globalRomNow
}

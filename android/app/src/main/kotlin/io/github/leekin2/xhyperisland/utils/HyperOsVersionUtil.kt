package io.github.leekin2.xhyperisland.utils

import android.os.Build

/**
 * HyperOS version detection helpers.
 *
 * Returns major version 3 or 4 when recognized, or 0 on unknown/non-HyperOS environments.
 */
object HyperOsVersionUtil {
    private val supportedMajorVersions = setOf(3, 4)
    private val versionPattern = Regex("(?i)(?:hyperos|os)\\s*[-_]?\\s*([34])(?:\\.\\d+)?")
    private val fullVersionPattern = Regex("(?i)(?:hyperos|os)\\s*[-_]?\\s*(\\d+)\\.(\\d+)\\.(\\d+)")
    private const val MIN_OS3_FIXED_WIDTH_PATCH = 300
    private const val ANDROID_16 = 36

    @JvmStatic
    fun getMajorVersion(): Int {
        val versionName = SystemPropertyReader.get("ro.mi.os.version.name")
        parseMajorVersion(versionName)?.let { return it }

        val versionCode = SystemPropertyReader.get("ro.mi.os.version.code")
        return versionCode.toIntOrNull()?.takeIf { it in supportedMajorVersions } ?: 0
    }

    /**
     * False on HyperOS 3, whose island plugin and System UI lack the classes behind the single and
     * three island layouts, the lively expand animation and the lock screen device center page.
     */
    @JvmStatic
    fun hasModernIslandRuntime(): Boolean = getMajorVersion() != 3

    @JvmStatic
    fun isThreeIslandSupported(): Boolean = hasModernIslandRuntime()

    // HyperOS 3 comes with three kinds of System UI: for Android 15 (Xiaomi 12, POCO F5, Redmi Note 13 5G),
    // the first one for Android 16 (3.0.3, 3.0.5), and the one of 3.0.300 and later.

    /** False on HyperOS 3 for Android 15: other classes for the lock screen side page, no glow on the charging island. */
    @JvmStatic
    fun hasAndroid16SystemUi(): Boolean = hasAndroid16SystemUi(getMajorVersion(), Build.VERSION.SDK_INT)

    internal fun hasAndroid16SystemUi(major: Int, sdk: Int): Boolean = major != 3 || sdk >= ANDROID_16

    /** Status bar taps are handled where the module can change them since 3.0.300. */
    @JvmStatic
    fun isStatusBarTapSupported(): Boolean = isFixedWidthSupported()

    /** Before 3.0.300 the island does not tell whether the screen is on, so it cannot open on the lock screen. */
    @JvmStatic
    fun isLockscreenExpandSupported(): Boolean = isFixedWidthSupported()

    /** The first System UI for Android 16 does not say when an island leaves the screen, so a blur would stay behind. */
    @JvmStatic
    fun isBlurSupported(): Boolean = isBlurSupported(isFixedWidthSupported(), Build.VERSION.SDK_INT)

    internal fun isBlurSupported(os300OrLater: Boolean, sdk: Int): Boolean = os300OrLater || sdk < ANDROID_16

    @JvmStatic
    fun isFixedWidthSupported(): Boolean {
        val major = getMajorVersion()
        if (major != 3) return true
        val incremental = SystemPropertyReader.get("ro.mi.os.version.incremental")
            .ifBlank { SystemPropertyReader.get("ro.mi.os.version.name") }
        return isFixedWidthSupportedForVersion(major, incremental)
    }

    internal fun isFixedWidthSupportedForVersion(major: Int, incremental: String): Boolean {
        if (major != 3) return true
        val match = fullVersionPattern.find(incremental.trim()) ?: return false
        val parsedMajor = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return false
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: return false
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: return false
        if (parsedMajor > 3) return true
        if (parsedMajor < 3) return false
        return minor > 0 || patch >= MIN_OS3_FIXED_WIDTH_PATCH
    }

    internal fun parseMajorVersion(value: String): Int? {
        return versionPattern.find(value.trim())
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in supportedMajorVersions }
    }
}

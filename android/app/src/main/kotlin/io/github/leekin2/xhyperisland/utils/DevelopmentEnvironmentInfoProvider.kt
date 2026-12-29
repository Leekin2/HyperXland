package io.github.leekin2.xhyperisland.utils

import android.content.Context
import io.github.leekin2.xhyperisland.XposedPrefsSyncApp

object DevelopmentEnvironmentInfoProvider {
    const val MIN_SUPPORTED_API = 101
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    @JvmStatic
    fun isModuleActive(context: Context): Boolean {
        if (!XposedPrefsSyncApp.isReady()) return false
        // LSPosed forks number their releases differently; only the API version is comparable.
        if (XposedPrefsSyncApp.getApiVersion() < MIN_SUPPORTED_API) return false
        val app = context.applicationContext as? XposedPrefsSyncApp ?: return false
        return runCatching { SYSTEM_UI_PACKAGE in app.getCurrentScope() }.getOrDefault(false)
    }
}

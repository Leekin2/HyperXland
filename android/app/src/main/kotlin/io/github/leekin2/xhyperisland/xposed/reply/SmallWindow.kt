package io.github.leekin2.xhyperisland.xposed.reply

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.UserHandle
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import java.lang.reflect.Method

/**
 * Launches a chat in HyperOS's floating mini window via reflection on
 * `android.util.MiuiMultiWindowUtils`. Returns false whenever the ROM does not
 * expose the expected API or the target app does not support freeform windows.
 */
internal object SmallWindow {

    private const val TAG = "HyperIsland[SmallWindow]"
    private const val CLASS_NAME = "android.util.MiuiMultiWindowUtils"
    private const val KEY_BG_ACTIVITY_ALLOWED = "android.pendingIntent.backgroundActivityAllowed"

    private class Api(
        val supportFreeform: Method?,
        val packageSupportFreeform: Method?,
        val getActivityOptions4: Method?,
        val getActivityOptions2: Method?,
    ) {
        val canBuildOptions: Boolean
            get() = getActivityOptions4 != null || getActivityOptions2 != null
    }

    @Volatile private var resolved = false
    @Volatile private var cachedApi: Api? = null

    private fun api(): Api? {
        if (resolved) return cachedApi
        synchronized(this) {
            if (resolved) return cachedApi
            cachedApi = safelyOr(TAG, null) {
                val clazz = Class.forName(CLASS_NAME)
                val supportFreeform = findStatic(clazz, "supportFreeform")
                val pkgSupported = findStatic(
                    clazz,
                    "packageSupportFreeform",
                    Context::class.java,
                    String::class.java,
                )
                val opts4 = findStatic(
                    clazz,
                    "getActivityOptions",
                    Context::class.java,
                    String::class.java,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                )
                val opts2 = findStatic(
                    clazz,
                    "getActivityOptions",
                    Context::class.java,
                    String::class.java,
                )
                Api(supportFreeform, pkgSupported, opts4, opts2)
                    .takeIf { it.canBuildOptions }
            }
            resolved = true
            return cachedApi
        }
    }

    fun isSupported(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return safelyOr(TAG, false) {
            val api = api() ?: return@safelyOr false
            if (api.supportFreeform != null && api.supportFreeform.invoke(null) != true) {
                return@safelyOr false
            }
            if (api.packageSupportFreeform != null &&
                api.packageSupportFreeform.invoke(null, context, packageName) != true
            ) {
                return@safelyOr false
            }
            true
        }
    }

    fun launch(
        context: Context,
        packageName: String,
        contentIntent: PendingIntent?,
        user: UserHandle? = null,
    ): Boolean {
        if (packageName.isBlank()) return false
        return safelyOr(TAG, false) {
            val api = api() ?: return@safelyOr false
            val options = buildActivityOptions(api, context, packageName) ?: return@safelyOr false
            if (Build.VERSION.SDK_INT >= 34) {
                runCatching {
                    options.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                }
            }
            val bundle = options.toBundle() ?: return@safelyOr false
            bundle.putInt(KEY_BG_ACTIVITY_ALLOWED, 1)

            if (contentIntent != null) {
                val sent = runCatching {
                    contentIntent.send(context, 0, null, null, null, null, bundle)
                    true
                }.getOrDefault(false)
                if (sent) return@safelyOr true
            }

            ReplyAction.launchForUser(context, packageName, user, bundle)
        }
    }

    private fun buildActivityOptions(
        api: Api,
        context: Context,
        packageName: String,
    ): ActivityOptions? {
        api.getActivityOptions4?.let { method ->
            (method.invoke(null, context, packageName, true, false) as? ActivityOptions)?.let {
                return it
            }
        }
        api.getActivityOptions2?.let { method ->
            (method.invoke(null, context, packageName) as? ActivityOptions)?.let {
                return it
            }
        }
        return null
    }

    private fun findStatic(clazz: Class<*>, name: String, vararg types: Class<*>): Method? =
        runCatching { clazz.getMethod(name, *types) }.getOrNull()
}

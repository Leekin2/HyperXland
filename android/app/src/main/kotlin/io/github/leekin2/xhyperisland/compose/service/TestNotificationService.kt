package io.github.leekin2.xhyperisland.compose.service

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.utils.getAppIcon
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandRequest

internal object TestNotificationService {
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun sendWelcome(context: Context) {
        sendWithReset(
            context,
            IslandRequest(
                title = context.getString(R.string.island_welcome_title),
                content = context.getString(R.string.app_name),
                icon = context.packageManager.getAppIcon(context.packageName),
                firstFloat = false,
                enableFloat = false,
                showNotification = false,
            ),
            onResult = null,
        )
    }

    fun sendDefault(
        context: Context,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val appContext = context.applicationContext
        val request = IslandRequest(
            title = context.getString(R.string.island_welcome_title),
            content = context.getString(R.string.app_name),
            icon = context.packageManager.getAppIcon(context.packageName),
            firstFloat = false,
            showNotification = true,
        )
        sendWithReset(context, request, onResult ?: { ok -> if (!ok) showUnavailableToast(appContext) })
    }

    fun sendCustom(
        context: Context,
        title: String,
        content: String,
        clearPrevious: Boolean,
        enableFloat: Boolean,
        expandFirst: Boolean = false,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val appContext = context.applicationContext
        IslandDispatcher.sendBroadcast(
            context,
            IslandRequest(
                title = title.ifEmpty { context.getString(R.string.island_welcome_title) },
                content = content.ifEmpty { context.getString(R.string.app_name) },
                icon = context.packageManager.getAppIcon(context.packageName),
                firstFloat = expandFirst,
                enableFloat = enableFloat,
                clearBeforePost = clearPrevious,
                showNotification = true,
            ),
            onResult = onResult ?: { ok -> if (!ok) showUnavailableToast(appContext) },
        )
    }

    private fun showUnavailableToast(context: Context) {
        mainHandler.post {
            Toast.makeText(
                context,
                R.string.island_preview_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun sendWithReset(
        context: Context,
        request: IslandRequest,
        onResult: ((Boolean) -> Unit)?,
    ) {
        val appContext = context.applicationContext
        // Resolve the real slot id before canceling: visible and island-only requests use different ids.
        val cancelIntent = Intent(IslandDispatcher.ACTION_CANCEL).apply {
            setPackage("com.android.systemui")
            putExtra(IslandDispatcher.EXTRA_NOTIF_ID, IslandDispatcher.resolveNotificationId(request))
        }
        val postAfterCancel = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                IslandDispatcher.sendBroadcast(appContext, request, onResult)
            }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val options = BroadcastOptions.makeBasic()
                .setShareIdentityEnabled(true)
                .toBundle()
            appContext.sendOrderedBroadcast(
                cancelIntent,
                null,
                options,
                postAfterCancel,
                null,
                0,
                null,
                null,
            )
        } else {
            appContext.sendOrderedBroadcast(
                cancelIntent,
                IslandDispatcher.PERM,
                postAfterCancel,
                null,
                0,
                null,
                null,
            )
        }
    }
}

package io.github.leekin2.xhyperisland.xposed.islanddispatch.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import io.github.leekin2.xhyperisland.xposed.islanddispatch.core.IslandDispatchState
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandRequest
import io.github.leekin2.xhyperisland.xposed.islanddispatch.invoke.IslandDispatcherNotifier
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely

internal object IslandDispatcherReceiver {

    private const val MODULE_PACKAGE = "io.github.leekin2.xhyperisland"
    private const val SECURITY_CENTER_PACKAGE = "com.miui.securitycenter"
    private const val PERMISSION_MANAGER_PACKAGE = "com.lbe.security.miui"

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            safely(IslandDispatchContract.TAG) {
                val appCtx = context.applicationContext ?: context
                if (Build.VERSION.SDK_INT >= 34 && !isTrustedSender(appCtx, sentFromUid)) {
                    IslandDispatchState.module?.logError(
                        "${IslandDispatchContract.TAG}: rejected sender uid=$sentFromUid",
                    )
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_CANCELED
                    return@safely
                }
                when (intent.action) {
                    IslandDispatchContract.ACTION -> {
                        val posted = handleShow(appCtx, intent)
                        if (isOrderedBroadcast) {
                            resultCode = if (posted) Activity.RESULT_OK else Activity.RESULT_CANCELED
                        }
                    }
                    IslandDispatchContract.ACTION_CANCEL -> handleCancel(appCtx, intent)
                }
            }
        }
    }

    fun register(context: Context) {
        val filter = IntentFilter(IslandDispatchContract.ACTION).apply {
            addAction(IslandDispatchContract.ACTION_CANCEL)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(
                receiver,
                filter,
                if (Build.VERSION.SDK_INT >= 34) null else IslandDispatchContract.PERM,
                null,
                Context.RECEIVER_EXPORTED,
            )
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter, IslandDispatchContract.PERM, null)
        }
    }

    private fun isTrustedSender(context: Context, uid: Int): Boolean {
        if (uid < 0) return false
        if (context.checkPermission(IslandDispatchContract.PERM, -1, uid) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        return context.packageManager.getPackagesForUid(uid)
            ?.any {
                it == MODULE_PACKAGE ||
                    it == SECURITY_CENTER_PACKAGE ||
                    it == PERMISSION_MANAGER_PACKAGE
            } == true
    }

    private fun handleShow(context: Context, intent: Intent): Boolean {
        return try {
            val request = IslandRequest.fromIntent(intent)
            IslandDispatchState.module?.log { "${IslandDispatchContract.TAG}: onReceive notifId=${request.notifId}" }
            IslandDispatcherNotifier.post(context, request)
        } catch (e: Exception) {
            IslandDispatchState.module?.logError("${IslandDispatchContract.TAG}: onReceive error: ${e.brief()}")
            false
        }
    }

    private fun handleCancel(context: Context, intent: Intent) {
        try {
            val notifId = intent.getIntExtra(
                IslandDispatchContract.EXTRA_NOTIF_ID,
                IslandDispatchContract.NOTIF_ID,
            )
            IslandDispatcherNotifier.cancel(context, notifId)
        } catch (e: Exception) {
            IslandDispatchState.module?.logError("${IslandDispatchContract.TAG}: onReceive cancel error: ${e.brief()}")
        }
    }
}

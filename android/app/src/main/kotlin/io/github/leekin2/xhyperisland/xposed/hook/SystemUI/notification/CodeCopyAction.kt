package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.os.PersistableBundle
import io.github.leekin2.xhyperisland.R as ModuleR
import io.github.leekin2.xhyperisland.xposed.islanddispatch.ButtonIsland
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.libxposed.api.XposedModule

/**
 * Handles one-time code copy buttons posted on the island inside System UI.
 * Copies the code as sensitive clipboard content and dismisses the island.
 */
internal object CodeCopyAction {

    private const val TAG = "HyperIsland[CodeCopy]"
    private const val ACTION_COPY_CODE = "io.github.leekin2.xhyperisland.action.COPY_OTP_CODE"
    private const val EXTRA_CODE = "otp_code"
    private const val REQUEST_CODE_BASE = 0x48594300

    private val lock = Any()
    @Volatile private var registered = false
    @Volatile private var moduleRef: XposedModule? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            try {
                if (intent.action != ACTION_COPY_CODE) return
                val appCtx = context.applicationContext ?: context
                val code = intent.getStringExtra(EXTRA_CODE)?.takeIf { it.isNotBlank() } ?: return
                val clipboard = appCtx.getSystemService(ClipboardManager::class.java)
                if (clipboard != null) {
                    val label = runCatching {
                        appCtx.moduleContext().getString(ModuleR.string.preset_copy)
                    }.getOrDefault("Copy")
                    val clip = ClipData.newPlainText(label, code).apply {
                        description.extras = PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                    }
                    clipboard.setPrimaryClip(clip)
                }
                val island = ButtonIsland.readFrom(intent)
                io.github.leekin2.xhyperisland.xposed.reply.ReplyAction.onCardClosed(island.sourceKey)
                island.close(appCtx)
            } catch (t: Throwable) {
                moduleRef?.logError("$TAG: copy action failed: ${t.javaClass.simpleName}")
            }
        }
    }

    fun ensureRegistered(context: Context, module: XposedModule) {
        moduleRef = module
        if (registered) return
        synchronized(lock) {
            if (registered) return
            val appCtx = context.applicationContext ?: context
            runCatching {
                val filter = IntentFilter(ACTION_COPY_CODE)
                if (Build.VERSION.SDK_INT >= 33) {
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appCtx.registerReceiver(receiver, filter)
                }
                registered = true
            }.onFailure {
                module.logError("$TAG: register receiver failed: ${it.brief()}")
            }
        }
    }

    fun buildCopyAction(
        context: Context,
        module: XposedModule,
        code: String,
        island: ButtonIsland,
    ): Notification.Action {
        ensureRegistered(context, module)
        val appCtx = context.applicationContext ?: context
        val intent = Intent(ACTION_COPY_CODE).apply {
            setPackage(appCtx.packageName)
            putExtra(EXTRA_CODE, code)
            island.writeTo(this)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appCtx,
            REQUEST_CODE_BASE xor (island.notifId and 0xFF),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val label = runCatching {
            appCtx.moduleContext().getString(ModuleR.string.preset_copy)
        }.getOrDefault("Copy")
        return Notification.Action.Builder(
            Icon.createWithResource(appCtx, android.R.drawable.ic_menu_save),
            label,
            pendingIntent,
        ).build()
    }
}

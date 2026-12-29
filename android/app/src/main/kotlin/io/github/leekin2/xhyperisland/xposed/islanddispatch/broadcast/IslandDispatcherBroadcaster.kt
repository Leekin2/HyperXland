package io.github.leekin2.xhyperisland.xposed.islanddispatch.broadcast

import android.app.Activity
import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandRequest
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely
import java.util.concurrent.atomic.AtomicBoolean

internal object IslandDispatcherBroadcaster {
    private const val RESULT_TIMEOUT_MS = 2_000L
    private val mainHandler by lazy { SafeHandler(IslandDispatchContract.TAG) }

    fun send(
        context: Context,
        request: IslandRequest,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val intent = Intent(IslandDispatchContract.ACTION).apply {
            setPackage("com.android.systemui")
            putExtras(request.toBundle())
        }
        val options = if (Build.VERSION.SDK_INT >= 34) {
            BroadcastOptions.makeBasic()
                .setShareIdentityEnabled(true)
                .toBundle()
        } else {
            null
        }
        if (onResult == null) {
            if (options != null) {
                context.sendBroadcast(intent, null, options)
            } else {
                context.sendBroadcast(intent)
            }
            return
        }

        val delivered = AtomicBoolean(false)
        val timeout = Runnable {
            safely(IslandDispatchContract.TAG) {
                if (delivered.compareAndSet(false, true)) onResult(false)
            }
        }
        mainHandler.postDelayed(timeout, RESULT_TIMEOUT_MS)

        val resultReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, resultIntent: Intent?) {
                safely(IslandDispatchContract.TAG) {
                    if (delivered.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeout)
                        onResult(resultCode == Activity.RESULT_OK)
                    }
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= 34 && options != null) {
                context.sendOrderedBroadcast(
                    intent,
                    null,
                    options,
                    resultReceiver,
                    mainHandler,
                    Activity.RESULT_CANCELED,
                    null,
                    null,
                )
            } else {
                context.sendOrderedBroadcast(
                    intent,
                    null,
                    resultReceiver,
                    mainHandler,
                    Activity.RESULT_CANCELED,
                    null,
                    null,
                )
            }
        } catch (t: Throwable) {
            if (delivered.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeout)
            }
            throw t
        }
    }
}

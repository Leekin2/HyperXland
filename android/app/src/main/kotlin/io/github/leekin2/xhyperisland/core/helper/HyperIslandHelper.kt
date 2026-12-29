package io.github.leekin2.xhyperisland.core.helper

import android.content.Context
import android.util.Log
import io.github.leekin2.xhyperisland.utils.getAppIcon
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandRequest

object HyperIslandHelper {
    private const val TAG = "HyperIslandHelper"

    fun sendIslandNotification(
        context: Context,
        title: String,
        content: String,
    ) {
        try {
            val icon = context.packageManager.getAppIcon(context.packageName)
            IslandDispatcher.sendBroadcast(
                context,
                IslandRequest(
                    title = title,
                    content = content,
                    icon = icon,
                ),
            )
            Log.d(TAG, "Island request sent")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send island request", e)
        }
    }
}

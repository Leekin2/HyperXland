package io.github.leekin2.xhyperisland.xposed.reply

import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import io.github.leekin2.xhyperisland.xposed.utils.logSafeErrorOnce

/**
 * Sends a free-form reply through an app's own [PendingIntent] and [RemoteInput],
 * matching System UI's direct-reply delivery path.
 */
object ReplySender {

    private const val TAG = "HyperIsland[ReplySender]"

    sealed class Result {
        data object Sent : Result()

        /** The app has withdrawn the button, or the system does not let it start. */
        data object Canceled : Result()

        /** [cause] is only the type of the exception. */
        data class Failed(val cause: String) : Result()
    }

    fun send(
        context: Context,
        reply: ResolvedReply,
        replyText: String,
    ): Result = send(
        context = context,
        pendingIntent = reply.pendingIntent,
        remoteInputs = reply.remoteInputs,
        primaryRemoteInput = reply.primaryRemoteInput,
        replyText = replyText,
        targetPackage = if (reply.fromCar) reply.pendingIntent.creatorPackage else null,
    )

    fun send(
        context: Context,
        pendingIntent: PendingIntent,
        remoteInputs: Array<RemoteInput>,
        primaryRemoteInput: RemoteInput,
        replyText: String,
        targetPackage: String? = null,
    ): Result {
        return try {
            val results = Bundle().apply {
                putCharSequence(primaryRemoteInput.resultKey, replyText)
            }
            val fillIn = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND).setPackage(targetPackage)
            RemoteInput.addResultsToIntent(remoteInputs, fillIn, results)
            RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)

            val options = ActivityOptions.makeBasic().apply {
                if (Build.VERSION.SDK_INT >= 34) {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                }
            }.toBundle()

            pendingIntent.send(context, 0, fillIn, null, null, null, options)
            Result.Sent
        } catch (_: PendingIntent.CanceledException) {
            Result.Canceled
        } catch (t: Throwable) {
            logSafeErrorOnce(TAG, t)
            Result.Failed(t.javaClass.simpleName)
        }
    }
}

package io.github.leekin2.xhyperisland.xposed.reply

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.widget.Toast
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.xposed.utils.safely

/**
 * In-app receiver for testing the real [ReplyBox] + [ReplySender] + [RemoteInput] pipeline
 * without System UI hooks. Registered with `android:exported="false"` in AndroidManifest.xml.
 */
class ReplyDemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        safely(TAG) {
            if (intent.action != ACTION_DEMO_REPLY) return@safely
            val results = RemoteInput.getResultsFromIntent(intent) ?: return@safely
            val text = results.getCharSequence(RESULT_KEY)?.toString()?.trim()
            if (text.isNullOrEmpty()) return@safely
            val message = runCatching {
                context.getString(R.string.island_reply_test_received, text)
            }.getOrDefault(text)
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val TAG = "HyperIsland[ReplyDemo]"
        const val ACTION_DEMO_REPLY = "io.github.leekin2.xhyperisland.action.DEMO_ISLAND_REPLY"
        const val RESULT_KEY = "demo_reply_text"
    }
}

/**
 * Opens the same [ReplyBox] used inside System UI with a sample group message and sends replies
 * through [ReplySender] to [ReplyDemoReceiver].
 */
object ReplyDemo {

    private const val TAG = "HyperIsland[ReplyDemo]"
    private const val DEMO_KEY = "demo:chat"
    private const val REQUEST_CODE = 0x48594401

    private val demoStore = ReplyStore<ResolvedReply, PendingIntent, Icon>()
    private var activeDialog: ReplyBox? = null

    fun open(context: Context) {
        safely(TAG) {
            val appCtx = context.applicationContext ?: context
            val hint = runCatching {
                context.getString(R.string.island_reply_hint)
            }.getOrDefault("Reply")
            val remoteInput = RemoteInput.Builder(ReplyDemoReceiver.RESULT_KEY)
                .setLabel(hint)
                .setAllowFreeFormInput(true)
                .build()
            val intent = Intent(ReplyDemoReceiver.ACTION_DEMO_REPLY).apply {
                component = ComponentName(appCtx, ReplyDemoReceiver::class.java)
            }
            // FLAG_MUTABLE is required so RemoteInput.addResultsToIntent fill-in data is delivered.
            val pendingIntent = PendingIntent.getBroadcast(
                appCtx,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            val resolved = ResolvedReply(
                pendingIntent = pendingIntent,
                remoteInputs = arrayOf(remoteInput),
                primaryRemoteInput = remoteInput,
                label = hint,
            )
            val chatTitle = runCatching {
                context.getString(R.string.island_reply_test_chat)
            }.getOrDefault("Family")
            val sender = runCatching {
                context.getString(R.string.island_reply_test_sender)
            }.getOrDefault("Ayşe")
            val sampleMessage = runCatching {
                context.getString(R.string.island_reply_test_message)
            }.getOrDefault("Are you on your way? Let us know when you get close.")
            val avatar = runCatching {
                Icon.createWithResource(context, R.mipmap.ic_launcher)
            }.getOrNull()

            val entry = demoStore.upsert(
                key = DEMO_KEY,
                packageName = appCtx.packageName,
                chatTitle = chatTitle,
                sender = sender,
                lastMessage = sampleMessage,
                isGroup = true,
                replyHint = hint,
                replyAction = resolved,
                contentIntent = null,
                avatar = avatar,
            )

            activeDialog?.dismissSafely()
            demoStore.setOpen(entry.chat)
            var createdBox: ReplyBox? = null
            val prefs = FlutterPrefsRepository(context)
            val recentDemoLines = if (prefs.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false)) {
                val recent1 = runCatching {
                    context.getString(R.string.island_reply_test_recent_1)
                }.getOrDefault("Can: I'll be there in 10 minutes 🚗")
                val recent2 = runCatching {
                    context.getString(R.string.island_reply_test_recent_2)
                }.getOrDefault("Should I grab some bread?")
                val recent3 = runCatching {
                    context.getString(R.string.island_reply_test_recent_3, sender)
                }.getOrDefault("$sender: Yes please 🍞")
                listOf(
                    "$sender: $sampleMessage",
                    recent1,
                    recent2,
                    recent3,
                )
            } else {
                emptyList()
            }
            val box = ReplyBox(
                context = context,
                useSystemWindowType = false,
                initialContent = ReplyBox.Content(
                    chat = entry.chat,
                    chatTitle = entry.chatTitle,
                    sender = entry.sender,
                    lastMessage = entry.lastMessage,
                    isGroup = entry.isGroup,
                    replyHint = entry.replyHint,
                    avatar = entry.avatar,
                    draft = entry.draft,
                    quickReplies = currentQuickReplies(context),
                    recentLines = recentDemoLines,
                    glassStyle = ReplyGlassStyle.resolveFromAppPrefs(context, prefs),
                ),
                callbacks = object : ReplyBox.Callbacks {
                    override fun onSend(chat: Long, text: String, preserveDraft: Boolean): ReplySender.Result {
                        val current = demoStore.chat(chat)?.replyAction ?: return ReplySender.Result.Canceled
                        val result = ReplySender.send(appCtx, current, text)
                        if (result == ReplySender.Result.Sent && !preserveDraft) {
                            demoStore.clearDraft(chat)
                        }
                        return result
                    }

                    override fun onOpenChat(chat: Long) {
                        val notice = runCatching {
                            context.getString(R.string.island_reply_open_chat)
                        }.getOrDefault("Open chat")
                        Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
                    }

                    override fun onDraftChanged(chat: Long, draft: String) {
                        demoStore.saveDraft(chat, draft)
                    }

                    override fun onClosed(chat: Long) {
                        if (activeDialog === createdBox) {
                            activeDialog = null
                            demoStore.setOpen(null)
                        }
                    }
                },
            )
            createdBox = box
            activeDialog = box
            box.show()
        }
    }

    private fun currentQuickReplies(context: Context): List<String> {
        val prefs = FlutterPrefsRepository(context)
        if (!prefs.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)) return emptyList()
        if (!prefs.getBoolean(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES, false)) return emptyList()
        return if (prefs.contains(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS)) {
            QuickReplies.decode(prefs.getString(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS, ""))
        } else {
            QuickReplies.defaults(context)
        }
    }
}

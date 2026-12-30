package io.github.leekin2.xhyperisland.xposed.reply

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import io.github.leekin2.xhyperisland.R as ModuleR
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusLog
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.GenericProgressHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.ButtonIsland
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.logSafeErrorOnce
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import io.github.libxposed.api.XposedModule

/**
 * Owns the in-memory [ReplyStore], System UI broadcast receiver, island button builders,
 * and the active [ReplyBox] lifecycle inside System UI.
 *
 * Nothing is registered or allocated until the user enables `pref_island_reply`.
 */
internal object ReplyAction {

    private const val TAG = "HyperIsland[Reply]"
    private const val ACTION_OPEN_REPLY = "io.github.leekin2.xhyperisland.action.ISLAND_REPLY"
    private const val ACTION_OPEN_SMALL_WINDOW = "io.github.leekin2.xhyperisland.action.ISLAND_SMALL_WINDOW"
    private const val REQUEST_CODE_REPLY = 0x48595200
    private const val REQUEST_CODE_WINDOW = 0x48595700

    private val lock = Any()
    private val mainHandler = SafeHandler(TAG)
    private val store = ReplyStore<ResolvedReply, PendingIntent, Icon>(isSameButton = ::isSameButton)
    private val cardSwitchGuard = CardSwitchGuard()
    private val intentTracker = ReplyIntentTracker<PendingIntent>()

    private data class BoxChatMeta(
        val chat: Long,
        val packageName: String,
        val target: String?,
        /** Only from the live record: an app may have handed the remembered one to another chat since. */
        val contentIntent: PendingIntent?,
        val user: UserHandle?,
    )

    @Volatile private var registered = false
    @Volatile private var moduleRef: XposedModule? = null
    @Volatile private var activeBox: ReplyBox? = null
    // Main-thread-only metadata of the last chat displayed in activeBox for missing-record diagnostics.
    private var lastBoxChat: BoxChatMeta? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            safely(TAG) {
                val action = intent.action ?: return@safely
                if (action != ACTION_OPEN_REPLY && action != ACTION_OPEN_SMALL_WINDOW) return@safely
                val appCtx = context.applicationContext ?: context
                val island = ButtonIsland.readFrom(intent)
                if (island.sourceKey.isEmpty()) return@safely

                if (cardSwitchGuard.shouldIgnoreTap(island.sourceKey, SystemClock.elapsedRealtime())) {
                    log { "$TAG: ignored tap right after card switch key=${island.sourceKey}" }
                    return@safely
                }

                // Always dismiss the island first so the card or floating window is unobstructed.
                cardSwitchGuard.onCardClosed(island.sourceKey)
                island.close(appCtx)

                mainHandler.post {
                    safely(TAG) {
                        handleActionOnMain(appCtx, action, island)
                    }
                }
            }
        }
    }

    private fun isSameButton(a: ResolvedReply, b: ResolvedReply) = a.pendingIntent == b.pendingIntent

    /**
     * Refreshes the in-memory snapshot for every post of a selected app (including silent updates),
     * and updates the live reply box when the open chat receives a new incoming message.
     * Returns the number of the chat for the buttons of its island.
     */
    fun onSourceNotificationUpdated(
        key: String,
        packageName: String,
        chatTitle: String,
        sender: String,
        lastMessage: String,
        isGroup: Boolean,
        reply: ResolvedReply?,
        contentIntent: PendingIntent?,
        avatar: Icon?,
        fromSelf: Boolean,
        remoteInputRebuilt: Boolean,
        user: UserHandle?,
        identity: ChatIdentity,
        postTime: Long,
        recentLines: List<String> = emptyList(),
    ): Long = safelyOr(TAG, 0L) {
        val updated = store.upsert(
            key = key,
            packageName = packageName,
            chatTitle = chatTitle,
            sender = sender,
            lastMessage = lastMessage,
            isGroup = isGroup,
            replyHint = reply?.label,
            replyAction = reply,
            contentIntent = contentIntent,
            avatar = avatar,
            user = user,
            identity = identity,
            postTime = postTime,
            recentLines = recentLines,
        )
        if (store.isOpen(key) && !fromSelf && !remoteInputRebuilt) {
            mainHandler.post {
                safely(TAG) {
                    val box = activeBox
                    if (box != null && box.isShowing && box.currentChat() == updated.chat) {
                        rememberBoxChat(updated)
                        box.updateContent(updated.toBoxContent(box.context, currentQuickReplies(box.context)))
                    }
                }
            }
        }
        updated.chat
    }

    fun onCardShown(
        sourceKey: String,
        packageName: String,
        chat: Long,
        timeoutSecs: Int,
        nowMs: Long = SystemClock.elapsedRealtime(),
        stillOpenInUi: Boolean = false,
    ) {
        safely(TAG) {
            cardSwitchGuard.onCardShown(
                sourceKey = sourceKey,
                packageName = packageName,
                chat = chat,
                timeoutMs = timeoutSecs.coerceAtLeast(1) * 1_000L,
                nowMs = nowMs,
                stillOpenInUi = stillOpenInUi,
            )
        }
    }

    fun onCardClosed(sourceKey: String) {
        safely(TAG) {
            cardSwitchGuard.onCardClosed(sourceKey)
        }
    }

    fun onSourceNotificationRemoved(key: String) {
        safely(TAG) {
            store.remove(key)
            cardSwitchGuard.onSourceRemoved(key)
            intentTracker.forgetSource(key)
        }
    }

    fun isReplyOpenFor(key: String): Boolean = safelyOr(TAG, false) {
        store.isOpen(key)
    }

    fun hasActiveBox(): Boolean = activeBox != null

    fun dismissActiveBox() {
        if (activeBox == null) return
        mainHandler.post {
            safely(TAG) {
                activeBox?.dismissSafely()
            }
        }
    }

    fun onConfigChanged() {
        safely(TAG) {
            if (!ConfigManager.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)) {
                dismissActiveBox()
                store.clear()
                cardSwitchGuard.clear()
                intentTracker.clear().forEach { pi -> runCatching { pi.cancel() } }
                mainHandler.post {
                    safely(TAG) { lastBoxChat = null }
                }
            }
        }
    }

    fun buildReplyAction(
        context: Context,
        module: XposedModule,
        island: ButtonIsland,
    ): Notification.Action {
        ensureRegistered(context, module)
        val appCtx = context.applicationContext ?: context
        val intent = Intent(ACTION_OPEN_REPLY).setPackage(appCtx.packageName).also(island::writeTo)
        val pendingIntent = PendingIntent.getBroadcast(
            appCtx,
            island.requestCode(REQUEST_CODE_REPLY),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        intentTracker.track(ACTION_OPEN_REPLY, island.sourceKey, island.chat, pendingIntent)
            .forEach { old -> runCatching { old.cancel() } }
        val label = runCatching {
            appCtx.moduleContext().getString(ModuleR.string.island_action_reply)
        }.getOrDefault("Reply")
        return Notification.Action.Builder(
            Icon.createWithResource(appCtx, android.R.drawable.ic_menu_send),
            label,
            pendingIntent,
        ).build()
    }

    fun buildSmallWindowAction(
        context: Context,
        module: XposedModule,
        island: ButtonIsland,
    ): Notification.Action {
        ensureRegistered(context, module)
        val appCtx = context.applicationContext ?: context
        val intent = Intent(ACTION_OPEN_SMALL_WINDOW).setPackage(appCtx.packageName).also(island::writeTo)
        val pendingIntent = PendingIntent.getBroadcast(
            appCtx,
            island.requestCode(REQUEST_CODE_WINDOW),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        intentTracker.track(ACTION_OPEN_SMALL_WINDOW, island.sourceKey, island.chat, pendingIntent)
            .forEach { old -> runCatching { old.cancel() } }
        val label = runCatching {
            appCtx.moduleContext().getString(ModuleR.string.island_action_floating_window)
        }.getOrDefault("Floating window")
        return Notification.Action.Builder(
            Icon.createWithResource(appCtx, android.R.drawable.ic_menu_view),
            label,
            pendingIntent,
        ).build()
    }

    private fun ensureRegistered(context: Context, module: XposedModule) {
        moduleRef = module
        if (registered) return
        synchronized(lock) {
            if (registered) return
            val appCtx = context.applicationContext ?: context
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(ACTION_OPEN_REPLY)
                    addAction(ACTION_OPEN_SMALL_WINDOW)
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appCtx.registerReceiver(receiver, filter)
                }
                registered = true
            }.onFailure {
                module.logError("$TAG: register receiver failed: ${it.javaClass.simpleName}")
            }
        }
    }

    private fun handleActionOnMain(context: Context, action: String, island: ButtonIsland) {
        val entry = store.get(island.sourceKey)
        if (entry == null) {
            // A card may stay in the panel longer than its record. Its chat can still be opened.
            val source = GenericProgressHook.activeNotification(island.sourceKey) ?: return
            openChat(context, source.notification?.contentIntent, source.packageName, source.user)
            return
        }

        // Never open the reply box over the lock screen; launch the chat so the system asks to unlock.
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        if (locked) {
            openChatFallback(context, entry)
            return
        }

        // The island shows a chat whose notification another one has taken over. Neither is opened by surprise.
        if (island.chat != 0L && island.chat != entry.chat) {
            openChat(context, null, entry.packageName, entry.user as? UserHandle)
            return
        }

        if (action == ACTION_OPEN_SMALL_WINDOW) {
            activeBox?.dismissSafely()
            if (SmallWindow.launch(context, entry.packageName, entry.contentIntent, entry.user as? UserHandle)) {
                closePanel(context)
            } else {
                openChatFallback(context, entry)
            }
            return
        }

        if (entry.replyAction == null) {
            openChatFallback(context, entry)
            return
        }

        val existing = activeBox
        if (existing != null && existing.isShowing) {
            store.setOpen(entry.chat)
            rememberBoxChat(entry)
            existing.updateContent(entry.toBoxContent(context, currentQuickReplies(context)))
            return
        }

        var createdBox: ReplyBox? = null
        val opened = runCatching {
            store.setOpen(entry.chat)
            rememberBoxChat(entry)
            val box = ReplyBox(
                context = context,
                useSystemWindowType = true,
                initialContent = entry.toBoxContent(context, currentQuickReplies(context)),
                callbacks = object : ReplyBox.Callbacks {
                    // The box may have moved on to another chat than the one it was opened for.
                    private fun entryOf(chat: Long) = store.chat(chat) ?: entry.takeIf { it.chat == chat }

                    override fun onSend(chat: Long, text: String, preserveDraft: Boolean): ReplySender.Result {
                        val current = entryOf(chat) ?: return recordMissing(chat, entry)
                        return send(context, current, text, clearDraft = !preserveDraft)
                    }

                    override fun onOpenChat(chat: Long) {
                        val live = entryOf(chat)?.let {
                            BoxChatMeta(
                                chat = it.chat,
                                packageName = it.packageName,
                                target = null,
                                contentIntent = it.contentIntent,
                                user = it.user as? UserHandle,
                            )
                        }
                        val target = resolveOpenChatTarget(chat, live, lastBoxChat?.chat, lastBoxChat) ?: return
                        openChat(context, target.contentIntent, target.packageName, target.user)
                    }

                    override fun onDraftChanged(chat: Long, draft: String) {
                        store.saveDraft(chat, draft)
                    }

                    override fun onClosed(chat: Long) {
                        if (activeBox === createdBox) {
                            activeBox = null
                            if (store.openChat() == chat) {
                                store.setOpen(null)
                            }
                        }
                    }
                },
            )
            createdBox = box
            activeBox = box
            box.show()
            true
        }.getOrElse {
            logSafeErrorOnce(TAG, it)
            runCatching { createdBox?.dismissSafely() }
            if (activeBox === createdBox) {
                activeBox = null
                if (store.openChat() == entry.chat) {
                    store.setOpen(null)
                }
            }
            false
        }

        if (!opened) {
            openChatFallback(context, entry)
        }
    }

    private fun send(
        context: Context,
        entry: ReplyEntry<ResolvedReply, PendingIntent, Icon>,
        text: String,
        clearDraft: Boolean = true,
    ): ReplySender.Result {
        var used = entry.replyAction
        val outcome = deliverReply(
            known = entry.replyAction,
            current = { GenericProgressHook.currentReply(context, entry.key, entry.identity, entry.postTime) },
            isSame = ::isSameButton,
            send = { reply ->
                used = reply
                ReplySender.send(context, reply, text)
            },
        )
        val sent = outcome.result == ReplySender.Result.Sent
        if (sent) {
            GenericProgressHook.clearRecentMessages(entry.key)
            if (clearDraft) store.clearDraft(entry.chat)
        }
        val how = formatReplyDecision(outcome.note, used?.pendingIntent?.let(::targetOf))
        StatusLog.current.decision(entry.packageName, "REPLY", if (sent) "SENT" else "FAILED", how)
        log { "$TAG: sent=$sent $how" }
        return outcome.result
    }

    private fun rememberBoxChat(entry: ReplyEntry<ResolvedReply, PendingIntent, Icon>) {
        lastBoxChat = BoxChatMeta(
            chat = entry.chat,
            packageName = entry.packageName,
            target = entry.replyAction?.pendingIntent?.let(::targetOf),
            contentIntent = null,
            user = entry.user as? UserHandle,
        )
    }

    /** Distinguishes a missing in-memory record from a real PendingIntent.CanceledException in REPLY logs. */
    private fun recordMissing(
        chat: Long,
        initialEntry: ReplyEntry<ResolvedReply, PendingIntent, Icon>,
    ): ReplySender.Result {
        val meta = lastBoxChat?.takeIf { it.chat == chat }
        val pkg = meta?.packageName ?: initialEntry.packageName
        val target = meta?.target ?: initialEntry.replyAction?.pendingIntent?.let(::targetOf)
        val how = formatReplyDecision("record_missing", target)
        StatusLog.current.decision(pkg, "REPLY", "FAILED", how)
        log { "$TAG: sent=false $how" }
        return ReplySender.Result.Failed("record_missing")
    }

    /** What kind of part the app receives replies with; some systems treat them differently. */
    private fun targetOf(intent: PendingIntent): String = safelyOr(TAG, "unknown") {
        formatReplyTarget(
            isBroadcast = intent.isBroadcast,
            isForegroundService = intent.isForegroundService,
            isService = intent.isService,
            isActivity = intent.isActivity,
            isImmutable = intent.isImmutable,
        )
    }

    private fun openChatFallback(
        context: Context,
        entry: ReplyEntry<ResolvedReply, PendingIntent, Icon>,
    ) = openChat(context, entry.contentIntent, entry.packageName, entry.user as? UserHandle)

    /** With "Island card" on, our buttons are in the notification panel, too; the chat would open behind it. */
    private fun closePanel(context: Context) {
        safely(TAG) {
            val statusBar = context.getSystemService(StatusBarManager::class.java) ?: return@safely
            StatusBarManager::class.java.getMethod("collapsePanels").invoke(statusBar)
        }
    }

    private fun openChat(context: Context, intent: PendingIntent?, packageName: String, user: UserHandle?) {
        safely(TAG) {
            // The box may belong to another chat and would stay in front of this one.
            activeBox?.dismissSafely()
            val options = ActivityOptions.makeBasic().apply {
                if (Build.VERSION.SDK_INT >= 34) {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                }
            }.toBundle()

            val sent = intent != null && runCatching {
                intent.send(context, 0, null, null, null, null, options)
                true
            }.getOrDefault(false)
            if (sent || launchForUser(context, packageName, user, options)) closePanel(context)
        }
    }

    /** Launches the app strictly in the notification's user profile; never falls back to another profile. */
    internal fun launchForUser(
        context: Context,
        packageName: String,
        user: UserHandle?,
        options: Bundle?,
    ): Boolean {
        val targetUser = user ?: Process.myUserHandle()
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
        val activity = runCatching {
            launcherApps.getActivityList(packageName, targetUser).firstOrNull()
        }.getOrNull() ?: return false
        return runCatching {
            launcherApps.startMainActivity(activity.componentName, targetUser, null, options)
            true
        }.getOrDefault(false)
    }

    private fun currentQuickReplies(context: Context): List<String> {
        if (!ConfigManager.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)) return emptyList()
        if (!ConfigManager.getBoolean(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES, false)) return emptyList()
        return if (ConfigManager.contains(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS)) {
            QuickReplies.decode(ConfigManager.getString(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS, ""))
        } else {
            QuickReplies.defaults(context.moduleContext())
        }
    }

    private fun ReplyEntry<ResolvedReply, PendingIntent, Icon>.toBoxContent(
        context: Context,
        quickReplies: List<String>,
    ): ReplyBox.Content =
        ReplyBox.Content(
            chat = chat,
            chatTitle = chatTitle,
            sender = sender,
            lastMessage = lastMessage,
            isGroup = isGroup,
            replyHint = replyHint,
            avatar = avatar,
            draft = draft,
            quickReplies = quickReplies,
            recentLines = recentLines,
            glassStyle = ReplyGlassStyle.resolveFromConfigManager(context),
        )
}

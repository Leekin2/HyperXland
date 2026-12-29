// Based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox

import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.logDebug
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Re-inserts a sent reply after 1900 ms when the app does not repost its notification (CN ROM).
 * Primary coordinator lookup walks live `RemoteInputController.mCallbacks` so hot-enabling works
 * without restarting System UI; `RemoteInputCoordinator.attach` is hooked only as fallback.
 */
internal object SentReplyRecoveryHook {
    private const val TAG = "HyperIsland[ReplyBox]"
    private const val OWNER = "XiaomiReplyBoxHook"
    private const val SB = "com.android.systemui.statusbar."
    private const val COORDINATOR = "${SB}notification.collection.coordinator.RemoteInputCoordinator"
    private const val MANAGER = "${SB}NotificationRemoteInputManager"
    private const val CONTROLLER_IMPL = "${SB}policy.RemoteInputViewControllerImpl"

    private val mainHandler by lazy { SafeHandler(TAG) }

    @Volatile private var coordinatorRef: WeakReference<Any>? = null
    @Volatile private var cachedRebuild: Method? = null
    @Volatile private var cachedUpdate: Method? = null

    fun cancelPending() {
        runCatching { mainHandler.removeCallbacksAndMessages(null) }
    }

    fun install(module: XposedModule, loader: ClassLoader, isEnabled: () -> Boolean) {
        val coordinatorClass = Class.forName(COORDINATOR, false, loader)
        val managerClass = Class.forName(MANAGER, false, loader)
        val rebuilderField = ReplyBoxTags.findFieldOrNull(coordinatorClass, "mRebuilder")
            ?: throw NoSuchFieldException("$COORDINATOR.mRebuilder")
        val updaterField = ReplyBoxTags.findFieldOrNull(coordinatorClass, "mNotifUpdater")
            ?: throw NoSuchFieldException("$COORDINATOR.mNotifUpdater")

        val controllerImpl = Class.forName(CONTROLLER_IMPL, false, loader)
        val entryField = ReplyBoxTags.findFieldOrNull(controllerImpl, "entry")
            ?: throw NoSuchFieldException("$CONTROLLER_IMPL.entry")
        val inputControllerField = ReplyBoxTags.findFieldOrNull(controllerImpl, "remoteInputController")
            ?: throw NoSuchFieldException("$CONTROLLER_IMPL.remoteInputController")
        val entryClass = entryField.type
        // OS4 inherits `key` from PipelineEntry; OS3 keeps `mKey` on NotificationEntry.
        val keyField = ReplyBoxTags.findFieldOrNull(entryClass, "key")
            ?: ReplyBoxTags.findFieldOrNull(entryClass, "mKey")
            ?: throw NoSuchFieldException("${entryClass.name}.key/mKey")
        val textField = ReplyBoxTags.findFieldOrNull(entryClass, "remoteInputText")
            ?: throw NoSuchFieldException("${entryClass.name}.remoteInputText")
        val mimeField = ReplyBoxTags.findFieldOrNull(entryClass, "remoteInputMimeType")
        val uriField = ReplyBoxTags.findFieldOrNull(entryClass, "remoteInputUri")
        val historyListField = ReplyBoxTags.findFieldOrNull(entryClass, "remoteInputs")
        val sbnField = ReplyBoxTags.findFieldOrNull(entryClass, "mSbn")
            ?: throw NoSuchFieldException("${entryClass.name}.mSbn")
        val spinningField = ReplyBoxTags.findFieldOrNull(inputControllerField.type, "mSpinning")
            ?: throw NoSuchFieldException("${inputControllerField.type.name}.mSpinning")

        val sendTask = resolveSendTaskClass(controllerImpl, loader)
            ?: throw ClassNotFoundException("RemoteInputViewControllerImpl send listener")
        val outerField = ReplyBoxTags.findInstanceFieldByType(sendTask, controllerImpl)
            ?: throw NoSuchFieldException("${sendTask.name} enclosing controller")
        val runMethod = sendTask.getDeclaredMethod("run")

        // Fallback capture when enabled at System UI boot (only hooked after all fields resolve).
        coordinatorClass.declaredMethods.firstOrNull { it.name == "attach" }?.let { attach ->
            module.profiledHook(OWNER, attach).intercept { chain ->
                val result = chain.proceed()
                chain.thisObject?.let { coordinatorRef = WeakReference(it) }
                result
            }
        }

        module.profiledHook(OWNER, runMethod).intercept { chain ->
            val result = chain.proceed()
            if (!isEnabled()) return@intercept result
            val task = chain.thisObject ?: return@intercept result
            val impl = outerField.get(task) ?: return@intercept result
            val entry = entryField.get(impl) ?: return@intercept result
            val inputController = inputControllerField.get(impl) ?: return@intercept result

            val key = keyField.get(entry) as? String ?: return@intercept result
            val sentText = (textField.get(entry) as? CharSequence)?.toString()
            if (sentText.isNullOrEmpty()) return@intercept result

            val token = (spinningField.get(inputController) as? Map<*, *>)?.get(key)
                ?: return@intercept result
            val historySnapshot = readHistoryCount(historyListField, entry) ?: return@intercept result
            val answered = WeakReference(sbnField.get(entry) ?: return@intercept result)
            val mime = mimeField?.get(entry)
            val uri = uriField?.get(entry)

            // Resolve coordinator via live object graph first; fall back to attach cache.
            val liveCoordinator = resolveCoordinator(inputController, managerClass, coordinatorClass)
            if (liveCoordinator != null) coordinatorRef = WeakReference(liveCoordinator)

            val entryRef = WeakReference(entry)
            val controllerRef = WeakReference(inputController)
            mainHandler.postDelayed({
                safely(TAG) {
                    val liveEntry = entryRef.get() ?: return@safely
                    val liveController = controllerRef.get() ?: return@safely
                    val inserted = attemptRecovery(
                        enabled = isEnabled(),
                        liveEntry = liveEntry,
                        liveController = liveController,
                        key = key,
                        token = token,
                        sentText = sentText,
                        mime = mime,
                        uri = uri,
                        historyCountAtSend = historySnapshot,
                        answered = answered.get(),
                        spinningField = spinningField,
                        historyListField = historyListField,
                        sbnField = sbnField,
                        rebuilderField = rebuilderField,
                        updaterField = updaterField,
                        managerClass = managerClass,
                        coordinatorClass = coordinatorClass,
                    )
                    if (inserted) module.logDebug(TAG) { "sent reply inserted into notification" }
                }
            }, ReplyBoxTags.SENT_REPLY_RECOVERY_DELAY_MS)
            result
        }
    }

    internal fun attemptRecovery(
        enabled: Boolean,
        liveEntry: Any,
        liveController: Any,
        key: String,
        token: Any,
        sentText: String,
        mime: Any?,
        uri: Any?,
        historyCountAtSend: Int,
        answered: Any?,
        spinningField: Field,
        historyListField: Field?,
        sbnField: Field,
        rebuilderField: Field,
        updaterField: Field,
        managerClass: Class<*>,
        coordinatorClass: Class<*>,
    ): Boolean {
        if (!enabled) return false
        val owner = resolveCoordinator(liveController, managerClass, coordinatorClass) ?: return false
        val spinning = runCatching { spinningField.get(liveController) as? Map<*, *> }.getOrNull()
        val spinnerReadOk = spinning != null
        val spinnerMatches = spinning != null && spinning[key] === token
        val sameNotification = answered != null && runCatching { sbnField.get(liveEntry) }.getOrNull() === answered
        val currentHistory = readHistorySnapshot(historyListField, liveEntry)
        val extrasHead = readExtrasHeadHistoryText(sbnField, liveEntry)

        val shouldInsert = ReplyBoxTags.shouldRecoverSentReply(
            enabled = enabled,
            spinnerReadOk = spinnerReadOk,
            spinnerMatchesToken = spinnerMatches,
            sameNotification = sameNotification,
            historyReadOk = currentHistory != null,
            historyCountAtSend = historyCountAtSend,
            currentHistoryCount = currentHistory?.first ?: Int.MAX_VALUE,
            headHistoryText = currentHistory?.second,
            extrasHeadHistoryText = extrasHead,
            sentText = sentText,
        )
        if (!shouldInsert) return false

        val rebuilder = rebuilderField.get(owner) ?: return false
        val updater = updaterField.get(owner) ?: return false
        val rebuild = resolveRebuildMethod(rebuilder) ?: return false
        val update = resolveUpdateMethod(updater) ?: return false
        if (rebuild.parameterCount != 5 || update.parameterCount != 2) return false
        val sbn = rebuild.invoke(rebuilder, liveEntry, sentText, false, mime, uri) ?: return false
        update.invoke(updater, sbn, "xHyperIsland: reply sent, app did not update")
        return true
    }

    internal fun resetForTest(fallbackCoordinator: Any? = null) {
        coordinatorRef = fallbackCoordinator?.let { WeakReference(it) }
        cachedRebuild = null
        cachedUpdate = null
    }

    private fun resolveCoordinator(
        controller: Any,
        managerClass: Class<*>,
        coordinatorClass: Class<*>,
    ): Any? {
        val live = ReplyBoxTags.resolveCoordinatorFromController(controller, managerClass, coordinatorClass)
        if (live != null) {
            coordinatorRef = WeakReference(live)
            return live
        }
        return coordinatorRef?.get()
    }

    private fun resolveRebuildMethod(rebuilder: Any): Method? {
        val cached = cachedRebuild
        if (cached != null && cached.declaringClass.isInstance(rebuilder)) return cached
        return ReplyBoxTags.findMethodOrNull(rebuilder.javaClass, "rebuildWithRemoteInputInserted", 5)
            ?.also { cachedRebuild = it }
    }

    private fun resolveUpdateMethod(updater: Any): Method? {
        val cached = cachedUpdate
        if (cached != null && cached.declaringClass.isInstance(updater)) return cached
        return ReplyBoxTags.findMethodOrNull(updater.javaClass, "onInternalNotificationUpdate", 2)
            ?.also { cachedUpdate = it }
    }

    private fun readHistoryCount(historyField: Field?, entry: Any): Int? {
        if (historyField == null) return null
        val raw = runCatching { historyField.get(entry) }.getOrElse { return null }
        if (raw == null) return 0
        return (raw as? List<*>)?.size
    }

    private fun readHistorySnapshot(historyField: Field?, entry: Any): Pair<Int, String?>? {
        if (historyField == null) return null
        val raw = runCatching { historyField.get(entry) }.getOrElse { return null }
        if (raw == null) return 0 to null
        val list = raw as? List<*> ?: return null
        val head = list.firstOrNull()
        val headText = extractHistoryItemText(head)
        return list.size to headText
    }

    private fun readExtrasHeadHistoryText(sbnField: Field, entry: Any): String? {
        val sbn = runCatching { sbnField.get(entry) as? StatusBarNotification }.getOrNull() ?: return null
        val extras = sbn.notification?.extras ?: return null
        @Suppress("DEPRECATION")
        val items = runCatching { extras.getParcelableArray("android.remoteInputHistoryItems") }.getOrNull()
            ?: return null
        return extractHistoryItemText(items.firstOrNull())
    }

    private fun extractHistoryItemText(item: Any?): String? {
        if (item == null) return null
        return runCatching {
            item.javaClass.getMethod("getText").invoke(item)?.toString()
        }.getOrNull()
    }

    internal fun resolveSendTaskClass(controllerImpl: Class<*>, loader: ClassLoader?): Class<*>? {
        val field = ReplyBoxTags.findFieldOrNull(controllerImpl, "onSendRemoteInputListener")
        if (field != null) {
            val type = field.type
            if (!type.isInterface && !Modifier.isAbstract(type.modifiers) &&
                Runnable::class.java.isAssignableFrom(type)
            ) {
                return type
            }
        }
        var match: Class<*>? = null
        runCatching {
            for (inner in controllerImpl.declaredClasses) {
                if (inner.isInterface || Modifier.isAbstract(inner.modifiers)) continue
                if (!Runnable::class.java.isAssignableFrom(inner)) continue
                if (inner.name.contains("\$onSendRemoteInputListener\$")) {
                    if (match != null) return null
                    match = inner
                }
            }
        }
        if (match != null) return match
        if (loader != null) {
            return runCatching {
                Class.forName("${controllerImpl.name}\$onSendRemoteInputListener\$1", false, loader)
            }.getOrNull()?.takeIf { Runnable::class.java.isAssignableFrom(it) }
        }
        return null
    }
}

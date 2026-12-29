package io.github.leekin2.xhyperisland.xposed.reply

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput

/**
 * Pure, Android-free specification of a notification action's [RemoteInput].
 */
data class RemoteInputSpec(
    val resultKey: String,
    val label: String? = null,
    val allowFreeFormInput: Boolean = true,
)

/**
 * Pure, Android-free specification of a notification action for reply selection.
 */
data class ActionSpec(
    val index: Int,
    val semanticAction: Int = SEMANTIC_ACTION_NONE,
    val isContextual: Boolean = false,
    val hasIntent: Boolean = true,
    val title: String? = null,
    val remoteInputs: List<RemoteInputSpec> = emptyList(),
) {
    companion object {
        const val SEMANTIC_ACTION_NONE = 0
        const val SEMANTIC_ACTION_REPLY = 1
    }
}

data class SelectedReply(
    val fromWearable: Boolean,
    val actionIndex: Int,
    val remoteInputIndex: Int,
)

enum class IslandActionMode {
    NORMAL,
    REPLY,
    SMALL_WINDOW,
}

/**
 * Pure rules for choosing a reply action, recognizing chat notifications,
 * and deciding which island action button to place first.
 */
object ReplySelector {

    val KNOWN_CHAT_PACKAGES: Set<String> = setOf(
        "com.tencent.mm",
        "com.tencent.mobileqq",
    )

    /**
     * Picks a reply action accepting free-form text. Prefers [ActionSpec.SEMANTIC_ACTION_REPLY],
     * otherwise the first eligible action. Ignores contextual actions and choices-only inputs.
     * Falls back to wearable extender actions when visible actions have no eligible reply.
     */
    fun selectReply(
        visible: List<ActionSpec>,
        wearable: List<ActionSpec> = emptyList(),
    ): SelectedReply? {
        pickFrom(visible, fromWearable = false)?.let { return it }
        return pickFrom(wearable, fromWearable = true)
    }

    private fun pickFrom(actions: List<ActionSpec>, fromWearable: Boolean): SelectedReply? {
        var firstFallback: SelectedReply? = null
        for (action in actions) {
            if (!action.hasIntent || action.isContextual) continue
            val inputIndex = action.remoteInputs.indexOfFirst { input ->
                input.allowFreeFormInput && input.resultKey.isNotEmpty()
            }
            if (inputIndex < 0) continue
            val candidate = SelectedReply(
                fromWearable = fromWearable,
                actionIndex = action.index,
                remoteInputIndex = inputIndex,
            )
            if (action.semanticAction == ActionSpec.SEMANTIC_ACTION_REPLY) {
                return candidate
            }
            if (firstFallback == null) {
                firstFallback = candidate
            }
        }
        return firstFallback
    }

    /**
     * True only for genuine chat notifications (never mail, news, shopping, etc.).
     */
    fun isChatNotification(
        packageName: String,
        category: String?,
        hasMessagingStyle: Boolean,
    ): Boolean {
        if (category.equals("msg", ignoreCase = true)) return true
        if (hasMessagingStyle) return true
        return packageName in KNOWN_CHAT_PACKAGES
    }

    /**
     * Decides whether to prepend Reply, Small Window, or keep normal island actions.
     */
    fun decideActionMode(
        replyFeatureEnabled: Boolean,
        detectedCode: Boolean,
        isLive: Boolean,
        isGroupSummary: Boolean,
        hasReply: Boolean,
        isChat: Boolean,
        supportsSmallWindow: Boolean,
    ): IslandActionMode {
        if (!replyFeatureEnabled || detectedCode || isLive || isGroupSummary) {
            return IslandActionMode.NORMAL
        }
        if (hasReply) return IslandActionMode.REPLY
        if (isChat && supportsSmallWindow) return IslandActionMode.SMALL_WINDOW
        return IslandActionMode.NORMAL
    }
}

/**
 * Resolved Android reply target extracted from a notification.
 */
data class ResolvedReply(
    val pendingIntent: PendingIntent,
    val remoteInputs: Array<RemoteInput>,
    val primaryRemoteInput: RemoteInput,
    val label: String?,
    /** Meant for Android Auto; such an intent may leave open which app it goes to. */
    val fromCar: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ResolvedReply) return false
        return pendingIntent == other.pendingIntent &&
            primaryRemoteInput.resultKey == other.primaryRemoteInput.resultKey &&
            label == other.label &&
            remoteInputs.contentEquals(other.remoteInputs)
    }

    override fun hashCode(): Int {
        var result = pendingIntent.hashCode()
        result = 31 * result + remoteInputs.contentHashCode()
        result = 31 * result + primaryRemoteInput.resultKey.hashCode()
        result = 31 * result + (label?.hashCode() ?: 0)
        return result
    }
}

/**
 * Extracts a [ResolvedReply] from an Android [Notification] using [ReplySelector].
 */
internal object ReplyExtractor {

    fun extract(notification: Notification): ResolvedReply? {
        val visibleActions = notification.actions?.toList().orEmpty()
        val wearableActions = runCatching {
            Notification.WearableExtender(notification).actions.orEmpty()
        }.getOrDefault(emptyList())

        val selected = ReplySelector.selectReply(
            visible = visibleActions.toSpecs(),
            wearable = wearableActions.toSpecs(),
        ) ?: return carReply(notification)

        val sourceList = if (selected.fromWearable) wearableActions else visibleActions
        val action = sourceList.getOrNull(selected.actionIndex) ?: return null
        val intent = action.actionIntent ?: return null
        val inputs = action.remoteInputs ?: return null
        val primary = inputs.getOrNull(selected.remoteInputIndex) ?: return null
        val hint = primary.label?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        return ResolvedReply(
            pendingIntent = intent,
            remoteInputs = inputs,
            primaryRemoteInput = primary,
            label = hint,
        )
    }

    /** WeChat has no reply button. It offers a reply to cars only, and only where Android Auto is installed. */
    private fun carReply(notification: Notification): ResolvedReply? = runCatching {
        val conversation = Notification.CarExtender(notification).unreadConversation
        val intent = conversation?.replyPendingIntent
        val input = conversation?.remoteInput?.takeIf { it.allowFreeFormInput && it.resultKey.isNotEmpty() }
        if (intent == null || input == null) return@runCatching null
        ResolvedReply(
            pendingIntent = intent,
            remoteInputs = arrayOf(input),
            primaryRemoteInput = input,
            label = input.label?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            fromCar = true,
        )
    }.getOrNull()

    private fun List<Notification.Action>.toSpecs(): List<ActionSpec> = mapIndexed { idx, action ->
        val inputs = action.remoteInputs?.map { input ->
            RemoteInputSpec(
                resultKey = input.resultKey.orEmpty(),
                label = input.label?.toString(),
                allowFreeFormInput = input.allowFreeFormInput,
            )
        }.orEmpty()
        ActionSpec(
            index = idx,
            semanticAction = action.semanticAction,
            isContextual = action.isContextual,
            hasIntent = action.actionIntent != null,
            title = action.title?.toString(),
            remoteInputs = inputs,
        )
    }
}

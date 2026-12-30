package io.github.leekin2.xhyperisland.xposed.message

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import java.lang.reflect.Method
import java.util.Collections

/**
 * Identifies verified ongoing VoIP calls (CallStyle ongoing calls and Telegram's ongoing call
 * notification) while leaving incoming/ringing/screening calls, system dialers, promoted calls,
 * and ambiguous notifications untouched.
 *
 * Pure classification logic lives in [classify] so every rule can be unit tested without Android.
 */
object CallDetector {

    const val CALL_TYPE_INCOMING = 1
    const val CALL_TYPE_ONGOING = 2
    const val CALL_TYPE_SCREENING = 3

    const val TELEGRAM_PACKAGE = "org.telegram.messenger"
    const val TELEGRAM_ONGOING_CALL_ID = 201
    const val TELEGRAM_END_CALL_SUFFIX = ".END_CALL"

    /** Allowable past age when trusting an app's chronometer timestamp (24 hours). */
    internal const val MAX_PAST_AGE_MS = 24L * 60L * 60L * 1000L

    /** Allowable forward clock skew when trusting an app's chronometer timestamp (60 seconds). */
    internal const val MAX_FUTURE_SKEW_MS = 60_000L

    private const val MAX_PROBE_CACHE = 128

    private val SYSTEM_DIALER_PACKAGES = setOf(
        "com.android.incallui",
        "com.xiaomi.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.server.telecom",
        "com.os.callservice",
    )

    private val KNOWN_MUTE_ACTION_TOKENS = listOf(
        "toggle_mic",
        "toggle_mute",
        "mute_call",
        "mute_mic",
        "action_mute",
        "audio_mute",
    )

    sealed interface ActionIntentProbe {
        /** Reading the PendingIntent succeeded; [action] may still be null if the Intent had none. */
        data class Resolved(val action: String?) : ActionIntentProbe

        /** Reading the PendingIntent failed (missing permission, hidden API refusal, or null Intent). */
        data object Unverified : ActionIntentProbe
    }

    data class CallActionInput(
        val index: Int,
        val title: String?,
        val hasRemoteInput: Boolean,
        val isHangUpMatch: Boolean = false,
        val intentAction: String? = null,
    )

    data class CallInput(
        val packageName: String,
        val notificationId: Int,
        val category: String?,
        val template: String?,
        val callType: Int?,
        val hasFullScreenIntent: Boolean,
        val hasAnswerIntent: Boolean,
        val hasDeclineIntent: Boolean,
        val hasHangUpIntent: Boolean,
        val isGroupSummary: Boolean,
        val isOngoing: Boolean,
        val isForegroundService: Boolean,
        val hasOwnFocusParam: Boolean,
        val isPromotedOngoing: Boolean,
        val usesChronometer: Boolean,
        val whenTime: Long,
        val nowWallClock: Long,
        val callPersonName: String?,
        val title: String?,
        val text: String?,
        val subText: String?,
        val actions: List<CallActionInput> = emptyList(),
        val telegramEndCallProbe: ActionIntentProbe? = null,
        val defaultDialerPackage: String? = null,
        val fallbackOngoingStatus: String = "",
    )

    sealed interface CallVerdict {
        /** Verified ongoing VoIP call eligible for a separate proxy call island. */
        data class Ongoing(
            val caller: String,
            /** Status text shown in the card and (when [timerWhen] is null) on the right side of the island. */
            val statusText: String,
            /** Real chronometer start time (epoch ms), or null when the app does not provide one. */
            val timerWhen: Long?,
            /** Wall-clock reference paired with [timerWhen], or null when [timerWhen] is null. */
            val timerSystemCurrent: Long?,
            /** True when the hang-up PendingIntent comes from [Notification.EXTRA_HANG_UP_INTENT]. */
            val hangUpFromExtra: Boolean,
            /** Matching notification action index for the hang-up button, if present. */
            val hangUpActionIndex: Int?,
            /** Verified mute action index, or null when absent or ambiguous. */
            val muteActionIndex: Int?,
            val isTelegram: Boolean,
        ) : CallVerdict

        /** Incoming/ringing/screening/unrecognized call: must remain interruptive (LEAVE). */
        data object IncomingOrInterruptive : CallVerdict

        /** Telegram ongoing candidate whose PendingIntent could not be verified. */
        data object UnverifiedTelegram : CallVerdict

        /** Telegram empty ongoing call placeholder (id=201, no text/actions); never island or card. */
        data object TelegramPlaceholder : CallVerdict

        /** Not a call notification; proceed through the regular notification flow. */
        data object NotCall : CallVerdict
    }

    /** Cached PendingIntent.getIntent() probe result per notification key. */
    private data class ProbeCacheEntry(
        val postTime: Long,
        val intentHash: Int,
        val result: ActionIntentProbe,
    )

    private val probeCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, ProbeCacheEntry>(32, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, ProbeCacheEntry>?,
            ): Boolean = size > MAX_PROBE_CACHE
        },
    )

    @Volatile
    private var getIntentMethodResolved = false
    @Volatile
    private var cachedGetIntentMethod: Method? = null

    fun clearProbe(key: String) {
        synchronized(probeCache) {
            probeCache.remove(key)
            val prefix = "$key#a"
            val iter = probeCache.keys.iterator()
            while (iter.hasNext()) {
                if (iter.next().startsWith(prefix)) iter.remove()
            }
        }
    }

    fun clearAllProbes() {
        probeCache.clear()
    }

    fun isSystemDialer(packageName: String, defaultDialerPackage: String? = null): Boolean {
        if (packageName in SYSTEM_DIALER_PACKAGES) return true
        val dialer = defaultDialerPackage?.trim()
        return !dialer.isNullOrEmpty() && packageName == dialer
    }

    /**
     * Pure classification of a notification snapshot.
     *
     * Rules:
     * - Incoming, ringing, screening, or full-screen calls are always [CallVerdict.IncomingOrInterruptive].
     * - System dialers, promoted ongoing calls, and notifications with their own focus param never
     *   produce a call island.
     * - CallStyle ongoing (`callType == 2`) uses the app's chronometer only when `usesChronometer`
     *   is true and `whenTime` is valid; otherwise shows status text without inventing a timer.
     * - Telegram (`org.telegram.messenger`, id 201, single action) requires a verified
     *   `<pkg>.END_CALL` PendingIntent and non-blank contact text, and never invents a timer.
     */
    fun classify(input: CallInput): CallVerdict {
        val normalizedCategory = input.category?.trim()?.lowercase().orEmpty()
        val isCallShape = normalizedCategory == Notification.CATEGORY_CALL ||
            input.template.orEmpty().contains("CallStyle", ignoreCase = true) ||
            input.callType != null

        // Incoming / ringing / screening / full-screen alerts are always left untouched.
        if (input.hasFullScreenIntent ||
            input.hasAnswerIntent ||
            input.hasDeclineIntent ||
            input.callType == CALL_TYPE_INCOMING ||
            input.callType == CALL_TYPE_SCREENING
        ) {
            return CallVerdict.IncomingOrInterruptive
        }

        if (isSystemDialer(input.packageName, input.defaultDialerPackage)) {
            return if (isCallShape) CallVerdict.IncomingOrInterruptive else CallVerdict.NotCall
        }
        if (input.hasOwnFocusParam || input.isPromotedOngoing || input.isGroupSummary) {
            return if (isCallShape) CallVerdict.IncomingOrInterruptive else CallVerdict.NotCall
        }

        val isPersistent = input.isOngoing || input.isForegroundService
        if (!isPersistent) {
            return if (isCallShape) CallVerdict.IncomingOrInterruptive else CallVerdict.NotCall
        }

        // Path A: Standard CallStyle ongoing / outgoing call (WhatsApp, Discord, Instagram, ...).
        if (input.callType == CALL_TYPE_ONGOING) {
            val caller = cleanText(input.callPersonName) ?: cleanText(input.title)
                ?: return CallVerdict.IncomingOrInterruptive
            val hasRealChronometer = isPlausibleChronometerWhen(
                usesChronometer = input.usesChronometer,
                whenTime = input.whenTime,
                nowWallClock = input.nowWallClock,
            )
            val statusText = pickStatusText(
                caller = caller,
                text = input.text,
                subText = input.subText,
                fallback = input.fallbackOngoingStatus,
            )
            val hangUpActionIndex = input.actions.firstOrNull {
                !it.hasRemoteInput && it.isHangUpMatch
            }?.index
            val muteActionIndex = input.actions.firstOrNull {
                !it.hasRemoteInput && !it.isHangUpMatch && isKnownMuteAction(it.intentAction)
            }?.index
            return CallVerdict.Ongoing(
                caller = caller,
                statusText = statusText,
                timerWhen = if (hasRealChronometer) input.whenTime else null,
                timerSystemCurrent = if (hasRealChronometer) input.nowWallClock else null,
                hangUpFromExtra = input.hasHangUpIntent,
                hangUpActionIndex = hangUpActionIndex,
                muteActionIndex = muteActionIndex,
                isTelegram = false,
            )
        }

        // Path B: Telegram ongoing call (id=201, no CallStyle, category=null, single END_CALL action).
        // Any non-verified / placeholder variant on Telegram id=201 stays out of normal RESTYLE flow.
        if (input.packageName == TELEGRAM_PACKAGE && input.notificationId == TELEGRAM_ONGOING_CALL_ID) {
            val caller = cleanText(input.text)
            if (caller == null || !isTelegramCandidate(input)) {
                return CallVerdict.TelegramPlaceholder
            }
            val expectedAction = "${input.packageName}$TELEGRAM_END_CALL_SUFFIX"
            return when (val probe = input.telegramEndCallProbe) {
                is ActionIntentProbe.Resolved -> {
                    if (probe.action == expectedAction) {
                        val status = cleanText(input.fallbackOngoingStatus) ?: ""
                        CallVerdict.Ongoing(
                            caller = caller,
                            statusText = status,
                            timerWhen = null,
                            timerSystemCurrent = null,
                            hangUpFromExtra = false,
                            hangUpActionIndex = input.actions[0].index,
                            muteActionIndex = null,
                            isTelegram = true,
                        )
                    } else {
                        CallVerdict.TelegramPlaceholder
                    }
                }
                ActionIntentProbe.Unverified -> CallVerdict.UnverifiedTelegram
                null -> CallVerdict.TelegramPlaceholder
            }
        }

        return if (isCallShape) CallVerdict.IncomingOrInterruptive else CallVerdict.NotCall
    }

    /**
     * Reads [sbn] cheaply and classifies it. Only invokes `PendingIntent.getIntent()` (cached per
     * `sbn.key`) when the notification matches a Telegram ongoing candidate or a CallStyle
     * secondary action check.
     */
    fun inspect(
        context: Context,
        sbn: StatusBarNotification,
        nowWallClock: Long,
        fallbackOngoingStatus: () -> String,
    ): CallVerdict {
        val notif = sbn.notification ?: return CallVerdict.NotCall
        val extras = notif.extras ?: return CallVerdict.NotCall
        val pkg = sbn.packageName.orEmpty()
        val callType = if (extras.containsKey(Notification.EXTRA_CALL_TYPE)) {
            runCatching { extras.getInt(Notification.EXTRA_CALL_TYPE, 0) }.getOrDefault(0)
                .takeIf { it != 0 }
        } else {
            null
        }
        val answerIntent = readPendingIntent(extras, Notification.EXTRA_ANSWER_INTENT)
        val declineIntent = readPendingIntent(extras, Notification.EXTRA_DECLINE_INTENT)
        val hangUpIntent = readPendingIntent(extras, Notification.EXTRA_HANG_UP_INTENT)
        val callPerson = readCallPerson(extras)
        val title = runCatching { extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }.getOrNull()
        val text = runCatching { extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() }.getOrNull()
        val subText = runCatching { extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() }.getOrNull()
        val rawActions = notif.actions.orEmpty()
        val isPersistent = (notif.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)) != 0
        val hasOwnFocus = extras.containsKey("miui.focus.param") ||
            extras.getString("miui.focus.param.custom")?.contains("param_island") == true
        val isPromoted = (notif.flags and Notification.FLAG_PROMOTED_ONGOING) != 0
        val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isTelegramCandidate = pkg == TELEGRAM_PACKAGE &&
            sbn.id == TELEGRAM_ONGOING_CALL_ID &&
            callType == null &&
            notif.fullScreenIntent == null &&
            answerIntent == null &&
            declineIntent == null &&
            isPersistent &&
            !hasOwnFocus &&
            !isPromoted &&
            !isGroupSummary &&
            rawActions.size == 1 &&
            rawActions[0]?.actionIntent != null &&
            rawActions[0]?.remoteInputs.isNullOrEmpty() &&
            !cleanText(text).isNullOrEmpty()

        val telegramProbe = if (isTelegramCandidate) {
            probeActionIntentCached(
                key = sbn.key,
                postTime = sbn.postTime,
                pendingIntent = rawActions[0].actionIntent,
            )
        } else {
            null
        }

        val shouldProbeMute = callType == CALL_TYPE_ONGOING &&
            notif.fullScreenIntent == null &&
            answerIntent == null &&
            declineIntent == null &&
            isPersistent &&
            !hasOwnFocus &&
            !isPromoted &&
            !isGroupSummary

        val actionInputs = rawActions.mapIndexedNotNull { idx, action ->
            if (action == null || action.actionIntent == null) return@mapIndexedNotNull null
            val hasRemote = !action.remoteInputs.isNullOrEmpty()
            val isHangUp = hangUpIntent != null && action.actionIntent == hangUpIntent
            val intentAction = if (shouldProbeMute && !hasRemote && !isHangUp) {
                when (val probed = probeActionIntentCached("${sbn.key}#a$idx", sbn.postTime, action.actionIntent)) {
                    is ActionIntentProbe.Resolved -> probed.action
                    ActionIntentProbe.Unverified -> null
                }
            } else {
                null
            }
            CallActionInput(
                index = idx,
                title = action.title?.toString(),
                hasRemoteInput = hasRemote,
                isHangUpMatch = isHangUp,
                intentAction = intentAction,
            )
        }

        val defaultDialer = if (callType == CALL_TYPE_ONGOING ||
            notif.category?.equals(Notification.CATEGORY_CALL, ignoreCase = true) == true
        ) {
            resolveDefaultDialer(context)
        } else {
            null
        }

        val verdict = classify(
            CallInput(
                packageName = pkg,
                notificationId = sbn.id,
                category = notif.category,
                template = extras.getString(Notification.EXTRA_TEMPLATE),
                callType = callType,
                hasFullScreenIntent = notif.fullScreenIntent != null,
                hasAnswerIntent = answerIntent != null,
                hasDeclineIntent = declineIntent != null,
                hasHangUpIntent = hangUpIntent != null,
                isGroupSummary = isGroupSummary,
                isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0,
                isForegroundService = (notif.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
                hasOwnFocusParam = hasOwnFocus,
                isPromotedOngoing = isPromoted,
                usesChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false),
                whenTime = notif.`when`,
                nowWallClock = nowWallClock,
                callPersonName = runCatching { callPerson?.name?.toString() }.getOrNull(),
                title = title,
                text = text,
                subText = subText,
                actions = actionInputs,
                telegramEndCallProbe = telegramProbe,
                defaultDialerPackage = defaultDialer,
                fallbackOngoingStatus = "",
            ),
        )
        return if (verdict is CallVerdict.Ongoing && verdict.statusText.isEmpty()) {
            verdict.copy(statusText = cleanText(fallbackOngoingStatus()) ?: "")
        } else {
            verdict
        }
    }

    /** Builds the verified button list (max 2: Hang up, optionally Mute) for an ongoing call. */
    fun buildActions(
        notif: Notification,
        verdict: CallVerdict.Ongoing,
        hangUpFallbackLabel: String,
        muteFallbackLabel: String,
    ): List<Notification.Action> {
        val extras = notif.extras
        val rawActions = notif.actions.orEmpty()
        val result = ArrayList<Notification.Action>(2)

        val hangUpPi = when {
            verdict.hangUpFromExtra && extras != null ->
                readPendingIntent(extras, Notification.EXTRA_HANG_UP_INTENT)
            verdict.hangUpActionIndex != null ->
                rawActions.getOrNull(verdict.hangUpActionIndex)?.actionIntent
            else -> null
        }
        if (hangUpPi != null) {
            val matched = verdict.hangUpActionIndex?.let { rawActions.getOrNull(it) }
            val label = cleanText(matched?.title?.toString()) ?: hangUpFallbackLabel
            if (label.isNotBlank()) {
                result += Notification.Action.Builder(matched?.getIcon(), label, hangUpPi).build()
            }
        }

        val muteAction = verdict.muteActionIndex?.let { rawActions.getOrNull(it) }
        val mutePi = muteAction?.actionIntent
        if (muteAction != null && mutePi != null && mutePi != hangUpPi) {
            val label = cleanText(muteAction.title?.toString()) ?: muteFallbackLabel
            if (label.isNotBlank()) {
                result += Notification.Action.Builder(muteAction.getIcon(), label, mutePi).build()
            }
        }
        return result
    }

    /** Extracts the caller's person icon when available from [Notification.EXTRA_CALL_PERSON]. */
    fun extractCallPersonIcon(notif: Notification): android.graphics.drawable.Icon? =
        runCatching { readCallPerson(notif.extras)?.icon }.getOrNull()

    internal fun isPlausibleChronometerWhen(
        usesChronometer: Boolean,
        whenTime: Long,
        nowWallClock: Long,
    ): Boolean {
        if (!usesChronometer || whenTime <= 0L) return false
        val minAllowed = nowWallClock - MAX_PAST_AGE_MS
        val maxAllowed = nowWallClock + MAX_FUTURE_SKEW_MS
        return whenTime in minAllowed..maxAllowed
    }

    internal fun isKnownMuteAction(intentAction: String?): Boolean {
        val normalized = intentAction?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return false
        if ("hangup" in normalized || "end_call" in normalized || "decline" in normalized || "answer" in normalized) {
            return false
        }
        return KNOWN_MUTE_ACTION_TOKENS.any { it in normalized }
    }

    private fun isTelegramCandidate(input: CallInput): Boolean =
        input.packageName == TELEGRAM_PACKAGE &&
            input.notificationId == TELEGRAM_ONGOING_CALL_ID &&
            input.actions.size == 1 &&
            !input.actions[0].hasRemoteInput

    private fun pickStatusText(
        caller: String,
        text: String?,
        subText: String?,
        fallback: String,
    ): String {
        val cleanTextValue = cleanText(text)
        if (cleanTextValue != null && !cleanTextValue.equals(caller, ignoreCase = true)) {
            return cleanTextValue
        }
        val cleanSub = cleanText(subText)
        if (cleanSub != null && !cleanSub.equals(caller, ignoreCase = true)) {
            return cleanSub
        }
        return cleanText(fallback) ?: ""
    }

    private fun cleanText(raw: String?): String? =
        raw?.let(MessageText::clean)?.takeIf { it.isNotEmpty() }

    private fun probeActionIntentCached(
        key: String,
        postTime: Long,
        pendingIntent: PendingIntent,
    ): ActionIntentProbe {
        val piHash = pendingIntent.hashCode()
        probeCache[key]?.let { cached ->
            if (cached.postTime == postTime && cached.intentHash == piHash) {
                return cached.result
            }
        }
        val probed = probeActionIntent(pendingIntent)
        probeCache[key] = ProbeCacheEntry(postTime, piHash, probed)
        return probed
    }

    private fun probeActionIntent(pendingIntent: PendingIntent): ActionIntentProbe {
        val method = resolveGetIntentMethod() ?: return ActionIntentProbe.Unverified
        return runCatching {
            val intent = method.invoke(pendingIntent) as? Intent
            if (intent == null) ActionIntentProbe.Unverified
            else ActionIntentProbe.Resolved(intent.action)
        }.getOrElse {
            ActionIntentProbe.Unverified
        }
    }

    private fun resolveGetIntentMethod(): Method? {
        if (getIntentMethodResolved) return cachedGetIntentMethod
        val method = runCatching {
            PendingIntent::class.java.getMethod("getIntent")
        }.getOrNull()
        cachedGetIntentMethod = method
        getIntentMethodResolved = true
        return method
    }

    private fun readPendingIntent(extras: android.os.Bundle, key: String): PendingIntent? =
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                extras.getParcelable(key, PendingIntent::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelable(key)
            }
        }.getOrNull()

    private fun readCallPerson(extras: android.os.Bundle?): Person? {
        if (extras == null) return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                extras.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelable(Notification.EXTRA_CALL_PERSON)
            }
        }.getOrNull()
    }

    private fun resolveDefaultDialer(context: Context): String? = runCatching {
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
    }.getOrNull()
}

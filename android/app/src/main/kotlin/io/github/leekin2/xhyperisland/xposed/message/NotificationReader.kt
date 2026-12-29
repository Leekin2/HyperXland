package io.github.leekin2.xhyperisland.xposed.message

import android.app.Notification
import android.app.Person
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification

data class ReadNotification(
    val text: NotificationText,
    val avatar: Icon?,
)

object NotificationReader {

    private const val MAX_LABEL_CACHE = 128
    private const val XIAOMI_SMS = "com.android.mms"

    private val appLabelCache = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > MAX_LABEL_CACHE
        }
    }

    fun read(context: Context, sbn: StatusBarNotification): ReadNotification {
        val pkg = runCatching { sbn.packageName.orEmpty() }.getOrDefault("")
        val notif = runCatching { sbn.notification }.getOrNull()
        val extras = runCatching { notif?.extras }.getOrNull() ?: Bundle.EMPTY

        val appLabel = resolveAppLabel(context, pkg)
        val title = readCharSeq(extras, Notification.EXTRA_TITLE)
        val bigTitle = readCharSeq(extras, Notification.EXTRA_TITLE_BIG)
        val conversationTitle = readCharSeq(extras, Notification.EXTRA_CONVERSATION_TITLE)
        val isGroupFlag = runCatching {
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        }.getOrDefault(false)
        val text = readCharSeq(extras, Notification.EXTRA_TEXT)
        val bigText = readCharSeq(extras, Notification.EXTRA_BIG_TEXT)
        val lines = runCatching {
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString() }
                ?: emptyList()
        }.getOrDefault(emptyList())
        val infoText = readCharSeq(extras, Notification.EXTRA_INFO_TEXT)
        val ticker = runCatching { notif?.tickerText?.toString() }.getOrNull()
        val subText = readCharSeq(extras, Notification.EXTRA_SUB_TEXT)
        val summaryText = readCharSeq(extras, Notification.EXTRA_SUMMARY_TEXT)
        val shortCriticalText = readCharSeq(extras, "android.shortCriticalText")
        val hasPicture = runCatching {
            extras.containsKey(Notification.EXTRA_PICTURE) ||
                extras.containsKey(Notification.EXTRA_PICTURE_ICON)
        }.getOrDefault(false)

        val selfPerson = runCatching {
            extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
        }.getOrNull()
        @Suppress("DEPRECATION")
        val selfDisplayName = readCharSeq(extras, Notification.EXTRA_SELF_DISPLAY_NAME)

        val rawMessages = runCatching {
            val parcelables = extras.getParcelableArray(
                Notification.EXTRA_MESSAGES,
                Parcelable::class.java,
            )
            if (parcelables.isNullOrEmpty()) {
                emptyList()
            } else {
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(parcelables)
            }
        }.getOrDefault(emptyList())

        var lastSenderPerson: Person? = null
        val chatLines = ArrayList<ChatLine>(rawMessages.size)
        for (msg in rawMessages) {
            val senderPerson = runCatching { msg.senderPerson }.getOrNull()
            val senderName = runCatching {
                senderPerson?.name?.toString()
                    ?: @Suppress("DEPRECATION") msg.sender?.toString()
            }.getOrNull()
            val msgText = runCatching { msg.text?.toString() }.getOrNull()
            val mimeType = runCatching { msg.dataMimeType }.getOrNull()
            val timestamp = runCatching { msg.timestamp }.getOrDefault(0L)
            val fromSelf = isFromSelf(
                senderPerson = senderPerson,
                senderName = senderName,
                selfPerson = selfPerson,
                selfDisplayName = selfDisplayName,
            )
            chatLines.add(
                ChatLine(
                    sender = senderName,
                    text = msgText,
                    mimeType = mimeType,
                    time = timestamp,
                    fromSelf = fromSelf,
                ),
            )
            lastSenderPerson = senderPerson
        }
        // Gemini names itself both as the sender and as the user of the phone. A name is the only thing that
        // makes these lines ours, so without anybody else in the chat they count as received.
        val nameOnly = rawMessages.isNotEmpty() && isNameOnlySelfChat(
            senderNames = chatLines.map { it.sender },
            allFromSelf = chatLines.all { it.fromSelf },
            hasIdentity = hasIdentity(selfPerson) ||
                rawMessages.any { msg -> hasIdentity(runCatching { msg.senderPerson }.getOrNull()) },
            answered = runCatching {
                !extras.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY).isNullOrEmpty()
            }.getOrDefault(false),
            canReply = runCatching {
                notif?.actions?.any { !it.remoteInputs.isNullOrEmpty() } == true
            }.getOrDefault(false),
            quietUpdate = ((notif?.flags ?: 0) and Notification.FLAG_ONLY_ALERT_ONCE) != 0,
        )
        val receivedLines = if (nameOnly) chatLines.map { it.copy(fromSelf = false) } else chatLines

        val notifText = NotificationText(
            packageName = pkg,
            appLabel = appLabel,
            title = title,
            bigTitle = bigTitle,
            conversationTitle = conversationTitle,
            isGroup = isGroupFlag,
            text = text,
            bigText = bigText,
            lines = lines,
            infoText = infoText,
            ticker = ticker,
            subText = subText,
            summaryText = summaryText,
            shortCriticalText = shortCriticalText,
            chat = receivedLines,
            hasPicture = hasPicture,
            counter = if (pkg == XIAOMI_SMS) readSmsCounter(context, text) else null,
        )

        val personIcon = runCatching { lastSenderPerson?.icon }.getOrNull()
        @Suppress("DEPRECATION")
        val largeIcon = runCatching { notif?.getLargeIcon() }.getOrNull()
            ?: readIconExtra(extras, Notification.EXTRA_LARGE_ICON)
        val largeIconBig = readIconExtra(extras, Notification.EXTRA_LARGE_ICON_BIG)

        val avatar = if (MessageText.isGroupChat(notifText)) {
            largeIcon ?: largeIconBig ?: personIcon
        } else {
            personIcon ?: largeIcon ?: largeIconBig
        }

        return ReadNotification(text = notifText, avatar = avatar)
    }

    /** Xiaomi's Messages app writes "4 messages | See you". Its own words tell the counter from a text with a number. */
    private fun readSmsCounter(context: Context, text: String?): String? {
        val count = MessageText.leadingCount(text) ?: return null
        return runCatching {
            val resources = context.packageManager.getResourcesForApplication(XIAOMI_SMS)
            val id = resources.getIdentifier("notification_multiple", "plurals", XIAOMI_SMS)
            if (id == 0) null else resources.getQuantityString(id, count, count)
        }.getOrNull()
    }

    private fun hasIdentity(person: Person?): Boolean =
        !runCatching { person?.key }.getOrNull().isNullOrBlank() ||
            !runCatching { person?.uri }.getOrNull().isNullOrBlank()

    /**
     * True for a chat whose lines all carry the name of the user of the phone and nothing else that says who
     * wrote them. After a reply of ours the app updates quietly, keeps the reply in its
     * history or still offers to reply.
     */
    internal fun isNameOnlySelfChat(
        senderNames: List<String?>,
        allFromSelf: Boolean,
        hasIdentity: Boolean,
        answered: Boolean,
        canReply: Boolean,
        quietUpdate: Boolean,
    ): Boolean = allFromSelf && !hasIdentity && !answered && !canReply && !quietUpdate &&
        senderNames.isNotEmpty() && senderNames.none { MessageText.clean(it).isEmpty() }

    private fun isFromSelf(
        senderPerson: Person?,
        senderName: String?,
        selfPerson: Person?,
        selfDisplayName: String?,
    ): Boolean = isSenderSelf(
        senderKey = runCatching { senderPerson?.key }.getOrNull(),
        senderUri = runCatching { senderPerson?.uri }.getOrNull(),
        senderName = senderName,
        selfKey = runCatching { selfPerson?.key }.getOrNull(),
        selfUri = runCatching { selfPerson?.uri }.getOrNull(),
        selfName = runCatching { selfPerson?.name?.toString() }.getOrNull(),
        selfDisplayName = selfDisplayName,
    )

    internal fun isSenderSelf(
        senderKey: String?,
        senderUri: String?,
        senderName: String?,
        selfKey: String?,
        selfUri: String?,
        selfName: String?,
        selfDisplayName: String?,
    ): Boolean {
        val cleanSender = MessageText.clean(senderName)
        if (cleanSender.isEmpty()) return true

        val normSenderKey = senderKey?.takeIf { it.isNotBlank() }
        val normSelfKey = selfKey?.takeIf { it.isNotBlank() }
        if (normSenderKey != null || normSelfKey != null) {
            return normSenderKey != null && normSenderKey == normSelfKey
        }

        val normSenderUri = senderUri?.takeIf { it.isNotBlank() }
        val normSelfUri = selfUri?.takeIf { it.isNotBlank() }
        if (normSenderUri != null || normSelfUri != null) {
            return normSenderUri != null && normSenderUri == normSelfUri
        }

        val cleanSelfDisplay = MessageText.clean(selfDisplayName)
        if (cleanSelfDisplay.isNotEmpty() && cleanSender == cleanSelfDisplay) return true
        val cleanSelfPersonName = MessageText.clean(selfName)
        if (cleanSelfPersonName.isNotEmpty() && cleanSender == cleanSelfPersonName) return true
        return false
    }

    private fun readCharSeq(extras: Bundle, key: String): String? =
        runCatching { extras.getCharSequence(key)?.toString() }.getOrNull()

    private fun readIconExtra(extras: Bundle, key: String): Icon? {
        runCatching { extras.getParcelable(key, Icon::class.java) }.getOrNull()?.let { return it }
        return runCatching {
            extras.getParcelable(key, Bitmap::class.java)?.let { Icon.createWithBitmap(it) }
        }.getOrNull()
    }

    private fun resolveAppLabel(context: Context, pkg: String): String? {
        if (pkg.isEmpty()) return null
        synchronized(appLabelCache) {
            appLabelCache[pkg]?.let { return it }
        }
        val label = runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        synchronized(appLabelCache) {
            appLabelCache[pkg] = label
        }
        return label
    }
}

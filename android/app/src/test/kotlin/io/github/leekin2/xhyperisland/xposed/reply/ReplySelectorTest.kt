package io.github.leekin2.xhyperisland.xposed.reply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ReplySelectorTest {

    @Test
    fun prefersSemanticReplyOverEarlierFreeFormAction() {
        val visible = listOf(
            ActionSpec(
                index = 0,
                semanticAction = ActionSpec.SEMANTIC_ACTION_NONE,
                title = "Quick note",
                remoteInputs = listOf(RemoteInputSpec(resultKey = "k0", allowFreeFormInput = true)),
            ),
            ActionSpec(
                index = 1,
                semanticAction = ActionSpec.SEMANTIC_ACTION_REPLY,
                title = "Reply",
                remoteInputs = listOf(RemoteInputSpec(resultKey = "k1", allowFreeFormInput = true)),
            ),
        )
        val picked = ReplySelector.selectReply(visible)
        assertNotNull(picked)
        assertFalse(picked!!.fromWearable)
        assertEquals(1, picked.actionIndex)
        assertEquals(0, picked.remoteInputIndex)
    }

    @Test
    fun fallsBackToFirstFreeFormWhenNoSemanticReply() {
        val visible = listOf(
            ActionSpec(index = 0, title = "Mark read"),
            ActionSpec(
                index = 1,
                title = "Answer",
                remoteInputs = listOf(
                    RemoteInputSpec(resultKey = "choices_only", allowFreeFormInput = false),
                    RemoteInputSpec(resultKey = "free_text", allowFreeFormInput = true),
                ),
            ),
        )
        val picked = ReplySelector.selectReply(visible)
        assertEquals(SelectedReply(fromWearable = false, actionIndex = 1, remoteInputIndex = 1), picked)
    }

    @Test
    fun ignoresContextualChoicesOnlyAndMissingIntentActions() {
        val visible = listOf(
            ActionSpec(
                index = 0,
                semanticAction = ActionSpec.SEMANTIC_ACTION_REPLY,
                isContextual = true,
                remoteInputs = listOf(RemoteInputSpec(resultKey = "ctx", allowFreeFormInput = true)),
            ),
            ActionSpec(
                index = 1,
                semanticAction = ActionSpec.SEMANTIC_ACTION_REPLY,
                remoteInputs = listOf(RemoteInputSpec(resultKey = "choices", allowFreeFormInput = false)),
            ),
            ActionSpec(
                index = 2,
                semanticAction = ActionSpec.SEMANTIC_ACTION_REPLY,
                hasIntent = false,
                remoteInputs = listOf(RemoteInputSpec(resultKey = "no_intent", allowFreeFormInput = true)),
            ),
            ActionSpec(
                index = 3,
                semanticAction = ActionSpec.SEMANTIC_ACTION_REPLY,
                remoteInputs = listOf(RemoteInputSpec(resultKey = "", allowFreeFormInput = true)),
            ),
        )
        assertNull(ReplySelector.selectReply(visible))
    }

    @Test
    fun fallsBackToWearableExtenderActionsWhenVisibleHasNoReply() {
        val visible = listOf(
            ActionSpec(index = 0, title = "Mark read"),
        )
        val wearable = listOf(
            ActionSpec(
                index = 0,
                semanticAction = ActionSpec.SEMANTIC_ACTION_REPLY,
                title = "Reply",
                remoteInputs = listOf(RemoteInputSpec(resultKey = "wear_reply", allowFreeFormInput = true)),
            ),
        )
        val picked = ReplySelector.selectReply(visible, wearable)
        assertEquals(SelectedReply(fromWearable = true, actionIndex = 0, remoteInputIndex = 0), picked)
    }

    @Test
    fun chatNotificationRecognitionExcludesMailNewsAndShopping() {
        assertTrue(ReplySelector.isChatNotification("com.example.chat", "msg", false))
        assertTrue(ReplySelector.isChatNotification("com.whatsapp", null, true))
        assertTrue(ReplySelector.isChatNotification("com.tencent.mm", null, false))
        assertTrue(ReplySelector.isChatNotification("com.tencent.mobileqq", "social", false))

        assertFalse(ReplySelector.isChatNotification("com.google.android.gm", "email", false))
        assertFalse(ReplySelector.isChatNotification("com.example.news", "recommendation", false))
        assertFalse(ReplySelector.isChatNotification("com.example.shop", "promo", false))
    }

    @Test
    fun actionModeFollowsPriorityRules() {
        // Feature off -> always NORMAL.
        assertEquals(
            IslandActionMode.NORMAL,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = false,
                detectedCode = false,
                isLive = false,
                isGroupSummary = false,
                hasReply = true,
                isChat = true,
                supportsSmallWindow = true,
            ),
        )
        // OTP code wins over Reply.
        assertEquals(
            IslandActionMode.NORMAL,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = true,
                detectedCode = true,
                isLive = false,
                isGroupSummary = false,
                hasReply = true,
                isChat = true,
                supportsSmallWindow = true,
            ),
        )
        // LIVE notifications are never modified.
        assertEquals(
            IslandActionMode.NORMAL,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = true,
                detectedCode = false,
                isLive = true,
                isGroupSummary = false,
                hasReply = true,
                isChat = true,
                supportsSmallWindow = true,
            ),
        )
        // Reply takes precedence over small window.
        assertEquals(
            IslandActionMode.REPLY,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = true,
                detectedCode = false,
                isLive = false,
                isGroupSummary = false,
                hasReply = true,
                isChat = true,
                supportsSmallWindow = true,
            ),
        )
        // Chat without reply + small window supported -> SMALL_WINDOW.
        assertEquals(
            IslandActionMode.SMALL_WINDOW,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = true,
                detectedCode = false,
                isLive = false,
                isGroupSummary = false,
                hasReply = false,
                isChat = true,
                supportsSmallWindow = true,
            ),
        )
        // Non-chat without reply (e.g. Gmail) -> NORMAL.
        assertEquals(
            IslandActionMode.NORMAL,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = true,
                detectedCode = false,
                isLive = false,
                isGroupSummary = false,
                hasReply = false,
                isChat = false,
                supportsSmallWindow = true,
            ),
        )
        // Small window unsupported -> NORMAL.
        assertEquals(
            IslandActionMode.NORMAL,
            ReplySelector.decideActionMode(
                replyFeatureEnabled = true,
                detectedCode = false,
                isLive = false,
                isGroupSummary = false,
                hasReply = false,
                isChat = true,
                supportsSmallWindow = false,
            ),
        )
    }

    @Test
    fun avatarInitialPreservesEmojiAndUsesLocaleUppercase() {
        assertEquals("İ", ReplyBox.avatarInitial("istanbul", Locale.forLanguageTag("tr-TR")))
        assertEquals("🔥", ReplyBox.avatarInitial("🔥Aile", Locale.forLanguageTag("tr-TR")))
        assertEquals("?", ReplyBox.avatarInitial("   ", Locale.US))
    }
}

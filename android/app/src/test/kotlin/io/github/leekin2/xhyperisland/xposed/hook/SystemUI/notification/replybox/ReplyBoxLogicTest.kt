// Based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReplyBoxLogicTest {

    // --- Fake System UI object graph for SentReplyRecoveryHook ---

    private class FakeHistoryItem(private val value: CharSequence) {
        fun getText(): CharSequence = value
    }

    private class FakeNotificationEntry(
        @JvmField val key: String,
        @JvmField var remoteInputs: MutableList<Any>? = mutableListOf(),
        @JvmField var mSbn: Any = Any(),
    )

    private class FakeRebuilder {
        val rebuildCalls = mutableListOf<String>()

        fun rebuildWithRemoteInputInserted(
            entry: Any,
            text: CharSequence?,
            showSpinner: Boolean,
            mime: String?,
            uri: Any?,
        ): Any {
            val s = text?.toString().orEmpty()
            rebuildCalls += "$s|spinner=$showSpinner|mime=$mime|uri=$uri"
            val fake = entry as FakeNotificationEntry
            if (fake.remoteInputs == null) fake.remoteInputs = mutableListOf()
            fake.remoteInputs!!.add(0, FakeHistoryItem(s))
            return "rebuilt:$s"
        }
    }

    private class FakeNotifUpdater {
        val updates = mutableListOf<Pair<Any, String>>()

        fun onInternalNotificationUpdate(sbn: Any, reason: String) {
            updates += sbn to reason
        }
    }

    private class FakeCoordinator(
        @JvmField val mRebuilder: FakeRebuilder = FakeRebuilder(),
        @JvmField val mNotifUpdater: FakeNotifUpdater = FakeNotifUpdater(),
    )

    private class FakeRemoteInputManager(
        @JvmField val mRemoteInputListener: FakeCoordinator,
    )

    // Intentionally NOT named $2 to prove type-based field resolution does not depend on synthetic names.
    private class UnrelatedCallback
    private class RenamedManagerCallback(@JvmField val enclosingManager: FakeRemoteInputManager)

    private class FakeRemoteInputController(
        @JvmField val mCallbacks: ArrayList<Any>,
        @JvmField val mSpinning: MutableMap<String, Any> = mutableMapOf(),
    )

    private data class Harness(
        val entry: FakeNotificationEntry,
        val rebuilder: FakeRebuilder,
        val updater: FakeNotifUpdater,
        val coordinator: FakeCoordinator,
        val controller: FakeRemoteInputController,
        val key: String = "0|org.telegram.messenger|1|null|10001",
        val token: Any = Any(),
        val answered: Any = entry.mSbn,
    ) {
        fun runRecovery(
            enabled: Boolean = true,
            sentText: String = "Merhaba",
            historyCountAtSend: Int = 0,
            withHistoryField: Boolean = true,
        ): Boolean = SentReplyRecoveryHook.attemptRecovery(
            enabled = enabled,
            liveEntry = entry,
            liveController = controller,
            key = key,
            token = token,
            sentText = sentText,
            mime = null,
            uri = null,
            historyCountAtSend = historyCountAtSend,
            answered = answered,
            spinningField = FakeRemoteInputController::class.java.getDeclaredField("mSpinning").apply { isAccessible = true },
            historyListField = if (withHistoryField) {
                FakeNotificationEntry::class.java.getDeclaredField("remoteInputs").apply { isAccessible = true }
            } else {
                null
            },
            sbnField = FakeNotificationEntry::class.java.getDeclaredField("mSbn").apply { isAccessible = true },
            rebuilderField = FakeCoordinator::class.java.getDeclaredField("mRebuilder").apply { isAccessible = true },
            updaterField = FakeCoordinator::class.java.getDeclaredField("mNotifUpdater").apply { isAccessible = true },
            managerClass = FakeRemoteInputManager::class.java,
            coordinatorClass = FakeCoordinator::class.java,
        )
    }

    private fun createHarness(attachLiveCallback: Boolean = true): Harness {
        val rebuilder = FakeRebuilder()
        val updater = FakeNotifUpdater()
        val coordinator = FakeCoordinator(rebuilder, updater)
        val manager = FakeRemoteInputManager(coordinator)
        val callbacks = ArrayList<Any>().apply {
            add(UnrelatedCallback())
            if (attachLiveCallback) add(RenamedManagerCallback(manager))
        }
        val key = "0|org.telegram.messenger|1|null|10001"
        val token = Any()
        val controller = FakeRemoteInputController(
            mCallbacks = callbacks,
            mSpinning = mutableMapOf(key to token),
        )
        return Harness(
            entry = FakeNotificationEntry(key),
            rebuilder = rebuilder,
            updater = updater,
            coordinator = coordinator,
            controller = controller,
            key = key,
            token = token,
        )
    }

    @Before
    fun setUp() {
        SentReplyRecoveryHook.resetForTest(null)
    }

    @Test
    fun insertsOnceWhenNobodyUpdatedNotification() {
        val h = createHarness()

        val first = h.runRecovery(enabled = true, sentText = "Yoldayım", historyCountAtSend = 0)
        assertTrue(first)
        assertEquals(1, h.rebuilder.rebuildCalls.size)
        assertEquals(1, h.updater.updates.size)
        assertEquals("rebuilt:Yoldayım", h.updater.updates[0].first)

        // Even if called a second time while spinner was not yet cleared, the history shield blocks duplication.
        val second = h.runRecovery(enabled = true, sentText = "Yoldayım", historyCountAtSend = 0)
        assertFalse(second)
        assertEquals(1, h.rebuilder.rebuildCalls.size)
        assertEquals(1, h.updater.updates.size)
    }

    @Test
    fun skipsWhenXAppsAlreadyInsertedBeforeOurTimer() {
        val h = createHarness()
        // XApps runs at 1500 ms: inserts into entry.remoteInputs and System UI resets mSpinning.
        h.entry.remoteInputs!!.add(0, FakeHistoryItem("Tamam"))
        h.controller.mSpinning.remove(h.key)

        val inserted = h.runRecovery(enabled = true, sentText = "Tamam", historyCountAtSend = 0)
        assertFalse(inserted)
        assertTrue(h.rebuilder.rebuildCalls.isEmpty())
        assertTrue(h.updater.updates.isEmpty())
    }

    @Test
    fun skipsWhenXAppsInsertedAndSpinnerHasNotClearedYet() {
        val h = createHarness()
        // Race case: XApps rebuilt entry.remoteInputs at 1500 ms, reset() hasn't cleared mSpinning yet.
        h.entry.remoteInputs!!.add(0, FakeHistoryItem("Tamam"))

        val inserted = h.runRecovery(enabled = true, sentText = "Tamam", historyCountAtSend = 0)
        assertFalse(inserted)
        assertTrue(h.rebuilder.rebuildCalls.isEmpty())
        assertTrue(h.updater.updates.isEmpty())
    }

    @Test
    fun skipsWhenAppRepostedNotificationAndClearedSpinner() {
        val h = createHarness()
        // App (e.g. WhatsApp) updated notification: System UI cleared mSpinning[key].
        h.controller.mSpinning.remove(h.key)

        val inserted = h.runRecovery(enabled = true, sentText = "Geldim", historyCountAtSend = 0)
        assertFalse(inserted)
        assertTrue(h.rebuilder.rebuildCalls.isEmpty())
        assertTrue(h.updater.updates.isEmpty())
    }

    @Test
    fun skipsWhenTheNotificationHoldsAnotherChatByNow() {
        val h = createHarness()
        // The new chat was posted into the same notification, its view has not cleared the spinner yet.
        h.entry.mSbn = Any()

        assertFalse(h.runRecovery(enabled = true, sentText = "Geliyorum", historyCountAtSend = 0))
        assertTrue(h.rebuilder.rebuildCalls.isEmpty())
        assertTrue(h.updater.updates.isEmpty())
    }

    @Test
    fun skipsWhenSettingWasDisabledBeforeTimerFired() {
        val h = createHarness()

        val inserted = h.runRecovery(enabled = false, sentText = "Selam", historyCountAtSend = 0)
        assertFalse(inserted)
        assertTrue(h.rebuilder.rebuildCalls.isEmpty())
        assertTrue(h.updater.updates.isEmpty())
    }

    @Test
    fun skipsWhenHistoryShieldCannotBeVerified() {
        val h = createHarness()

        // Uncertain state (missing remoteInputs field) must NEVER insert to avoid duplicate replies.
        val inserted = h.runRecovery(enabled = true, sentText = "Test", historyCountAtSend = 0, withHistoryField = false)
        assertFalse(inserted)
        assertTrue(h.rebuilder.rebuildCalls.isEmpty())
    }

    @Test
    fun resolvesCoordinatorFromLiveCallbacksByTypeAndFallsBackToAttachCache() {
        val live = createHarness(attachLiveCallback = true)
        val resolved = ReplyBoxTags.resolveCoordinatorFromController(
            live.controller,
            FakeRemoteInputManager::class.java,
            FakeCoordinator::class.java,
        )
        assertSame(live.coordinator, resolved)

        val noCallback = createHarness(attachLiveCallback = false)
        assertNull(
            ReplyBoxTags.resolveCoordinatorFromController(
                noCallback.controller,
                FakeRemoteInputManager::class.java,
                FakeCoordinator::class.java,
            ),
        )
        // With attach fallback populated, recovery still succeeds when mCallbacks lookup misses.
        SentReplyRecoveryHook.resetForTest(noCallback.coordinator)
        assertTrue(noCallback.runRecovery(enabled = true, sentText = "Yedek", historyCountAtSend = 0))
        assertEquals(1, noCallback.updater.updates.size)
    }

    @Test
    fun pureLayoutAndStatusHelpersWork() {
        assertEquals((100L shl 32) or 48L, ReplyBoxTags.sizeKey(100, 48))

        val (wideH, wideGap) = ReplyBoxTags.chooseChipStep(
            textWidthPx = 60f,
            buttonCount = 2,
            availablePx = 400,
            density = 1f,
        )
        assertEquals(14, wideH)
        assertEquals(10, wideGap)

        val (tightH, tightGap) = ReplyBoxTags.chooseChipStep(
            textWidthPx = 300f,
            buttonCount = 3,
            availablePx = 340,
            density = 1f,
        )
        assertEquals(4, tightH)
        assertEquals(4, tightGap)

        assertEquals(
            "loaded=false enabled=false missing=none",
            ReplyBoxTags.formatStatusSummary(loaded = false, enabled = false, missingParts = emptyList()),
        )
        assertEquals(
            "loaded=true enabled=true missing=count_pill,injector",
            ReplyBoxTags.formatStatusSummary(
                loaded = true,
                enabled = true,
                missingParts = listOf("injector", "count_pill"),
            ),
        )
    }

    private open class FakeRemoteInputHost

    private class FakeOtherListener(
        @JvmField val `this$0`: FakeRemoteInputHost,
    ) {
        fun onAnimationEnd(animator: Any?) {}
    }

    private class FakeFadeOutListener(
        @JvmField val `this$0`: FakeRemoteInputHost,
        @JvmField val `val$fadeOutView`: Any,
    ) {
        fun onAnimationEnd(animator: Any?) {}
    }

    @Test
    fun findsA15FadeOutListenerByFieldInsteadOfSyntheticClassNumber() {
        val target = ReplyBoxTags.findFadeOutListener(
            FakeRemoteInputHost::class.java,
            listOf(FakeOtherListener::class.java, FakeFadeOutListener::class.java),
        )
        assertEquals(FakeFadeOutListener::class.java, target?.listenerClass)
        assertEquals(listOf("onAnimationEnd"), target?.onAnimationEndMethods?.map { it.name })
        val host = FakeRemoteInputHost()
        val listener = FakeFadeOutListener(host, Any())
        assertSame(host, target?.ownerField?.get(listener))

        assertNull(
            ReplyBoxTags.findFadeOutListener(
                FakeRemoteInputHost::class.java,
                listOf(FakeOtherListener::class.java),
            ),
        )
    }
}

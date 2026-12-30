package io.github.leekin2.xhyperisland.xposed.reply

import android.app.Dialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.LayerDrawable
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import java.util.Locale
import java.util.function.Consumer

/**
 * Floating dark island-style reply card built entirely in code (no System UI layout inflation).
 *
 * Uses window type [WINDOW_TYPE_SYSTEM_UI_DIALOG] (2017) inside System UI so it stays above the
 * IME and below the island, and the normal dialog window type when tested inside the app.
 */
class ReplyBox(
    context: Context,
    private val useSystemWindowType: Boolean,
    initialContent: Content,
    private val callbacks: Callbacks,
) : Dialog(context, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar) {

    data class Content(
        val chat: Long,
        val chatTitle: String,
        val sender: String,
        val lastMessage: String,
        val isGroup: Boolean,
        val replyHint: String?,
        val avatar: Icon?,
        val draft: String,
        val quickReplies: List<String> = emptyList(),
        val recentLines: List<String> = emptyList(),
        val glassStyle: ReplyGlassStyle = ReplyGlassStyle.solidBlack(),
    )

    interface Callbacks {
        fun onSend(chat: Long, text: String, preserveDraft: Boolean = false): ReplySender.Result
        fun onOpenChat(chat: Long)
        fun onDraftChanged(chat: Long, draft: String)
        fun onClosed(chat: Long)
    }

    private val resContext: Context =
        if (context.packageName == MODULE_PKG) context else context.moduleContext()
    private val mainHandler = SafeHandler(TAG)
    private val quickReplyGuard = QuickReplyTapGuard()

    private var currentContent: Content = initialContent
    private var suppressWatcher = false
    private var sentSuccessfully = false
    private var sentFromQuickReply = false
    private var shownAtUptimeMs = 0L
    private var dismissReceiverRegistered = false
    private var configCallbackRegistered = false
    private var blurListenerRegistered = false
    private var blurEnabledListener: Consumer<Boolean>? = null
    private var activeStyle: ReplyGlassStyle = initialContent.glassStyle

    private lateinit var rootCard: LinearLayout
    private lateinit var rootCardBackground: GradientDrawable
    private var cardBlurDrawable: Drawable? = null
    private lateinit var headerRow: LinearLayout
    private lateinit var avatarView: ImageView
    private lateinit var titleView: TextView
    private lateinit var messageView: TextView
    private lateinit var messageListContainer: LinearLayout
    private lateinit var errorRow: LinearLayout
    private lateinit var errorLabelView: TextView
    private lateinit var openChatButton: TextView
    private lateinit var quickReplyScroll: HorizontalScrollView
    private lateinit var quickReplyRow: LinearLayout
    private val quickReplyButtons = mutableListOf<TextView>()
    private var boundQuickRepliesChat: Long? = null
    private var boundQuickReplies: List<String> = emptyList()
    private var boundQuickRepliesRtl: Boolean? = null
    private var boundQuickRepliesStyleMode: ReplyGlassStyle.Mode? = null
    private lateinit var inputRow: LinearLayout
    private lateinit var inputView: EditText
    private lateinit var inputBackground: GradientDrawable
    private lateinit var sendButton: ImageButton
    private lateinit var sendBgActiveDrawable: GradientDrawable
    private lateinit var sendBgDisabledDrawable: GradientDrawable
    private lateinit var sendBgActive: Drawable
    private lateinit var sendBgDisabled: Drawable

    private val systemDismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            safely(TAG) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> dismissSafely()
                    ACTION_CLOSE_SYSTEM_DIALOGS -> {
                        if (SystemClock.uptimeMillis() - shownAtUptimeMs < CLOSE_DIALOGS_GRACE_MS) {
                            return@safely
                        }
                        dismissSafely()
                    }
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                        if (isShowing) {
                            refreshSurfaceForEnvironment()
                        }
                    }
                }
            }
        }
    }

    private val componentCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            safely(TAG) {
                mainHandler.post {
                    safely(TAG) {
                        if (isShowing) {
                            applyAdaptiveLayout()
                            applyWindowLayout()
                        }
                    }
                }
            }
        }

        override fun onLowMemory() {
            safely(TAG) {}
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Do not swallow setup errors here: let show() throw so ReplyAction can dismiss and open the chat.
        window?.requestFeature(Window.FEATURE_NO_TITLE)
        setCancelable(true)
        setCanceledOnTouchOutside(true)

        buildUi()
        setContentView(rootCard)
        bindContent(currentContent, replaceInput = true)
        applyAdaptiveLayout()
        configureWindow()
        applySurfaceStyle(currentContent.glassStyle)
        applyWindowLayout()

        setOnShowListener {
            safely(TAG) {
                if (!isShowing || sentSuccessfully) return@safely
                shownAtUptimeMs = SystemClock.uptimeMillis()
                quickReplyGuard.onBoxShown(currentContent.chat, shownAtUptimeMs)
                applyQuickRepliesLocked(false)
                focusAndShowIme()
            }
        }
        setOnDismissListener {
            safely(TAG) {
                releaseCardBlur()
                unregisterLifecycleObservers()
                if (!sentSuccessfully || sentFromQuickReply) {
                    val currentDraft = inputView.text?.toString().orEmpty()
                    callbacks.onDraftChanged(currentContent.chat, currentDraft)
                }
                quickReplyGuard.reset()
                callbacks.onClosed(currentContent.chat)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        safely(TAG) {
            shownAtUptimeMs = SystemClock.uptimeMillis()
            if (!sentSuccessfully) {
                quickReplyGuard.onBoxShown(currentContent.chat, shownAtUptimeMs)
                applyQuickRepliesLocked(false)
            }
            registerLifecycleObservers()
            applyAdaptiveLayout()
            applySurfaceStyle(currentContent.glassStyle)
            applyWindowLayout()
        }
    }

    override fun onStop() {
        safely(TAG) {
            quickReplyGuard.lock()
            applyQuickRepliesLocked(true)
            releaseCardBlur()
            unregisterLifecycleObservers()
        }
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        safely(TAG) {
            if (hasFocus && isKeyguardLocked()) {
                dismissSafely()
                return@safely
            }
            if (hasFocus) {
                showImeNow()
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return safelyOr(TAG, false) {
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                dismissSafely()
                return@safelyOr true
            }
            super.onTouchEvent(event)
        }
    }

    /**
     * Updates the card either in-place for a new message in the same chat (preserving user input)
     * or switches the box to a different chat (saving the previous draft and loading the new one).
     */
    fun updateContent(newContent: Content) {
        safely(TAG) {
            val sameChat = newContent.chat == currentContent.chat
            if (!sameChat) {
                val previousDraft = inputView.text?.toString().orEmpty()
                callbacks.onDraftChanged(currentContent.chat, previousDraft)
                sentSuccessfully = false
                sentFromQuickReply = false
            }
            quickReplyGuard.onChatUpdated(newContent.chat, SystemClock.uptimeMillis())
            currentContent = newContent
            if (!::rootCard.isInitialized) return@safely
            bindContent(newContent, replaceInput = !sameChat)
            applyAdaptiveLayout()
            applySurfaceStyle(newContent.glassStyle)
            if (!sameChat) {
                hideError()
                focusAndShowIme()
            }
        }
    }

    fun currentChat(): Long = currentContent.chat

    fun dismissSafely() {
        safely(TAG) {
            quickReplyGuard.lock()
            applyQuickRepliesLocked(true)
            hideIme()
            if (isShowing) dismiss()
        }
    }

    private fun buildUi() {
        val ctx = context
        val isRtl = resContext.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val dir = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        rootCardBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(CARD_CORNER_DP).toFloat()
            setColor(COLOR_CARD_BG)
            setStroke(dp(1), COLOR_CARD_STROKE)
        }
        rootCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = dir
            background = rootCardBackground
            // The rounded shape stays the outline when a blur layer is put under it.
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    safely(TAG) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(CARD_CORNER_DP).toFloat())
                        // The window ends at the card, so a shadow would show as a cut-off square.
                        outline.alpha = 0f
                    }
                }
            }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = safely(TAG) { applySurfaceStyle(activeStyle) }
                // The blur belongs to the window the card was attached to.
                override fun onViewDetachedFromWindow(v: View) = safely(TAG) { releaseCardBlur() }
            })
            elevation = dp(12).toFloat()
            clipToOutline = true
            isClickable = true
            isFocusable = false
        }

        headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = dir
        }

        val avatarSize = dp(AVATAR_SIZE_DP)
        avatarView = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize).apply {
                gravity = Gravity.TOP
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    safely(TAG) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_AVATAR_BG)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val textColumn = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = dir
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10)
            }
        }

        titleView = TextView(ctx).apply {
            setTextColor(COLOR_TITLE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            includeFontPadding = false
        }

        messageView = TextView(ctx).apply {
            setTextColor(COLOR_MESSAGE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(2)
            }
        }

        messageListContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = dir
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(3)
            }
        }

        textColumn.addView(titleView)
        textColumn.addView(messageView)
        textColumn.addView(messageListContainer)
        headerRow.addView(avatarView)
        headerRow.addView(textColumn)

        errorRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = dir
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
        }

        errorLabelView = TextView(ctx).apply {
            text = str(R.string.island_reply_send_failed, "Could not send")
            setTextColor(COLOR_ERROR)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        openChatButton = TextView(ctx).apply {
            text = str(R.string.island_reply_open_chat, "Copy text and open chat")
            contentDescription = text
            setTextColor(COLOR_OPEN_CHAT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f)
            minHeight = dp(MIN_TOUCH_DP)
            minWidth = dp(MIN_TOUCH_DP)
            setPaddingRelative(dp(12), dp(8), dp(12), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                safely(TAG) {
                    val chat = currentContent.chat
                    copyUnsentText()
                    dismissSafely()
                    callbacks.onOpenChat(chat)
                }
            }
        }

        errorRow.addView(errorLabelView)
        errorRow.addView(openChatButton)

        quickReplyScroll = HorizontalScrollView(ctx).apply {
            layoutDirection = dir
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(QUICK_REPLY_FADING_EDGE_DP))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isFillViewport = false
            clipToPadding = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
            }
        }

        quickReplyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = dir
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START,
            )
        }
        quickReplyScroll.addView(quickReplyRow)

        inputRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutDirection = dir
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }

        val inputTouchWrapper = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            minimumHeight = dp(MIN_TOUCH_DP)
            setPaddingRelative(0, dp(CONTROL_INSET_DP), 0, dp(CONTROL_INSET_DP))
            isClickable = true
            isFocusable = false
            setOnClickListener {
                safely(TAG) {
                    focusAndShowIme()
                }
            }
        }

        val replyInputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT

        inputBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(CONTROL_VISUAL_DP / 2).toFloat()
            setColor(COLOR_INPUT_BG)
            setStroke(dp(1), COLOR_INPUT_STROKE)
        }
        inputView = EditText(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL,
            )
            minHeight = dp(CONTROL_VISUAL_DP)
            setPaddingRelative(dp(16), dp(8), dp(16), dp(8))
            background = inputBackground
            setTextColor(COLOR_INPUT_TEXT)
            setHintTextColor(COLOR_INPUT_HINT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            // Keep MULTI_LINE off on inputType so keyboards show the Send action key instead of Enter,
            // while setHorizontallyScrolling(false) + maxLines lets the field grow up to 4 lines.
            inputType = replyInputType
            setRawInputType(replyInputType)
            setHorizontallyScrolling(false)
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND or
                EditorInfo.IME_FLAG_NO_FULLSCREEN or
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isFocusable = true
            isFocusableInTouchMode = true

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    safely(TAG) {
                        val value = s?.toString().orEmpty()
                        updateSendButtonState(value)
                        if (!suppressWatcher) {
                            hideError()
                            callbacks.onDraftChanged(currentContent.chat, value)
                        }
                    }
                }
            })

            setOnEditorActionListener { _, actionId, event ->
                safelyOr(TAG, false) {
                    val isSendKey = actionId == EditorInfo.IME_ACTION_SEND ||
                        (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                    if (isSendKey) {
                        triggerSend()
                        true
                    } else {
                        false
                    }
                }
            }
        }
        inputTouchWrapper.addView(inputView)

        val circleInset = dp(CONTROL_INSET_DP)
        sendBgActiveDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(COLOR_SEND_ACTIVE)
        }
        sendBgDisabledDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(COLOR_SEND_DISABLED)
        }
        sendBgActive = InsetDrawable(sendBgActiveDrawable, circleInset)
        sendBgDisabled = InsetDrawable(sendBgDisabledDrawable, circleInset)

        val sendSize = dp(MIN_TOUCH_DP)
        sendButton = ImageButton(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(sendSize, sendSize).apply {
                marginStart = dp(4)
            }
            background = sendBgDisabled
            setImageDrawable(SendArrowDrawable(isRtl, dp(SEND_ARROW_DP).toFloat()))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = str(R.string.island_reply_send, "Send")
            isEnabled = false
            setOnClickListener {
                safely(TAG) {
                    triggerSend()
                }
            }
        }

        inputRow.addView(inputTouchWrapper)
        inputRow.addView(sendButton)

        rootCard.addView(headerRow)
        rootCard.addView(errorRow)
        rootCard.addView(quickReplyScroll)
        rootCard.addView(inputRow)
    }

    private fun bindContent(content: Content, replaceInput: Boolean) {
        titleView.text = content.chatTitle
        bindMessages(content)

        if (content.avatar != null) {
            val loaded = runCatching { content.avatar.loadDrawable(context) }.getOrNull()
            if (loaded != null) {
                avatarView.setImageDrawable(loaded)
            } else {
                avatarView.setImageDrawable(FallbackAvatarDrawable(content.chatTitle))
            }
        } else {
            avatarView.setImageDrawable(FallbackAvatarDrawable(content.chatTitle))
        }

        val hint = content.replyHint?.takeIf { it.isNotBlank() }
            ?: str(R.string.island_reply_hint, "Reply")
        inputView.hint = hint

        bindQuickReplies(content.chat, content.quickReplies)

        if (replaceInput) {
            suppressWatcher = true
            inputView.setText(content.draft)
            inputView.setSelection(content.draft.length)
            suppressWatcher = false
            updateSendButtonState(content.draft)
        }
    }

    private fun bindQuickReplies(chat: Long, replies: List<String>) {
        val clean = QuickReplies.sanitizeList(replies)
        val isRtl = resContext.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        if (clean.isEmpty()) {
            boundQuickRepliesChat = chat
            boundQuickReplies = emptyList()
            boundQuickRepliesRtl = null
            quickReplyRow.removeAllViews()
            quickReplyButtons.clear()
            quickReplyScroll.visibility = View.GONE
            return
        }
        if (!QuickReplies.shouldRebuildPills(
                previousChat = boundQuickRepliesChat,
                previousItems = boundQuickReplies,
                previousRtl = boundQuickRepliesRtl,
                nextChat = chat,
                nextItems = clean,
                nextRtl = isRtl,
                hasViews = quickReplyButtons.isNotEmpty(),
            ) && boundQuickRepliesStyleMode == activeStyle.mode
        ) {
            applyQuickRepliesLocked(quickReplyGuard.isLocked())
            return
        }

        quickReplyRow.removeAllViews()
        quickReplyButtons.clear()
        boundQuickRepliesChat = chat
        boundQuickReplies = clean
        boundQuickRepliesRtl = isRtl
        boundQuickRepliesStyleMode = activeStyle.mode

        val ctx = context
        val dir = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        quickReplyScroll.layoutDirection = dir
        quickReplyRow.layoutDirection = dir
        quickReplyScroll.visibility = View.VISIBLE

        clean.forEachIndexed { index, replyText ->
            val pill = TextView(ctx).apply {
                text = replyText
                contentDescription = formatQuickReplyCd(replyText)
                setTextColor(COLOR_CHIP_TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                layoutDirection = dir
                textDirection = View.TEXT_DIRECTION_LOCALE
                minHeight = dp(QUICK_REPLY_TOUCH_DP)
                minWidth = dp(QUICK_REPLY_MIN_WIDTH_DP)
                maxWidth = dp(QUICK_REPLY_MAX_WIDTH_DP)
                setPaddingRelative(dp(14), dp(8), dp(14), dp(8))
                background = createQuickReplyBackground()
                isClickable = true
                isFocusable = true
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        safely(TAG) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.className = Button::class.java.name
                        }
                    }
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (index > 0) marginStart = dp(8)
                }
                setOnClickListener {
                    safely(TAG) {
                        triggerQuickReply(chat, replyText)
                    }
                }
            }
            quickReplyButtons += pill
            quickReplyRow.addView(pill)
        }
        applyQuickRepliesLocked(quickReplyGuard.isLocked())
        quickReplyScroll.post {
            safely(TAG) {
                val targetX = QuickReplies.initialScrollX(isRtl, quickReplyRow.width, quickReplyScroll.width)
                quickReplyScroll.scrollTo(targetX, 0)
            }
        }
    }

    private fun createQuickReplyBackground(): Drawable {
        val radius = dp(QUICK_REPLY_CORNER_DP).toFloat()
        val insetV = dp(QUICK_REPLY_INSET_DP)
        fun pill(fill: Int, stroke: Int): Drawable = InsetDrawable(
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(fill)
                setStroke(dp(1), stroke)
            },
            0,
            insetV,
            0,
            insetV,
        )
        return StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                pill(activeStyle.chipDisabledBgArgb, COLOR_CHIP_DISABLED_STROKE),
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                pill(activeStyle.chipPressedBgArgb, activeStyle.chipStrokeArgb),
            )
            addState(
                intArrayOf(),
                pill(activeStyle.chipBgArgb, activeStyle.chipStrokeArgb),
            )
        }
    }

    private fun maxVisibleRecentLines(): Int {
        val cfg = context.resources.configuration
        val isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
        val fontScale = cfg.fontScale.coerceAtLeast(1f)
        val largeFont = fontScale >= 1.45f
        val smallHeight = cfg.screenHeightDp in 1..520
        return when {
            isLandscape || smallHeight -> 2
            largeFont -> 3
            else -> 5
        }
    }

    private fun bindMessages(content: Content) {
        val recent = content.recentLines.filter { it.isNotBlank() }
        if (recent.size >= 2) {
            messageView.visibility = View.GONE
            messageListContainer.visibility = View.VISIBLE
            val limit = maxVisibleRecentLines()
            val visibleLines = if (recent.size > limit) recent.takeLast(limit) else recent
            val isRtl = resContext.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val dir = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            messageListContainer.layoutDirection = dir
            messageListContainer.removeAllViews()
            visibleLines.forEachIndexed { idx, line ->
                val lineView = TextView(context).apply {
                    text = line
                    setTextColor(activeStyle.messageColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 1
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    layoutDirection = dir
                    textDirection = View.TEXT_DIRECTION_LOCALE
                    includeFontPadding = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (idx > 0) topMargin = dp(2)
                    }
                }
                messageListContainer.addView(lineView)
            }
            return
        }

        messageListContainer.visibility = View.GONE
        messageListContainer.removeAllViews()
        val formattedMessage = formatPreviewMessage(content)
        messageView.text = formattedMessage
        messageView.visibility = if (formattedMessage.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun applySurfaceStyle(style: ReplyGlassStyle) {
        activeStyle = style
        if (!::rootCard.isInitialized) return
        rootCardBackground.setColor(style.cardBgArgb)
        rootCardBackground.setStroke(dp(1), style.cardStrokeArgb)
        inputBackground.setColor(style.inputBgArgb)
        inputBackground.setStroke(dp(1), style.inputStrokeArgb)
        titleView.setTextColor(style.titleColor)
        messageView.setTextColor(style.messageColor)
        for (i in 0 until messageListContainer.childCount) {
            (messageListContainer.getChildAt(i) as? TextView)?.setTextColor(style.messageColor)
        }
        inputView.setTextColor(style.inputTextColor)
        inputView.setHintTextColor(style.inputHintColor)
        sendBgActiveDrawable.setColor(style.sendActiveBg)
        sendBgDisabledDrawable.setColor(style.sendDisabledBg)
        updateSendButtonState(inputView.text?.toString().orEmpty())
        if (boundQuickRepliesStyleMode != style.mode && currentContent.quickReplies.isNotEmpty()) {
            bindQuickReplies(currentContent.chat, currentContent.quickReplies)
        }
        applyCardBlur(style)
    }

    /**
     * Blurs exactly the rounded card, not the rectangle of the window. `Window.setBackgroundBlurRadius`
     * has no effect here: it needs a theme with `windowIsTranslucent`, which a dialog does not have.
     * Without a working blur the card turns nearly opaque, or the text behind it would show through.
     */
    private fun applyCardBlur(style: ReplyGlassStyle) {
        if (style.mode != ReplyGlassStyle.Mode.WINDOW_BLUR || style.blurRadiusPx <= 0) {
            releaseCardBlur()
            return
        }
        val blur = cardBlurDrawable ?: createCardBlur()
        if (blur == null) {
            rootCardBackground.setColor(style.withoutBlur().cardBgArgb)
            return
        }
        val ready = runCatching {
            blur.javaClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType)
                .invoke(blur, dp(CARD_CORNER_DP).toFloat())
            blur.javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType)
                .invoke(blur, style.blurRadiusPx)
        }.isSuccess
        if (!ready) {
            if (cardBlurDrawable !== blur) {
                clearBlurDrawable(blur)
            }
            releaseCardBlur()
            rootCardBackground.setColor(style.withoutBlur().cardBgArgb)
            return
        }
        if (cardBlurDrawable !== blur) {
            cardBlurDrawable = blur
            // The blur clears what lies under it, so it has to be the lowest layer.
            rootCard.background = LayerDrawable(arrayOf(blur, rootCardBackground))
        }
    }

    /** Only works while the card is attached; System UI may use this hidden API, the app's own demo may not. */
    private fun createCardBlur(): Drawable? {
        if (Build.VERSION.SDK_INT < 31 || !rootCard.isAttachedToWindow) return null
        return runCatching {
            val viewRoot = View::class.java.getMethod("getViewRootImpl").invoke(rootCard) ?: return null
            viewRoot.javaClass.getMethod("createBackgroundBlurDrawable").invoke(viewRoot) as? Drawable
        }.getOrNull()
    }

    private fun clearBlurDrawable(drawable: Drawable?) {
        drawable ?: return
        runCatching {
            drawable.javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType)
                .invoke(drawable, 0)
        }
        runCatching {
            drawable.setVisible(false, false)
        }
    }

    private fun releaseCardBlur() {
        val old = cardBlurDrawable ?: return
        cardBlurDrawable = null
        clearBlurDrawable(old)
        rootCard.background = rootCardBackground
    }

    private fun refreshSurfaceForEnvironment(crossWindowBlurOverride: Boolean? = null) {
        val snapshot = currentContent.glassStyle.sourceSnapshot
        if (!snapshot.isCustomGlass) return
        val baseEnv = ReplyGlassStyle.readEnvironment(context)
        val env = if (crossWindowBlurOverride != null) {
            baseEnv.copy(crossWindowBlurEnabled = crossWindowBlurOverride)
        } else {
            baseEnv
        }
        applySurfaceStyle(ReplyGlassStyle.resolve(snapshot, env))
    }

    private fun formatQuickReplyCd(replyText: String): String =
        runCatching { resContext.getString(R.string.island_quick_reply_send_cd, replyText) }
            .getOrDefault(replyText)

    private fun applyQuickRepliesLocked(locked: Boolean) {
        val enabled = !locked
        val alpha = if (enabled) 1f else 0.5f
        for (button in quickReplyButtons) {
            button.isEnabled = enabled
            button.alpha = alpha
        }
    }

    private fun triggerQuickReply(pillChat: Long, replyText: String) {
        if (!isShowing || sentSuccessfully) return
        val activeChat = currentContent.chat
        if (pillChat != activeChat) return
        val cleanText = QuickReplies.sanitizeItem(replyText) ?: return
        if (!quickReplyGuard.tryConsumeTap(activeChat, SystemClock.uptimeMillis())) return
        applyQuickRepliesLocked(true)

        if (isKeyguardLocked()) {
            dismissSafely()
            callbacks.onOpenChat(activeChat)
            return
        }

        val hasDraft = inputView.text?.toString().orEmpty().isNotBlank()
        when (callbacks.onSend(activeChat, cleanText, preserveDraft = true)) {
            ReplySender.Result.Sent -> {
                sentSuccessfully = true
                sentFromQuickReply = true
                dismissSafely()
            }
            ReplySender.Result.Canceled,
            is ReplySender.Result.Failed,
            -> {
                if (!hasDraft) {
                    suppressWatcher = true
                    inputView.setText(cleanText)
                    inputView.setSelection(cleanText.length)
                    suppressWatcher = false
                    updateSendButtonState(cleanText)
                }
                showError()
                if (isShowing && quickReplyGuard.rearm(activeChat, SystemClock.uptimeMillis())) {
                    applyQuickRepliesLocked(false)
                }
            }
        }
    }

    private fun formatPreviewMessage(content: Content): String {
        val msg = content.lastMessage.trim()
        if (msg.isEmpty()) return ""
        val sender = content.sender.trim()
        if (!content.isGroup || sender.isEmpty() || sender == content.chatTitle) {
            return msg
        }
        val prefix = "$sender:"
        return if (msg.startsWith(prefix)) msg else "$sender: $msg"
    }

    private fun updateSendButtonState(text: String) {
        val enabled = text.trim().isNotEmpty()
        sendButton.isEnabled = enabled
        sendButton.background = if (enabled) sendBgActive else sendBgDisabled
        sendButton.alpha = if (enabled) 1f else 0.5f
    }

    private fun triggerSend() {
        if (!isShowing || sentSuccessfully) return
        val text = inputView.text?.toString().orEmpty()
        if (text.trim().isEmpty()) return
        if (isKeyguardLocked()) {
            val chat = currentContent.chat
            dismissSafely()
            callbacks.onOpenChat(chat)
            return
        }
        when (callbacks.onSend(currentContent.chat, text, preserveDraft = false)) {
            ReplySender.Result.Sent -> {
                sentSuccessfully = true
                sentFromQuickReply = false
                quickReplyGuard.lock()
                applyQuickRepliesLocked(true)
                dismissSafely()
            }
            ReplySender.Result.Canceled,
            is ReplySender.Result.Failed,
            -> {
                showError()
            }
        }
    }

    /** The chat opens with an empty field; the text that could not be sent is one paste away. */
    private fun copyUnsentText() {
        val text = inputView.text?.toString()?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("HyperXland", text))
        }
    }

    private fun showError() {
        errorRow.visibility = View.VISIBLE
    }

    private fun hideError() {
        if (errorRow.visibility != View.GONE) {
            errorRow.visibility = View.GONE
        }
    }

    private fun configureWindow() {
        val w = window ?: return
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        w.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        w.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
    }

    private fun applyAdaptiveLayout() {
        if (!::rootCard.isInitialized) return
        val cfg = context.resources.configuration
        val isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
        val fontScale = cfg.fontScale.coerceAtLeast(1f)
        val largeFont = fontScale >= 1.45f

        val hPad = dp(if (isLandscape) 12 else 14)
        val vPad = dp(if (isLandscape || largeFont) 8 else 12)
        rootCard.setPaddingRelative(hPad, vPad, hPad, vPad)

        messageView.maxLines = when {
            isLandscape -> 1
            largeFont -> 2
            else -> 3
        }
        if (currentContent.recentLines.size >= 2) {
            bindMessages(currentContent)
        }
        inputView.maxLines = when {
            isLandscape -> 2
            largeFont -> 3
            else -> 4
        }
        val hasQuickReplies = quickReplyScroll.visibility == View.VISIBLE
        (quickReplyScroll.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.topMargin = dp(if (isLandscape || largeFont) 6 else 8)
            quickReplyScroll.layoutParams = lp
        }
        (inputRow.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.topMargin = when {
                hasQuickReplies -> dp(if (isLandscape || largeFont) 4 else 6)
                else -> dp(if (isLandscape || largeFont) 6 else 10)
            }
            inputRow.layoutParams = lp
        }
    }

    private fun applyWindowLayout() {
        val w = window ?: return
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = runCatching { wm?.currentWindowMetrics?.bounds }.getOrNull()
        val dm = context.resources.displayMetrics
        val screenWidthPx = bounds?.width()?.takeIf { it > 0 } ?: dm.widthPixels
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val horizontalMarginPx = dp(SIDE_MARGIN_DP * 2)
        val maxWidthPx = dp(MAX_CARD_WIDTH_DP)
        val cardWidthPx = (screenWidthPx - horizontalMarginPx)
            .coerceAtMost(maxWidthPx)
            .coerceAtLeast(dp(240).coerceAtMost(screenWidthPx))

        val topOffsetPx = computeTopOffsetPx(wm, isLandscape)

        val lp = w.attributes
        if (useSystemWindowType) {
            lp.type = WINDOW_TYPE_SYSTEM_UI_DIALOG
        }
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.width = cardWidthPx
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT
        lp.y = topOffsetPx
        lp.dimAmount = 0f
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        w.attributes = lp
    }

    private fun computeTopOffsetPx(wm: WindowManager?, isLandscape: Boolean): Int {
        val statusBarTop = runCatching {
            val metrics = wm?.currentWindowMetrics ?: return@runCatching 0
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            )
            insets.top
        }.getOrDefault(0).let { insetTop ->
            if (insetTop > 0) insetTop else fallbackStatusBarHeightPx()
        }
        return if (isLandscape) {
            dp(6)
        } else {
            statusBarTop + dp(8)
        }
    }

    private fun fallbackStatusBarHeightPx(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(32)
    }

    private fun focusAndShowIme() {
        inputView.requestFocus()
        inputView.setSelection(inputView.text?.length ?: 0)
        showImeNow()
        inputView.postDelayed({
            safely(TAG) {
                if (isShowing) {
                    inputView.requestFocus()
                    showImeNow()
                }
            }
        }, 80L)
    }

    private fun showImeNow() {
        runCatching {
            inputView.windowInsetsController?.show(WindowInsets.Type.ime())
        }
        runCatching {
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(inputView, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideIme() {
        runCatching {
            inputView.windowInsetsController?.hide(WindowInsets.Type.ime())
        }
        runCatching {
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(inputView.windowToken, 0)
        }
    }

    private fun registerLifecycleObservers() {
        val appCtx = context.applicationContext ?: context
        if (!dismissReceiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(ACTION_CLOSE_SYSTEM_DIALOGS)
                    addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    appCtx.registerReceiver(systemDismissReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appCtx.registerReceiver(systemDismissReceiver, filter)
                }
                dismissReceiverRegistered = true
            }
        }
        if (!configCallbackRegistered) {
            runCatching {
                appCtx.registerComponentCallbacks(componentCallbacks)
                configCallbackRegistered = true
            }
        }
        if (Build.VERSION.SDK_INT >= 31 && !blurListenerRegistered && currentContent.glassStyle.sourceSnapshot.isCustomGlass) {
            runCatching {
                val wm = context.getSystemService(WindowManager::class.java) ?: return@runCatching
                val listener = Consumer<Boolean> { blurAllowed ->
                    safely(TAG) {
                        if (!isShowing) return@safely
                        refreshSurfaceForEnvironment(crossWindowBlurOverride = blurAllowed)
                    }
                }
                wm.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
                blurEnabledListener = listener
                blurListenerRegistered = true
            }
        }
    }

    private fun unregisterLifecycleObservers() {
        val appCtx = context.applicationContext ?: context
        if (dismissReceiverRegistered) {
            dismissReceiverRegistered = false
            runCatching { appCtx.unregisterReceiver(systemDismissReceiver) }
        }
        if (configCallbackRegistered) {
            configCallbackRegistered = false
            runCatching { appCtx.unregisterComponentCallbacks(componentCallbacks) }
        }
        if (Build.VERSION.SDK_INT >= 31 && blurListenerRegistered) {
            blurListenerRegistered = false
            val listener = blurEnabledListener
            blurEnabledListener = null
            if (listener != null) {
                runCatching {
                    context.getSystemService(WindowManager::class.java)
                        ?.removeCrossWindowBlurEnabledListener(listener)
                }
            }
        }
    }

    private fun isKeyguardLocked(): Boolean = safelyOr(TAG, false) {
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    private fun str(resId: Int, fallback: String): String =
        runCatching { resContext.getString(resId) }.getOrDefault(fallback)

    /** Simple white paper-plane send icon drawn in code so it needs no XML resource in System UI. */
    private class SendArrowDrawable(
        private val mirror: Boolean,
        private val iconSizePx: Float,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            safely(TAG) {
                val b = bounds
                val w = b.width().toFloat()
                val h = b.height().toFloat()
                if (w <= 0f || h <= 0f) return@safely
                val size = iconSizePx.coerceAtMost(minOf(w, h) * 0.65f)
                val cx = b.exactCenterX()
                val cy = b.exactCenterY()
                val left = cx - size * 0.45f
                val right = cx + size * 0.55f
                val top = cy - size * 0.45f
                val bottom = cy + size * 0.45f
                val notchX = cx - size * 0.15f

                path.reset()
                path.moveTo(left, top)
                path.lineTo(right, cy)
                path.lineTo(left, bottom)
                path.lineTo(notchX, cy + size * 0.08f)
                path.lineTo(cx + size * 0.12f, cy)
                path.lineTo(notchX, cy - size * 0.08f)
                path.close()

                canvas.save()
                if (mirror) {
                    canvas.scale(-1f, 1f, cx, cy)
                }
                canvas.drawPath(path, paint)
                canvas.restore()
            }
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class FallbackAvatarDrawable(title: String) : Drawable() {
        private val letter = avatarInitial(title)
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_AVATAR_BG
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        override fun draw(canvas: Canvas) {
            safely(TAG) {
                val b = bounds
                val cx = b.exactCenterX()
                val cy = b.exactCenterY()
                val radius = minOf(b.width(), b.height()) / 2f
                canvas.drawCircle(cx, cy, radius, bgPaint)
                textPaint.textSize = radius * 0.9f
                val fm = textPaint.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText(letter, cx, baseline, textPaint)
            }
        }

        override fun setAlpha(alpha: Int) {
            bgPaint.alpha = alpha
            textPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bgPaint.colorFilter = colorFilter
            textPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val TAG = "HyperIsland[ReplyBox]"
        private const val MODULE_PKG = "io.github.leekin2.xhyperisland"
        @Suppress("DEPRECATION")
        private const val ACTION_CLOSE_SYSTEM_DIALOGS = Intent.ACTION_CLOSE_SYSTEM_DIALOGS

        /** System UI's own dialog window type (`TYPE_STATUS_BAR_SUB_PANEL`, above IME and below island). */
        const val WINDOW_TYPE_SYSTEM_UI_DIALOG = 2017

        private const val CLOSE_DIALOGS_GRACE_MS = 500L
        private const val SIDE_MARGIN_DP = 12
        private const val MAX_CARD_WIDTH_DP = 480
        private const val CARD_CORNER_DP = 26
        private const val AVATAR_SIZE_DP = 36
        private const val MIN_TOUCH_DP = 48
        private const val CONTROL_VISUAL_DP = 40
        private const val CONTROL_INSET_DP = (MIN_TOUCH_DP - CONTROL_VISUAL_DP) / 2
        private const val QUICK_REPLY_TOUCH_DP = 40
        private const val QUICK_REPLY_MIN_WIDTH_DP = 48
        private const val QUICK_REPLY_MAX_WIDTH_DP = 240
        private const val QUICK_REPLY_FADING_EDGE_DP = 16
        private const val QUICK_REPLY_CORNER_DP = 18
        private const val QUICK_REPLY_INSET_DP = 3
        private const val SEND_ARROW_DP = 20

        /** First code point of [title] without splitting surrogate pairs; letters follow [locale] case. */
        internal fun avatarInitial(title: String, locale: Locale = Locale.getDefault()): String {
            val trimmed = title.trim()
            if (trimmed.isEmpty()) return "?"
            val cp = trimmed.codePointAt(0)
            val first = trimmed.substring(0, Character.charCount(cp))
            return if (Character.isLetter(cp)) first.uppercase(locale) else first
        }

        private const val COLOR_CARD_BG = 0xFF000000.toInt()
        private const val COLOR_CARD_STROKE = 0x29FFFFFF
        private const val COLOR_AVATAR_BG = 0xFF2C2C2E.toInt()
        private const val COLOR_TITLE = 0xFFFFFFFF.toInt()
        private const val COLOR_MESSAGE = 0xCCF5F5F7.toInt()
        private const val COLOR_INPUT_BG = 0xFF1C1C1E.toInt()
        private const val COLOR_INPUT_STROKE = 0x22FFFFFF
        private const val COLOR_INPUT_TEXT = 0xFFFFFFFF.toInt()
        private const val COLOR_INPUT_HINT = 0x8AFFFFFF.toInt()
        private const val COLOR_CHIP_BG = 0xFF1F1F22.toInt()
        private const val COLOR_CHIP_PRESSED_BG = 0xFF333338.toInt()
        private const val COLOR_CHIP_DISABLED_BG = 0xFF161618.toInt()
        private const val COLOR_CHIP_STROKE = 0x33FFFFFF
        private const val COLOR_CHIP_DISABLED_STROKE = 0x1AFFFFFF
        private const val COLOR_CHIP_TEXT = 0xFFF5F5F7.toInt()
        private const val COLOR_SEND_ACTIVE = 0xFF0D84FF.toInt()
        private const val COLOR_SEND_DISABLED = 0xFF2C3440.toInt()
        private const val COLOR_ERROR = 0xFFFF6B6B.toInt()
        private const val COLOR_OPEN_CHAT = 0xFF4DA3FF.toInt()
    }
}

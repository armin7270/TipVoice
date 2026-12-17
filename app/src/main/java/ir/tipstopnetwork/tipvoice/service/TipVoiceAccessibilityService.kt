package ir.tipstopnetwork.tipvoice.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import ir.tipstopnetwork.tipvoice.data.FocusedNodeDebugInfo
import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.text.InsertionFallback
import ir.tipstopnetwork.tipvoice.text.InsertionStep
import ir.tipstopnetwork.tipvoice.text.InsertionStrategy
import ir.tipstopnetwork.tipvoice.text.SensitiveFieldPolicy
import ir.tipstopnetwork.tipvoice.text.TextInsertionLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class InsertionOutcome(
    val inserted: Boolean,
    val copiedToClipboard: Boolean,
    val failureReason: String? = null,
    val nodeInfo: FocusedNodeDebugInfo? = null
)

private data class SavedTextClip(
    val label: CharSequence,
    val text: CharSequence
)

class TipVoiceAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val keyboardDebounce = KeyboardVisibilityDebounce()
    private var applyKeyboardRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        LiveLog.add("a11y", "accessibility connected")
        // Bubble auto-start as soon as insertion is enabled (if user has not turned it off).
        serviceScope.launch {
            val settings = (application as ir.tipstopnetwork.tipvoice.TipVoiceApp)
                .settingsRepository.getSettings()
            if (settings.bubbleEnabled) {
                FloatingBubbleService.startIfReady(this@TipVoiceAccessibilityService, "a11y-connected")
            } else {
                LiveLog.add("bubble", "auto-start skipped (a11y-connected): bubble turned off")
            }
        }
        updateSensitiveFocusedState()
        scheduleKeyboardUpdate()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                updateSensitiveFocusedState()
                scheduleKeyboardUpdate()
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                updateSensitiveFocusedState()
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        clearKeyboardCallbacks()
        if (instance === this) instance = null
        _isConnected.value = false
        _isKeyboardVisible.value = false
        _isSensitiveFocused.value = false
        LiveLog.add("a11y", "accessibility disconnected")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearKeyboardCallbacks()
        if (instance === this) instance = null
        _isConnected.value = false
        _isKeyboardVisible.value = false
        _isSensitiveFocused.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun updateSensitiveFocusedState() {
        val focused = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        _isSensitiveFocused.value = focused?.let(::isSensitive) == true
    }

    private fun scheduleKeyboardUpdate() {
        val now = SystemClock.uptimeMillis()
        val applyAt = keyboardDebounce.observe(observeKeyboardVisible(), now)
        applyKeyboardRunnable?.let { mainHandler.removeCallbacks(it) }
        val delay = (applyAt - now).coerceAtLeast(0L)
        val r = Runnable {
            if (keyboardDebounce.applyDue(SystemClock.uptimeMillis())) {
                if (_isKeyboardVisible.value != keyboardDebounce.visible) {
                    LiveLog.add("ime", "keyboardVisible=${keyboardDebounce.visible}")
                }
                _isKeyboardVisible.value = keyboardDebounce.visible
            }
        }
        applyKeyboardRunnable = r
        mainHandler.postDelayed(r, delay)
    }

    private fun clearKeyboardCallbacks() {
        applyKeyboardRunnable?.let { mainHandler.removeCallbacks(it) }
        applyKeyboardRunnable = null
    }

    /**
     * Show only when a real IME window is in [getWindows]. System and dialog
     * overlays are ignored. The shrunken-app-window fallback is used only when
     * the windows list is unavailable and an input-focused node exists.
     */
    private fun observeKeyboardVisible(): Boolean {
        val snapshots = runCatching {
            windows?.map { window ->
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                val displayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.displayId
                } else {
                    null
                }
                BubbleVisibility.WindowSnapshot(
                    type = window.type,
                    width = bounds.width(),
                    height = bounds.height(),
                    displayId = displayId,
                )
            }
        }.getOrNull()
        val inputFocused = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() != null
        val currentDisplayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // An accessibility service is not a visual Context: Context.getDisplay() throws there on Android 11+.
            runCatching { display?.displayId }.getOrNull()
        } else {
            null
        }
        val appHeight = runCatching {
            val root = rootInActiveWindow ?: return@runCatching null
            val bounds = Rect()
            root.getBoundsInScreen(bounds)
            bounds.height()
        }.getOrNull()
        val screenHeight = resources.displayMetrics.heightPixels
        return BubbleVisibility.resolvedKeyboardVisible(
            windows = snapshots,
            currentDisplayId = currentDisplayId,
            inputFocused = inputFocused,
            screenHeight = screenHeight,
            appWindowHeight = appHeight,
        )
    }

    /** Classification only; never reads the field's text. */
    private fun isSensitive(node: AccessibilityNodeInfo): Boolean = SensitiveFieldPolicy.isSensitive(
        SensitiveFieldPolicy.Field(
            isPassword = node.isPassword,
            inputType = node.inputType,
            hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null,
            viewId = node.viewIdResourceName,
            contentDescription = node.contentDescription?.toString()
        )
    )

    private fun readFocusedSelection(): String? {
        val node = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() ?: return null
        if (!node.isEditable) return null
        if (protectSensitive && isSensitive(node)) return null
        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null
        val isShowingHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.isShowingHintText else false

        return TextInsertionLogic.extractSelectedText(
            text = node.text?.toString(),
            hintText = hintText,
            isShowingHintText = isShowingHint,
            contentDescription = node.contentDescription?.toString(),
            selectionStart = node.textSelectionStart,
            selectionEnd = node.textSelectionEnd
        )
    }

    private suspend fun insertIntoFocusedNode(textToInsert: String): InsertionOutcome {
        val node = runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (node == null) {
            return InsertionOutcome(
                inserted = false,
                copiedToClipboard = copyToClipboard(textToInsert),
                failureReason = InsertionFallback.COPIED_TOAST,
                nodeInfo = FocusedNodeDebugInfo(
                    insertionPath = PATH_FAILED,
                    failureReason = "findFocus(FOCUS_INPUT) returned null"
                )
            )
        }

        if (protectSensitive && isSensitive(node)) {
            // Checked before any text is read from the node. Nothing is inserted or copied.
            return InsertionOutcome(
                inserted = false,
                copiedToClipboard = false,
                failureReason = InsertionFallback.SENSITIVE_REASON,
                nodeInfo = FocusedNodeDebugInfo(
                    insertionPath = PATH_FAILED,
                    failureReason = "sensitive field refused"
                )
            )
        }

        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null
        val isShowingHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.isShowingHintText else false
        val rawTextBefore = node.text?.toString()
        val contentDesc = node.contentDescription?.toString()
        val selStart = node.textSelectionStart
        val selEnd = node.textSelectionEnd

        val baseDebug = FocusedNodeDebugInfo(
            packageName = node.packageName?.toString(),
            className = node.className?.toString(),
            isEditable = node.isEditable,
            textChars = rawTextBefore?.length,
            hintChars = hintText?.length,
            isShowingHintText = isShowingHint,
            textSelectionStart = selStart,
            textSelectionEnd = selEnd
        )

        // Web fields (contenteditable, WebView, Chrome inputs) often have a
        // focused node that is not marked editable. Still try SET_TEXT / PASTE.
        // Always try SET_TEXT on the focused node (web boxes may not advertise it).
        val canSetText = true
        val preferPaste = TextInsertionLogic.chooseStrategy(
            text = rawTextBefore,
            selectionStart = selStart,
            selectionEnd = selEnd
        ) == InsertionStrategy.PASTE
        val steps = InsertionFallback.steps(
            hasFocusedNode = true,
            isSensitive = false,
            canSetText = canSetText,
            preferPaste = preferPaste
        )

        if (InsertionStep.SET_TEXT !in steps) {
            return performVerifiedPaste(
                node = node,
                textToInsert = textToInsert,
                baseDebug = baseDebug,
                setTextResult = null,
                textAfterSetText = null
            )
        }

        // Normal SET_TEXT path (selection >= 0 or empty field)
        val plan = TextInsertionLogic.computeInsertion(
            currentRawText = rawTextBefore,
            hintText = hintText,
            isShowingHintText = isShowingHint,
            contentDescription = contentDesc,
            selectionStart = selStart,
            selectionEnd = selEnd,
            textToInsert = textToInsert
        )

        val setTextArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, plan.newText)
        }
        val setTextOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setTextArgs)
        var textAfterSetText: String? = null

        if (setTextOk) {
            val selectionArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, plan.newCursorPos)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, plan.newCursorPos)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selectionArgs)

            delay(VERIFY_DELAY_MS)
            textAfterSetText = rereadNodeText(node)

            val setTextChanged = TextInsertionLogic.didTextChangeAfterSetText(
                beforeRawText = rawTextBefore,
                treatedFieldAsEmpty = plan.treatedFieldAsEmpty,
                afterRawText = textAfterSetText,
                expectedNewText = plan.newText
            )

            if (setTextChanged) {
                return InsertionOutcome(
                    inserted = true,
                    copiedToClipboard = false,
                    nodeInfo = baseDebug.copy(
                        insertionPath = PATH_SET_TEXT,
                        setTextResult = true,
                        textAfterSetTextChars = textAfterSetText?.length,
                        pasteResult = null
                    )
                )
            }
        }

        // Fallback to verified clipboard paste if SET_TEXT returned false or did not change text
        return performVerifiedPaste(
            node = node,
            textToInsert = textToInsert,
            baseDebug = baseDebug,
            setTextResult = setTextOk,
            textAfterSetText = textAfterSetText
        )
    }

    private suspend fun performVerifiedPaste(
        node: AccessibilityNodeInfo,
        textToInsert: String,
        baseDebug: FocusedNodeDebugInfo,
        setTextResult: Boolean?,
        textAfterSetText: String?
    ): InsertionOutcome {
        val previousClip = snapshotTextClipboard()
        val copied = copyToClipboard(textToInsert)
        val pasteActionOk = if (copied) {
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } else {
            false
        }

        var textAfterPaste: String? = null
        val pasteVerified = if (pasteActionOk) {
            delay(VERIFY_DELAY_MS)
            textAfterPaste = rereadNodeText(node)
            TextInsertionLogic.didPasteSucceed(
                pasteActionResult = true,
                afterRawText = textAfterPaste,
                insertedText = textToInsert
            )
        } else {
            false
        }

        if (pasteVerified) {
            scheduleClipboardRestore(previousClip, textToInsert)
            return InsertionOutcome(
                inserted = true,
                copiedToClipboard = false,
                nodeInfo = baseDebug.copy(
                    insertionPath = PATH_PASTE,
                    setTextResult = setTextResult,
                    textAfterSetTextChars = textAfterSetText?.length,
                    pasteResult = true,
                    textAfterPasteChars = textAfterPaste?.length
                )
            )
        }

        val reason = InsertionFallback.COPIED_TOAST

        return InsertionOutcome(
            inserted = false,
            copiedToClipboard = copied,
            failureReason = reason,
            nodeInfo = baseDebug.copy(
                insertionPath = PATH_FAILED,
                setTextResult = setTextResult,
                textAfterSetTextChars = textAfterSetText?.length,
                pasteResult = pasteActionOk,
                textAfterPasteChars = textAfterPaste?.length,
                failureReason = reason
            )
        )
    }

    private fun rereadNodeText(node: AccessibilityNodeInfo): String? {
        return runCatching {
            node.refresh()
            node.text?.toString()
        }.getOrNull() ?: runCatching {
            findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.text?.toString()
        }.getOrNull()
    }

    private fun snapshotTextClipboard(): SavedTextClip? {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return null
        if (clip.itemCount <= 0) return null
        val desc = clip.description ?: return null
        val isTextMime = desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        if (!isTextMime) return null
        val item = clip.getItemAt(0) ?: return null
        if (item.uri != null || item.intent != null) return null
        val text = item.text ?: return null
        return SavedTextClip(
            label = desc.label ?: "text",
            text = text
        )
    }

    private fun scheduleClipboardRestore(previousClip: SavedTextClip?, pastedText: String) {
        if (previousClip == null) return
        serviceScope.launch {
            delay(CLIPBOARD_RESTORE_DELAY_MS)
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@launch
            val currentText = runCatching {
                clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            }.getOrNull()
            if (TextInsertionLogic.shouldRestoreClipboard(currentText, pastedText)) {
                clipboard.setPrimaryClip(ClipData.newPlainText(previousClip.label, previousClip.text))
            }
        }
    }

    private fun copyToClipboard(text: String): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("TipVoice dictation", text))
        return true
    }

    companion object {
        private const val VERIFY_DELAY_MS = 150L
        private const val CLIPBOARD_RESTORE_DELAY_MS = 500L
        const val PATH_SET_TEXT = "set_text"
        const val PATH_PASTE = "paste"
        const val PATH_FAILED = "failed"

        @Volatile
        private var instance: TipVoiceAccessibilityService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _isKeyboardVisible = MutableStateFlow(false)
        /** True after a debounced observation that the soft keyboard (IME) is on screen. */
        val isKeyboardVisible: StateFlow<Boolean> = _isKeyboardVisible.asStateFlow()

        private val _isSensitiveFocused = MutableStateFlow(false)
        /** True while the focused field is a password, card, PIN or code field. */
        val isSensitiveFocused: StateFlow<Boolean> = _isSensitiveFocused.asStateFlow()

        @Volatile
        var protectSensitive: Boolean = true

        suspend fun insertText(text: String): InsertionOutcome {
            val service = instance ?: return InsertionOutcome(
                inserted = false,
                copiedToClipboard = false,
                failureReason = "Accessibility service not connected; enable TipVoice Text Insertion.",
                nodeInfo = FocusedNodeDebugInfo(
                    insertionPath = PATH_FAILED,
                    failureReason = "AccessibilityService instance is null"
                )
            )
            return service.insertIntoFocusedNode(text)
        }

        /** Package name of the app holding the focused input, or null. Never reads field text. */
        fun getFocusedPackage(): String? = instance?.let { svc ->
            runCatching { svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.packageName?.toString()
        }

        fun getSelectedText(): String? {
            return instance?.readFocusedSelection()
        }
    }
}

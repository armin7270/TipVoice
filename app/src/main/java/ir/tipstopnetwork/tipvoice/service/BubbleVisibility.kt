package ir.tipstopnetwork.tipvoice.service

/**
 * Pure rules for when the floating bubble is shown.
 *
 * The trigger is a real soft-keyboard (IME) window, not a focused editable
 * field and not a shorter app window. System and dialog overlays (for example
 * a store loading spinner) must not be treated as the keyboard.
 */
object BubbleVisibility {

    /** Coalesce window-change bursts (IME animation, rotation, app switch). */
    const val DEBOUNCE_MS = 150L

    /** Show quickly when the keyboard arrives; the user is about to dictate. */
    const val SHOW_DEBOUNCE_MS = 50L

    /**
     * Hide after a short grace: the 0.1.2 device log showed keyboardVisible flipping false/true
     * within the same second mid-dictation (IME window rebuild). 600 ms proved too eager after
     * insertion (0.1.4 log: false then true one second later); 900 ms absorbs the rebuild while
     * a real dismissal still collects the bubble promptly.
     */
    const val HIDE_DEBOUNCE_MS = 900L

    /**
     * Hold through a momentary editable-focus gap (web fields, window rebuilds), then
     * re-confirm. 1600 ms (was 800): the 0.1.9 log showed focus-grace holds in Chrome/SSH
     * expiring and hiding the bubble about a second before focus returned, so it flickered
     * hide/show. A real keyboard close or app switch still collects at once — those bypass
     * the grace entirely.
     */
    const val FOCUS_LOSS_GRACE_MS = 1_600L

    /** An IME window shorter than this fraction of the screen is a closing remnant, not a keyboard. */
    const val IME_MIN_HEIGHT_FRACTION = 0.08f

    /** An IME whose top has slid below this fraction of the screen is already gone. */
    const val IME_MAX_TOP_FRACTION = 0.92f

    /**
     * Used only when [getWindows] is truly unavailable and an input-focused
     * node exists. A shorter app window alone is not enough.
     */
    const val IME_HEIGHT_FRACTION = 0.15f

    /** Same values as [android.view.accessibility.AccessibilityWindowInfo] types. */
    const val TYPE_APPLICATION = 1
    const val TYPE_INPUT_METHOD = 2
    const val TYPE_SYSTEM = 3
    const val TYPE_ACCESSIBILITY_OVERLAY = 4

    data class WindowSnapshot(
        val type: Int,
        val width: Int = 0,
        val height: Int = 0,
        val displayId: Int? = null,
        /** Top edge on screen; a closing IME slides down before its window is removed. */
        val top: Int = 0,
    ) {
        val hasVisibleBounds: Boolean get() = width > 0 && height > 0
    }

    fun shouldShow(
        keyboardVisible: Boolean,
        accessibilityConnected: Boolean,
        autoHide: Boolean,
        sensitiveFocused: Boolean,
        protectSensitive: Boolean,
        isIdle: Boolean,
        sessionHidden: Boolean = false,
        recentActivity: Boolean = false,
        editableFocused: Boolean = true,
    ): Boolean {
        if (sessionHidden && isIdle) return false
        if (protectSensitive && sensitiveFocused && isIdle) return false
        // Disconnected accessibility: keep the bubble visible as the recovery
        // affordance (keyboard state is unknowable without the service), but
        // tapping it must show the reconnect card, never start recording —
        // that gate lives in FloatingBubbleService.startRecording (0.1.26).
        if (!autoHide || !accessibilityConnected) return true
        if (!isIdle) return true
        // Armin's rule: the bubble appears wherever a real keyboard is open AND an editable,
        // non-sensitive field currently has focus — in any app, no allow-list. Merely opening
        // an app (Firefox, a VPN client, a floating window) must never summon it: a stale
        // cached field or a misread IME window is not enough.
        if (!keyboardVisible || !editableFocused) return recentActivity && keyboardVisible
        return true
    }

    /**
     * A real IME is a [TYPE_INPUT_METHOD] window with non-empty bounds on the
     * current display. [TYPE_SYSTEM], [TYPE_ACCESSIBILITY_OVERLAY] and ordinary
     * application or dialog windows are ignored.
     */
    fun isRealImeWindow(
        window: WindowSnapshot,
        currentDisplayId: Int? = null,
        screenHeight: Int = 0,
    ): Boolean {
        if (window.type != TYPE_INPUT_METHOD) return false
        if (!window.hasVisibleBounds) return false
        if (currentDisplayId != null && window.displayId != null && window.displayId != currentDisplayId) {
            return false
        }
        if (screenHeight > 0) {
            // Closing remnant: the IME window can linger in the list while it slides away or
            // shrinks to nothing, which left keyboardVisible stuck true on the 0.1.4 log after
            // the user closed the keyboard. A keyboard that is really up occupies a real slice
            // of the screen with its top well above the bottom edge.
            if (window.height < screenHeight * IME_MIN_HEIGHT_FRACTION) return false
            if (window.top > screenHeight * IME_MAX_TOP_FRACTION) return false
        }
        return true
    }

    /**
     * @return true if a real IME window is in the list, false if the list is
     *         usable and has none, or null if the windows list could not be read.
     */
    fun imePresent(
        windows: List<WindowSnapshot>?,
        currentDisplayId: Int? = null,
        screenHeight: Int = 0,
    ): Boolean? {
        if (windows == null) return null
        return windows.any { isRealImeWindow(it, currentDisplayId, screenHeight) }
    }

    fun fallbackFromWindowHeight(screenHeight: Int, appWindowHeight: Int?): Boolean {
        if (appWindowHeight == null || screenHeight <= 0) return false
        val covered = screenHeight - appWindowHeight
        return covered >= screenHeight * IME_HEIGHT_FRACTION
    }

    /**
     * The keyboard is visible only when a real IME window is present.
     * A usable windows list with no IME (system overlays, progress dialogs,
     * a shorter app window) means hidden. The height fallback applies only
     * when the windows list is unavailable and an input-focused node exists.
     */
    fun resolvedKeyboardVisible(
        windows: List<WindowSnapshot>?,
        currentDisplayId: Int? = null,
        inputFocused: Boolean = false,
        screenHeight: Int = 0,
        appWindowHeight: Int? = null,
    ): Boolean {
        val ime = imePresent(windows, currentDisplayId, screenHeight)
        if (ime != null) return ime
        return inputFocused && fallbackFromWindowHeight(screenHeight, appWindowHeight)
    }
}

/**
 * Trailing debounce so brief IME disappearances (rotation, window rebuilds)
 * do not hide the bubble, while a lasting hide after an app switch still wins.
 */
class KeyboardVisibilityDebounce(
    private val showDebounceMs: Long = BubbleVisibility.SHOW_DEBOUNCE_MS,
    private val hideDebounceMs: Long = BubbleVisibility.HIDE_DEBOUNCE_MS,
) {
    /** Single-delay constructor kept for existing callers/tests. */
    constructor(debounceMs: Long) : this(debounceMs, debounceMs)
    var visible: Boolean = false
        private set

    private var pending: Boolean? = null
    private var applyAtMs: Long = 0

    /**
     * Record an observation and return the timestamp at which it should be applied.
     * Re-observing the same pending value does NOT push the deadline out: window-change event
     * bursts during the IME close animation used to postpone the hide indefinitely, leaving
     * keyboardVisible stuck true after the keyboard was already gone (0.1.4 device log).
     */
    fun observe(keyboardVisible: Boolean, nowMs: Long): Long {
        if (pending == keyboardVisible) return applyAtMs
        if (pending == null && visible == keyboardVisible) return nowMs
        pending = keyboardVisible
        applyAtMs = nowMs + if (keyboardVisible) showDebounceMs else hideDebounceMs
        return applyAtMs
    }

    /** True while an observation is waiting for its debounce deadline. */
    val hasPending: Boolean get() = pending != null

    /** Apply a due pending value. Returns true if a pending observation was applied. */
    fun applyDue(nowMs: Long): Boolean {
        val value = pending ?: return false
        if (nowMs < applyAtMs) return false
        visible = value
        pending = null
        return true
    }
}


/**
 * Grace for momentary editable-focus loss while the keyboard stays up.
 *
 * 0.1.5 device log: in Chrome the bubble showed and `editableFocused=false` landed in the
 * same second (same package), hiding it again with the keyboard still open; two more
 * samples had a null focused package. Window rebuilds and web-field focus churn report a
 * brief no-focus gap that is not the user leaving the field. So: focus returning is
 * immediate, a same-package or unknown-package gap is held for [graceMs] and then
 * re-confirmed, while a different app taking focus (app switch) or the keyboard closing
 * clears focus at once — the bubble must still collect promptly in those cases.
 */
class EditableFocusGrace(
    private val graceMs: Long = BubbleVisibility.FOCUS_LOSS_GRACE_MS,
) {
    var focused: Boolean = false
        private set
    var focusedPackage: String? = null
        private set
    private var lossDeadlineMs: Long = 0L

    /** True while a focus-loss gap is inside its grace window and needs re-confirmation. */
    val hasPendingLoss: Boolean get() = focused && lossDeadlineMs > 0L

    /**
     * Records one observation; returns the effective focused state. [observedPackage] is the
     * package of the currently focused node (editable or not), null when none is reported.
     */
    fun observe(
        editableFocused: Boolean,
        observedPackage: String?,
        keyboardVisible: Boolean,
        nowMs: Long,
    ): Boolean {
        if (editableFocused) {
            focused = true
            focusedPackage = observedPackage
            lossDeadlineMs = 0L
            return true
        }
        if (!focused) {
            focusedPackage = null
            return false
        }
        // A launcher package flashing through while the keyboard stays up is window churn,
        // not the user leaving (0.1.9 log: SSH field -> com.miui.home -> SSH within a second,
        // bubble hiding and reappearing each time). It gets the grace like a null package;
        // a real switch to another app, or the keyboard closing, still collects at once.
        val launcherTransient = observedPackage != null &&
            (observedPackage.endsWith(".home") || observedPackage.contains("launcher"))
        val appSwitched = observedPackage != null && focusedPackage != null &&
            observedPackage != focusedPackage && !launcherTransient
        if (!keyboardVisible || appSwitched) {
            focused = false
            focusedPackage = null
            lossDeadlineMs = 0L
            return false
        }
        if (lossDeadlineMs == 0L) lossDeadlineMs = nowMs + graceMs
        if (nowMs >= lossDeadlineMs) {
            focused = false
            focusedPackage = null
            lossDeadlineMs = 0L
            return false
        }
        return true
    }

    fun reset() {
        focused = false
        focusedPackage = null
        lossDeadlineMs = 0L
    }
}

/**
 * Temporary "hide for this keyboard session" state (drag the bubble onto the ✕).
 * Purely in-memory: it never touches the permanent bubbleEnabled setting.
 * The bubble returns when the keyboard has closed and opens again.
 */
class BubbleSessionHide {
    var hidden: Boolean = false
        private set
    private var sawKeyboardClose: Boolean = false

    fun hide() {
        hidden = true
        sawKeyboardClose = false
    }

    /** Returns true when this keyboard transition restores the bubble. */
    fun onKeyboardVisibleChanged(keyboardVisible: Boolean): Boolean {
        if (!hidden) return false
        if (!keyboardVisible) {
            sawKeyboardClose = true
            return false
        }
        if (sawKeyboardClose) {
            hidden = false
            sawKeyboardClose = false
            return true
        }
        return false
    }
}

/** Drop-target geometry for the drag-to-hide ✕ at the bottom of the screen. */
object BubbleDismissTarget {
    fun isOver(
        bubbleCenterX: Float,
        bubbleCenterY: Float,
        targetCenterX: Float,
        targetCenterY: Float,
        radiusPx: Float,
    ): Boolean {
        val dx = bubbleCenterX - targetCenterX
        val dy = bubbleCenterY - targetCenterY
        return dx * dx + dy * dy <= radiusPx * radiusPx
    }
}

/**
 * Pure gate for optional auto-start dictation when the keyboard opens.
 *
 * Armin's standing decision (2026-12-17): dictation starts by tapping the bubble, because he
 * sometimes wants to type by hand — so the setting defaults OFF and this gate only ever fires
 * when he explicitly turns it on. One start per keyboard session at most: after a stop/insert
 * the same open keyboard never restarts dictation by itself; closing and reopening the
 * keyboard is a fresh session.
 */
class AutoDictationGate {
    private var keyboardOpen = false
    private var startedThisSession = false

    enum class CloseAction { NONE, FINALIZE, CANCEL }

    /**
     * Call on every keyboard-visibility change. Returns true exactly when dictation should
     * auto-start now: keyboard just opened, setting on, bubble enabled and not session-hidden,
     * field not sensitive, and nothing already recording/processing.
     */
    fun onKeyboardVisibleChanged(
        keyboardVisible: Boolean,
        autoStartEnabled: Boolean,
        bubbleEnabled: Boolean,
        sessionHidden: Boolean,
        sensitiveFocused: Boolean,
        isIdle: Boolean,
    ): Boolean {
        if (!keyboardVisible) {
            keyboardOpen = false
            startedThisSession = false
            return false
        }
        val justOpened = !keyboardOpen
        keyboardOpen = true
        if (!justOpened || startedThisSession) return false
        if (!autoStartEnabled || !bubbleEnabled || sessionHidden || sensitiveFocused || !isIdle) {
            return false
        }
        startedThisSession = true
        return true
    }

    /** A manual tap start also consumes this keyboard session's one auto-start. */
    fun noteManualStart() {
        if (keyboardOpen) startedThisSession = true
    }

    /** Keyboard closed (or bubble hidden) mid-recording: keep real speech, drop empty takes. */
    fun closeAction(isRecording: Boolean, hasSpeech: Boolean): CloseAction = when {
        !isRecording -> CloseAction.NONE
        hasSpeech -> CloseAction.FINALIZE
        else -> CloseAction.CANCEL
    }
}

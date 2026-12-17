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
     * Hide slowly: the 0.1.2 device log showed keyboardVisible flipping false/true within the
     * same second mid-dictation (IME window rebuild). A brief disappearance must not flicker
     * the bubble; a real keyboard dismissal still hides it after this grace period.
     */
    const val HIDE_DEBOUNCE_MS = 600L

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
    ): Boolean {
        if (sessionHidden && isIdle) return false
        if (protectSensitive && sensitiveFocused && isIdle) return false
        if (!autoHide || !accessibilityConnected) return true
        return keyboardVisible || !isIdle
    }

    /**
     * A real IME is a [TYPE_INPUT_METHOD] window with non-empty bounds on the
     * current display. [TYPE_SYSTEM], [TYPE_ACCESSIBILITY_OVERLAY] and ordinary
     * application or dialog windows are ignored.
     */
    fun isRealImeWindow(window: WindowSnapshot, currentDisplayId: Int? = null): Boolean {
        if (window.type != TYPE_INPUT_METHOD) return false
        if (!window.hasVisibleBounds) return false
        if (currentDisplayId != null && window.displayId != null && window.displayId != currentDisplayId) {
            return false
        }
        return true
    }

    /**
     * @return true if a real IME window is in the list, false if the list is
     *         usable and has none, or null if the windows list could not be read.
     */
    fun imePresent(windows: List<WindowSnapshot>?, currentDisplayId: Int? = null): Boolean? {
        if (windows == null) return null
        return windows.any { isRealImeWindow(it, currentDisplayId) }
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
        val ime = imePresent(windows, currentDisplayId)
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

    /** Record an observation and return the timestamp at which it should be applied. */
    fun observe(keyboardVisible: Boolean, nowMs: Long): Long {
        pending = keyboardVisible
        applyAtMs = nowMs + if (keyboardVisible) showDebounceMs else hideDebounceMs
        return applyAtMs
    }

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

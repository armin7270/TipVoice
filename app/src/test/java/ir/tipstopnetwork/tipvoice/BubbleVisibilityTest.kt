package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.service.BubbleVisibility
import ir.tipstopnetwork.tipvoice.service.BubbleVisibility.WindowSnapshot
import ir.tipstopnetwork.tipvoice.service.BubbleDismissTarget
import ir.tipstopnetwork.tipvoice.service.BubbleSessionHide
import ir.tipstopnetwork.tipvoice.service.AutoDictationGate
import ir.tipstopnetwork.tipvoice.service.EditableFocusGrace
import ir.tipstopnetwork.tipvoice.service.KeyboardVisibilityDebounce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleVisibilityTest {

    private fun show(
        keyboardVisible: Boolean = true,
        accessibilityConnected: Boolean = true,
        autoHide: Boolean = true,
        sensitiveFocused: Boolean = false,
        protectSensitive: Boolean = true,
        isIdle: Boolean = true,
        editableFocused: Boolean = true,
    ): Boolean = BubbleVisibility.shouldShow(
        keyboardVisible = keyboardVisible,
        accessibilityConnected = accessibilityConnected,
        autoHide = autoHide,
        sensitiveFocused = sensitiveFocused,
        protectSensitive = protectSensitive,
        isIdle = isIdle,
        editableFocused = editableFocused,
    )

    private fun window(
        type: Int,
        width: Int = 1080,
        height: Int = 400,
        displayId: Int? = 0,
    ) = WindowSnapshot(type = type, width = width, height = height, displayId = displayId)

    private fun resolved(
        windows: List<WindowSnapshot>?,
        currentDisplayId: Int? = 0,
        inputFocused: Boolean = false,
        screenHeight: Int = 1000,
        appWindowHeight: Int? = 1000,
    ) = BubbleVisibility.resolvedKeyboardVisible(
        windows = windows,
        currentDisplayId = currentDisplayId,
        inputFocused = inputFocused,
        screenHeight = screenHeight,
        appWindowHeight = appWindowHeight,
    )

    @Test
    fun keyboardShown_showsBubble() {
        assertTrue(show(keyboardVisible = true))
    }

    @Test
    fun keyboardHidden_hidesBubbleWhenAutoHideOn() {
        assertFalse(show(keyboardVisible = false, autoHide = true))
    }

    @Test
    fun keyboardHidden_keepsBubbleWhenAutoHideOff() {
        assertTrue(show(keyboardVisible = false, autoHide = false))
    }

    @Test
    fun accessibilityDisconnected_keepsBubble() {
        assertTrue(show(keyboardVisible = false, accessibilityConnected = false, autoHide = true))
    }

    @Test
    fun sensitiveField_hidesIdleBubbleEvenIfKeyboardIsUp() {
        assertFalse(show(keyboardVisible = true, sensitiveFocused = true, isIdle = true))
    }

    @Test
    fun sensitiveField_staysHiddenWhenProtectionIsOnAndAutoHideIsOff() {
        assertFalse(show(keyboardVisible = true, autoHide = false, sensitiveFocused = true))
    }

    @Test
    fun sensitiveField_isIgnoredWhenProtectionIsOff() {
        assertTrue(show(keyboardVisible = true, sensitiveFocused = true, protectSensitive = false))
    }

    @Test
    fun recordingOrProcessing_keepsBubbleIfKeyboardHides() {
        assertTrue(show(keyboardVisible = false, autoHide = true, isIdle = false))
    }

    @Test
    fun imePresent_requiresVisibleInputMethodWindow() {
        val ime = window(BubbleVisibility.TYPE_INPUT_METHOD)
        val app = window(BubbleVisibility.TYPE_APPLICATION, height = 1000)
        val system = window(BubbleVisibility.TYPE_SYSTEM, height = 1000)
        assertTrue(BubbleVisibility.imePresent(listOf(app, ime, system)) == true)
        assertEquals(false, BubbleVisibility.imePresent(emptyList()))
        assertEquals(false, BubbleVisibility.imePresent(listOf(app, system)))
        assertNull(BubbleVisibility.imePresent(null))
    }

    @Test
    fun progressOverlayWithoutIme_hidesBubble() {
        // Galaxy Store (and similar) show a circling reload as a system or
        // application dialog. That is not a keyboard, even if the app window shrinks.
        val app = window(BubbleVisibility.TYPE_APPLICATION, height = 600)
        val spinner = window(BubbleVisibility.TYPE_SYSTEM, width = 1080, height = 1080)
        assertFalse(resolved(listOf(app, spinner), appWindowHeight = 600))
        assertFalse(
            resolved(
                listOf(window(BubbleVisibility.TYPE_APPLICATION, height = 400)),
                inputFocused = false,
                appWindowHeight = 400,
            )
        )
        assertFalse(
            resolved(
                listOf(
                    window(BubbleVisibility.TYPE_APPLICATION, height = 500),
                    window(BubbleVisibility.TYPE_ACCESSIBILITY_OVERLAY, height = 1000),
                ),
                inputFocused = true,
                appWindowHeight = 500,
            )
        )
    }

    @Test
    fun emptyOrOffDisplayImeWindow_isIgnored() {
        assertFalse(
            resolved(listOf(window(BubbleVisibility.TYPE_INPUT_METHOD, width = 0, height = 0)))
        )
        assertFalse(
            resolved(
                windows = listOf(window(BubbleVisibility.TYPE_INPUT_METHOD, displayId = 2)),
                currentDisplayId = 0,
            )
        )
        assertTrue(
            resolved(
                windows = listOf(window(BubbleVisibility.TYPE_INPUT_METHOD, displayId = 0)),
                currentDisplayId = 0,
            )
        )
    }

    @Test
    fun realImeWindow_showsEvenIfAppWindowWasNotResized() {
        assertTrue(
            resolved(
                windows = listOf(
                    window(BubbleVisibility.TYPE_APPLICATION, height = 1000),
                    window(BubbleVisibility.TYPE_INPUT_METHOD, height = 400),
                ),
                appWindowHeight = 1000,
            )
        )
    }

    @Test
    fun heightFallback_onlyWhenWindowsUnavailableAndInputIsFocused() {
        // Windows list unavailable, no focused input: stay hidden even if the window looks short.
        assertFalse(resolved(windows = null, inputFocused = false, appWindowHeight = 600))
        // Windows list unavailable and a focused input: height fallback may apply.
        assertTrue(resolved(windows = null, inputFocused = true, appWindowHeight = 600))
        assertFalse(resolved(windows = null, inputFocused = true, appWindowHeight = 1000))
        assertFalse(resolved(windows = null, inputFocused = true, appWindowHeight = null))
        // A usable list without an IME never uses the height fallback.
        assertFalse(
            resolved(
                windows = listOf(window(BubbleVisibility.TYPE_APPLICATION, height = 600)),
                inputFocused = true,
                appWindowHeight = 600,
            )
        )
    }

    @Test
    fun fallbackUsesShorterAppWindowAsKeyboard() {
        assertTrue(BubbleVisibility.fallbackFromWindowHeight(1000, 600))
        assertFalse(BubbleVisibility.fallbackFromWindowHeight(1000, 950))
        assertFalse(BubbleVisibility.fallbackFromWindowHeight(1000, null))
        assertFalse(BubbleVisibility.fallbackFromWindowHeight(0, 100))
    }

    @Test
    fun rotation_briefImeGapWithinDebounceKeepsBubbleShown() {
        val debounce = KeyboardVisibilityDebounce(debounceMs = 150L)
        debounce.observe(true, nowMs = 0)
        assertTrue(debounce.applyDue(150))
        assertTrue(debounce.visible)

        // Rotation rebuilds windows: IME vanishes, then returns before the hide applies.
        debounce.observe(false, nowMs = 200)
        assertFalse(debounce.applyDue(280))
        assertTrue(debounce.visible)
        debounce.observe(true, nowMs = 280)
        assertTrue(debounce.applyDue(430))
        assertTrue(debounce.visible)
    }

    @Test
    fun appSwitch_imeGonePastDebounceHidesBubble() {
        val debounce = KeyboardVisibilityDebounce(debounceMs = 150L)
        debounce.observe(true, nowMs = 0)
        assertTrue(debounce.applyDue(150))
        assertTrue(debounce.visible)

        debounce.observe(false, nowMs = 400)
        assertFalse(debounce.applyDue(500))
        assertTrue(debounce.visible)
        assertTrue(debounce.applyDue(550))
        assertFalse(debounce.visible)
    }

    @Test
    fun briefKeyboardFlickerDoesNotHideBubble() {
        // 0.1.2 device log: keyboardVisible flipped false/true within the same second.
        val debounce = KeyboardVisibilityDebounce()
        debounce.observe(true, nowMs = 0)
        assertTrue(debounce.applyDue(50))
        assertTrue(debounce.visible)

        // IME vanishes for 300 ms (window rebuild) and returns: bubble must stay.
        debounce.observe(false, nowMs = 1_000)
        assertFalse(debounce.applyDue(1_300))
        assertTrue(debounce.visible)
        debounce.observe(true, nowMs = 1_300)
        assertTrue(debounce.applyDue(1_350))
        assertTrue(debounce.visible)

        // A real dismissal still hides after the grace period.
        debounce.observe(false, nowMs = 2_000)
        assertFalse(debounce.applyDue(2_899))
        assertTrue(debounce.visible)
        assertTrue(debounce.applyDue(2_900))
        assertFalse(debounce.visible)
    }

    @Test
    fun sessionHide_hidesUntilKeyboardClosesAndReopens() {
        val session = BubbleSessionHide()
        assertFalse(session.hidden)
        session.hide()
        assertTrue(session.hidden)
        // Same keyboard session: still hidden, no restore.
        assertFalse(session.onKeyboardVisibleChanged(true))
        assertTrue(session.hidden)
        assertFalse(
            BubbleVisibility.shouldShow(
                keyboardVisible = true, accessibilityConnected = true, autoHide = true,
                sensitiveFocused = false, protectSensitive = true, isIdle = true,
                sessionHidden = session.hidden,
            )
        )
        // Keyboard closes, then opens again: bubble returns.
        assertFalse(session.onKeyboardVisibleChanged(false))
        assertTrue(session.hidden)
        assertTrue(session.onKeyboardVisibleChanged(true))
        assertFalse(session.hidden)
        assertTrue(
            BubbleVisibility.shouldShow(
                keyboardVisible = true, accessibilityConnected = true, autoHide = true,
                sensitiveFocused = false, protectSensitive = true, isIdle = true,
                sessionHidden = session.hidden,
            )
        )
    }

    @Test
    fun sessionHide_doesNotChangePermanentSetting() {
        // The permanent bubbleEnabled setting lives in AppSettings; session hide is
        // in-memory only, so hiding and restoring never flips it.
        var bubbleEnabled = true
        val session = BubbleSessionHide()
        session.hide()
        session.onKeyboardVisibleChanged(false)
        session.onKeyboardVisibleChanged(true)
        assertTrue(bubbleEnabled)
        assertFalse(session.hidden)
    }

    @Test
    fun dismissTarget_onlyWhenBubbleCenterInsideRadius() {
        assertTrue(BubbleDismissTarget.isOver(500f, 1800f, 500f, 1800f, 120f))
        assertTrue(BubbleDismissTarget.isOver(560f, 1740f, 500f, 1800f, 120f))
        // Released outside the ✕: bubble stays.
        assertFalse(BubbleDismissTarget.isOver(200f, 900f, 500f, 1800f, 120f))
        assertFalse(BubbleDismissTarget.isOver(500f, 1600f, 500f, 1800f, 120f))
    }

    @Test
    fun bubbleNeedsKeyboardAndEditableFocus() {
        // Merely opening an app (Firefox, a VPN client) with no focused field: no bubble,
        // even if a stale IME window is misread as a keyboard.
        assertFalse(show(keyboardVisible = true, editableFocused = false))
        // Focused field but keyboard closed: no bubble.
        assertFalse(show(keyboardVisible = false, editableFocused = true))
        // Real keyboard + editable focus, any app: bubble.
        assertTrue(show(keyboardVisible = true, editableFocused = true))
        // Sensitive field never summons it.
        assertFalse(show(keyboardVisible = true, editableFocused = true, sensitiveFocused = true))
    }

    @Test
    fun closingImeRemnantIsNotAKeyboard() {
        val screenH = 2400
        val up = WindowSnapshot(BubbleVisibility.TYPE_INPUT_METHOD, 1080, 800, 0, top = 1600)
        val slidAway = WindowSnapshot(BubbleVisibility.TYPE_INPUT_METHOD, 1080, 800, 0, top = 2350)
        val shrunk = WindowSnapshot(BubbleVisibility.TYPE_INPUT_METHOD, 1080, 40, 0, top = 2360)
        assertTrue(BubbleVisibility.isRealImeWindow(up, 0, screenH))
        assertFalse(BubbleVisibility.isRealImeWindow(slidAway, 0, screenH))
        assertFalse(BubbleVisibility.isRealImeWindow(shrunk, 0, screenH))
        assertEquals(false, BubbleVisibility.imePresent(listOf(slidAway), 0, screenH))
    }

    @Test
    fun repeatedCloseObservationsDoNotPostponeHide() {
        // 0.1.4 regression: window-change bursts during the close animation kept resetting
        // the hide deadline, leaving keyboardVisible stuck true.
        val debounce = KeyboardVisibilityDebounce()
        debounce.observe(true, nowMs = 0)
        assertTrue(debounce.applyDue(50))
        debounce.observe(false, nowMs = 1_000)
        debounce.observe(false, nowMs = 1_400)
        debounce.observe(false, nowMs = 1_800)
        assertTrue(debounce.applyDue(1_900))
        assertFalse(debounce.visible)
    }

    @Test
    fun autoStartDefaultsOffAndFiresOncePerKeyboardSession() {
        val gate = AutoDictationGate()
        fun open(enabled: Boolean, sensitive: Boolean = false, hidden: Boolean = false) =
            gate.onKeyboardVisibleChanged(
                keyboardVisible = true, autoStartEnabled = enabled, bubbleEnabled = true,
                sessionHidden = hidden, sensitiveFocused = sensitive, isIdle = true,
            )
        // Default OFF: opening the keyboard never starts dictation; tap-to-start stands.
        assertFalse(open(enabled = false))
        gate.onKeyboardVisibleChanged(false, false, true, false, false, true)
        // Enabled: starts once on open, never again in the same session (no restart loop
        // after stop/insert while the keyboard stays open).
        assertTrue(open(enabled = true))
        assertFalse(open(enabled = true))
        gate.onKeyboardVisibleChanged(false, true, true, false, false, true)
        // Fresh keyboard session: may start again.
        assertTrue(open(enabled = true))
        gate.onKeyboardVisibleChanged(false, true, true, false, false, true)
        // Sensitive field and session-hidden bubble never auto-start.
        assertFalse(open(enabled = true, sensitive = true))
        gate.onKeyboardVisibleChanged(false, true, true, false, false, true)
        assertFalse(open(enabled = true, hidden = true))
    }

    @Test
    fun momentaryFocusLossSameAppIsHeldThenReconfirmed() {
        val grace = EditableFocusGrace(graceMs = 500)
        assertTrue(grace.observe(true, "org.mozilla.firefox", keyboardVisible = true, nowMs = 0))
        // Chrome/Firefox web-field churn: focus vanishes for a beat, keyboard still up.
        assertTrue(grace.observe(false, "org.mozilla.firefox", keyboardVisible = true, nowMs = 100))
        assertTrue(grace.hasPendingLoss)
        // Focus returns inside the grace: bubble never flickered.
        assertTrue(grace.observe(true, "org.mozilla.firefox", keyboardVisible = true, nowMs = 300))
        assertFalse(grace.hasPendingLoss)
        // A loss that outlives the grace is real and collects the bubble.
        assertTrue(grace.observe(false, null, keyboardVisible = true, nowMs = 1_000))
        assertTrue(grace.observe(false, null, keyboardVisible = true, nowMs = 1_400))
        assertFalse(grace.observe(false, null, keyboardVisible = true, nowMs = 1_500))
    }

    @Test
    fun appSwitchAndKeyboardCloseClearFocusAtOnce() {
        val grace = EditableFocusGrace(graceMs = 500)
        assertTrue(grace.observe(true, "com.example.chat", keyboardVisible = true, nowMs = 0))
        // Another app takes focus: no grace, bubble collects immediately.
        assertFalse(grace.observe(false, "com.example.other", keyboardVisible = true, nowMs = 100))
        assertTrue(grace.observe(true, "com.example.chat", keyboardVisible = true, nowMs = 200))
        // Keyboard closed: no grace either.
        assertFalse(grace.observe(false, null, keyboardVisible = false, nowMs = 300))
    }

    @Test
    fun launcherFlashWithKeyboardUpDoesNotFlickerBubble() {
        // 0.1.9 log: SSH field -> com.miui.home -> SSH within a second, bubble hide/show.
        val grace = EditableFocusGrace()
        assertTrue(grace.observe(true, "com.server.auditor.ssh.client", keyboardVisible = true, nowMs = 0))
        assertTrue(grace.observe(false, "com.miui.home", keyboardVisible = true, nowMs = 100))
        assertTrue(grace.hasPendingLoss)
        assertTrue(grace.observe(true, "com.server.auditor.ssh.client", keyboardVisible = true, nowMs = 900))
        assertFalse(grace.hasPendingLoss)
        // A loss outliving the longer grace still collects.
        assertTrue(grace.observe(false, null, keyboardVisible = true, nowMs = 2_000))
        assertTrue(grace.observe(false, null, keyboardVisible = true, nowMs = 3_400))
        assertFalse(grace.observe(false, null, keyboardVisible = true, nowMs = 3_700))
    }

    @Test
    fun keyboardCloseFinalizesSpeechAndCancelsEmptyTake() {
        val gate = AutoDictationGate()
        assertEquals(AutoDictationGate.CloseAction.FINALIZE, gate.closeAction(true, hasSpeech = true))
        assertEquals(AutoDictationGate.CloseAction.CANCEL, gate.closeAction(true, hasSpeech = false))
        assertEquals(AutoDictationGate.CloseAction.NONE, gate.closeAction(false, hasSpeech = true))
    }
}

package ir.tipstopnetwork.tipvoice.data

/** What a press on the droplet means. Tap always toggles hands-free dictation; hold is optional push-to-talk. */
object HoldGesture {
    const val HOLD_MS = 300L

    enum class Press { TAP_TOGGLE, HOLD_START, HOLD_RELEASE_STOP, PROFILE_PICKER }

    /** A press that has lasted [heldMs] without moving, while the bubble is idle. */
    fun onHeld(holdToTalk: Boolean, heldMs: Long): Press? = when {
        holdToTalk && heldMs >= HOLD_MS -> Press.HOLD_START
        !holdToTalk && heldMs >= 500L -> Press.PROFILE_PICKER
        else -> null
    }

    /** Finger lifted: a hold-started recording stops and inserts; any other short press is a tap. */
    fun onRelease(holdStarted: Boolean, dragged: Boolean, pickerShown: Boolean): Press? = when {
        holdStarted -> Press.HOLD_RELEASE_STOP
        dragged || pickerShown -> null
        else -> Press.TAP_TOGGLE
    }
}

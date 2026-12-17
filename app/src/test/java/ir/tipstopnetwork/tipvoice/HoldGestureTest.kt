package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.HoldGesture
import ir.tipstopnetwork.tipvoice.data.HoldGesture.Press
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HoldGestureTest {
    @Test fun holdStartsPushToTalkOnlyWhenEnabled() {
        assertEquals(Press.HOLD_START, HoldGesture.onHeld(true, 300))
        assertNull(HoldGesture.onHeld(true, 100))
        assertNull(HoldGesture.onHeld(false, 300))
    }

    @Test fun withoutHoldToTalkLongPressStillOpensProfilePicker() {
        assertEquals(Press.PROFILE_PICKER, HoldGesture.onHeld(false, 500))
    }

    @Test fun releaseAfterHoldStopsAndInserts() {
        assertEquals(Press.HOLD_RELEASE_STOP, HoldGesture.onRelease(holdStarted = true, dragged = false, pickerShown = false))
    }

    @Test fun shortPressIsATapAndDragOrPickerIsNot() {
        assertEquals(Press.TAP_TOGGLE, HoldGesture.onRelease(false, false, false))
        assertNull(HoldGesture.onRelease(false, true, false))
        assertNull(HoldGesture.onRelease(false, false, true))
    }
}

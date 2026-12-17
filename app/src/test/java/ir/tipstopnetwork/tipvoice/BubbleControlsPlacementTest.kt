package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.service.BubbleControlsPlacement as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleControlsPlacementTest {
    @Test fun goesRightWhenItFits() {
        val s = P.place(100, 500, 150, 180, 250, 120, 1080, 2400)
        assertEquals(250, s.x)
        assertEquals(530, s.y)
    }

    @Test fun goesLeftNearTheRightEdge() {
        val s = P.place(900, 500, 150, 180, 250, 120, 1080, 2400)
        assertEquals(650, s.x)
    }

    @Test fun staysOnScreen() {
        val s = P.place(-40, -300, 150, 180, 250, 120, 1080, 2400)
        assertTrue(s.x in 0..(1080 - 250))
        assertTrue(s.y >= 0)
        val low = P.place(10, 2390, 150, 180, 250, 120, 1080, 2400)
        assertEquals(2400 - 120, low.y)
    }

    @Test fun visibleOnlyWhenEnabledRecordingAndTapMode() {
        assertTrue(P.visible(enabled = true, holdToTalk = false, recording = true))
        assertFalse(P.visible(enabled = false, holdToTalk = false, recording = true))
        assertFalse(P.visible(enabled = true, holdToTalk = true, recording = true))
        assertFalse(P.visible(enabled = true, holdToTalk = false, recording = false))
    }
}

package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.BubbleAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleAppearanceTest {

    @Test
    fun defaultsAreFullSizeFullOpacityNoShrink() {
        val a = BubbleAppearance()
        assertEquals(100, a.sizePercent)
        assertEquals(100, a.opacityPercent)
        assertFalse(a.shrinkWhenIdle)
        assertEquals(1f, a.sizeScale, 0.0001f)
    }

    @Test
    fun sanitizedClampsSizeAndOpacityToTheirRanges() {
        val low = BubbleAppearance(sizePercent = 5, opacityPercent = 0).sanitized()
        assertEquals(BubbleAppearance.MIN_SIZE, low.sizePercent)
        assertEquals(BubbleAppearance.MIN_OPACITY, low.opacityPercent)
        val high = BubbleAppearance(sizePercent = 999, opacityPercent = 500).sanitized()
        assertEquals(BubbleAppearance.MAX_SIZE, high.sizePercent)
        assertEquals(BubbleAppearance.MAX_OPACITY, high.opacityPercent)
    }

    @Test
    fun opacityRangeIsTwentyToOneHundredPercent() {
        assertEquals(20, BubbleAppearance.MIN_OPACITY)
        assertEquals(100, BubbleAppearance.MAX_OPACITY)
        assertEquals(0.2f, BubbleAppearance(opacityPercent = 20).idleOpacity, 0.0001f)
    }

    @Test
    fun busyBubbleIsAlwaysFullyOpaque() {
        val a = BubbleAppearance(opacityPercent = 30)
        assertEquals(0.3f, a.opacityFor(idle = true), 0.0001f)
        assertEquals(1f, a.opacityFor(idle = false), 0.0001f)
    }

    @Test
    fun dotScaleOnlyAppliesWhenShrinkIsEnabledAndShrunk() {
        val off = BubbleAppearance(shrinkWhenIdle = false)
        val on = BubbleAppearance(shrinkWhenIdle = true)
        assertEquals(1f, off.dotScale(shrunk = true), 0.0001f)
        assertEquals(1f, on.dotScale(shrunk = false), 0.0001f)
        assertEquals(BubbleAppearance.DOT_SCALE, on.dotScale(shrunk = true), 0.0001f)
        assertTrue(BubbleAppearance.DOT_SCALE < 0.6f)
    }
}

package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import ir.tipstopnetwork.tipvoice.engine.SpeculativeDecode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeculativeDecodeTest {

    @Test fun triggerNeedsLongTakeAndTrailingSilenceOnce() {
        assertFalse(SpeculativeDecode.shouldStart(speechMs = 2_000, silenceMs = 2_000, false))
        assertFalse(SpeculativeDecode.shouldStart(speechMs = 9_000, silenceMs = 699, false))
        assertTrue(SpeculativeDecode.shouldStart(speechMs = 9_000, silenceMs = 700, false))
        assertFalse(SpeculativeDecode.shouldStart(speechMs = 9_000, silenceMs = 2_000, true))
    }

    @Test fun speechChunkDetection() {
        assertFalse(SpeculativeDecode.isSpeechChunk(FloatArray(800) { 0.001f }))
        assertTrue(SpeculativeDecode.isSpeechChunk(FloatArray(800) { 0.05f }))
    }

    @Test fun floatTrimMatchesSilenceGuardTrimExactly() {
        // 1 s silence, 4 s loud speech, 3 s silence (the endpoint wait).
        val shorts = ShortArray(16_000 * 8) { i ->
            if (i in 16_000 until 16_000 * 5) 8_000 else 10
        }
        val floats = FloatArray(shorts.size) { shorts[it] / 32768f }
        val expected = SilenceGuard.evaluate(shorts).trimmedSamples
        val actual = SpeculativeDecode.trimFloats(floats)
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals(expected[i] / 32768f, actual[i], 0.0f)
        }
        // The speculative snapshot (700 ms into the silence) trims to the
        // same audio as the final take (full silence): cache can hit.
        val snapshot = floats.copyOf(16_000 * 5 + 11_200)
        assertTrue(SpeculativeDecode.matches(SpeculativeDecode.trimFloats(snapshot), actual))
    }

    @Test fun matchGateIsExact() {
        val a = floatArrayOf(0.1f, 0.2f, 0.3f)
        assertTrue(SpeculativeDecode.matches(a, a.copyOf()))
        assertFalse(SpeculativeDecode.matches(a, floatArrayOf(0.1f, 0.2f)))
        assertFalse(SpeculativeDecode.matches(a, floatArrayOf(0.1f, 0.2f, 0.31f)))
    }
}

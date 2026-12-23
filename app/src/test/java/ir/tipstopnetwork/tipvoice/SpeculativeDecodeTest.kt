// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import ir.tipstopnetwork.tipvoice.engine.SpeculativeDecode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeculativeDecodeTest {

    @Test fun triggerAt500msIncludingShortUtterances() {
        // 0.1.33 dictation 2 root cause: speechMs=1400 < old MIN 3000, so no
        // speculative decode at all and the 714 ms decode stacked serially.
        assertEquals(
            SpeculativeDecode.Decision.START,
            SpeculativeDecode.decide(speechMs = 1_400, silenceMs = 500, false),
        )
        assertTrue(SpeculativeDecode.shouldStart(speechMs = 1_400, silenceMs = 500, false))
        assertEquals(
            SpeculativeDecode.Decision.WAIT_SILENCE,
            SpeculativeDecode.decide(speechMs = 9_000, silenceMs = 499, false),
        )
        assertEquals(
            SpeculativeDecode.Decision.SKIP_SHORT_SPEECH,
            SpeculativeDecode.decide(speechMs = 400, silenceMs = 2_000, false),
        )
        assertEquals(
            SpeculativeDecode.Decision.ALREADY_STARTED,
            SpeculativeDecode.decide(speechMs = 9_000, silenceMs = 2_000, true),
        )
        // Incomplete ending: later trigger, not a doomed decode at 500 ms.
        assertEquals(
            SpeculativeDecode.Decision.WAIT_SILENCE,
            SpeculativeDecode.decide(
                speechMs = 3_000, silenceMs = 500, false,
                triggerMs = SpeculativeDecode.INCOMPLETE_TRIGGER_MS,
            ),
        )
        assertEquals(
            SpeculativeDecode.Decision.START,
            SpeculativeDecode.decide(
                speechMs = 3_000, silenceMs = 900, false,
                triggerMs = SpeculativeDecode.INCOMPLETE_TRIGGER_MS,
            ),
        )
    }

    @Test fun speechChunkDetection() {
        assertFalse(SpeculativeDecode.isSpeechChunk(FloatArray(800) { 0.001f }))
        assertTrue(SpeculativeDecode.isSpeechChunk(FloatArray(800) { 0.05f }))
    }

    @Test fun floatTrimMatchesSilenceGuardTrimExactly() {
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
        // Snapshot 700 ms into the silence trims exactly to the final audio.
        val snapshot700 = floats.copyOf(16_000 * 5 + 11_200)
        assertTrue(SpeculativeDecode.matches(SpeculativeDecode.trimFloats(snapshot700), actual))
        // Snapshot at the new 500 ms trigger: trim tail (650 ms) has not
        // fully arrived, so exact match fails but the silence-tail gate hits.
        val snapshot500 = floats.copyOf(16_000 * 5 + 8_000)
        val specTrimmed = SpeculativeDecode.trimFloats(snapshot500)
        assertFalse(SpeculativeDecode.matches(specTrimmed, actual))
        assertTrue(SpeculativeDecode.matchesOrSilenceTail(specTrimmed, actual))
    }

    @Test fun silenceTailGateRejectsSpeechAndDifferences() {
        val cached = FloatArray(1_000) { 0.1f }
        val silenceTail = cached + FloatArray(2_400) { 0.0003f }
        assertTrue(SpeculativeDecode.matchesOrSilenceTail(cached, silenceTail))
        // Added tail at speech level: miss, decode fresh.
        val speechTail = cached + FloatArray(2_400) { 0.05f }
        assertFalse(SpeculativeDecode.matchesOrSilenceTail(cached, speechTail))
        // Prefix difference: miss.
        val different = silenceTail.copyOf().also { it[10] = 0.2f }
        assertFalse(SpeculativeDecode.matchesOrSilenceTail(cached, different))
        // Gap too large: miss.
        val longTail = cached + FloatArray(10_000) { 0.0003f }
        assertFalse(SpeculativeDecode.matchesOrSilenceTail(cached, longTail))
        // Cached longer than final: miss.
        assertFalse(SpeculativeDecode.matchesOrSilenceTail(silenceTail, cached))
    }

    @Test fun matchGateIsExact() {
        val a = floatArrayOf(0.1f, 0.2f, 0.3f)
        assertTrue(SpeculativeDecode.matches(a, a.copyOf()))
        assertFalse(SpeculativeDecode.matches(a, floatArrayOf(0.1f, 0.2f)))
        assertFalse(SpeculativeDecode.matches(a, floatArrayOf(0.1f, 0.2f, 0.31f)))
    }
}

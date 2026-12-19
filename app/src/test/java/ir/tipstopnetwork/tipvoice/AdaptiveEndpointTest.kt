// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint
import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.engine.LivePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveEndpointTest {
    private fun hint(
        eou: Float? = 0.95f, lastWord: String = "است", partial: Int = 0,
        stable: Int = 6, committed: Int = 6, receivedAt: Long = 10_000,
    ) = AdaptiveEndpoint.Hint(eou, 3.0, committed, stable, partial, lastWord, receivedAt)

    private fun required(
        h: AdaptiveEndpoint.Hint?, speechMs: Long = 3000, softTail: Boolean = false,
        auto: Boolean = false, now: Long = 10_500, max: Int = 3000,
    ) = AdaptiveEndpoint.requiredSilenceMs(max, h, speechMs, softTail, auto, now)

    @Test fun completeSentenceEndsEarly() {
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_MS, required(hint()))
    }

    @Test fun automaticModeFloorIsMoreConservative() {
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_AUTO_MS, required(hint(), auto = true))
        assertTrue(AdaptiveEndpoint.COMPLETE_SILENCE_AUTO_MS > AdaptiveEndpoint.COMPLETE_SILENCE_MS)
    }

    @Test fun mediumEouWaitsLonger() {
        assertEquals(AdaptiveEndpoint.MEDIUM_SILENCE_MS, required(hint(eou = 0.7f)))
    }

    @Test fun lowEouKeepsMaximum() {
        assertEquals(3000, required(hint(eou = 0.3f)))
    }

    @Test fun incompleteEndingKeepsMaximum() {
        assertEquals(3000, required(hint(lastWord = "و")))
        assertEquals(3000, required(hint(lastWord = "çünki")))
        assertEquals(3000, required(hint(lastWord = "می‌")))
    }

    @Test fun softTailAndShortSpeechAndStaleHintKeepMaximum() {
        assertEquals(3000, required(hint(), softTail = true))
        assertEquals(3000, required(hint(), speechMs = 500))
        assertEquals(3000, required(hint(), now = 10_000 + AdaptiveEndpoint.HINT_TTL_MS + 1))
        assertEquals(3000, required(null))
    }

    @Test fun nativeCommitFallbackWhenPackHasNoEouHead() {
        // fa/az packs emit no eou events (host smoke): fresh commit + stable + punctuation.
        val committed = hint(eou = null).copy(commitAgeMs = 200, finalPunctuation = true)
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_MS, required(committed))
        // 0.1.16: a native commit is sentence-complete even without punctuation
        // (device log: medium auto floor stretched the wait to 1.97 s).
        val noPunct = hint(eou = null).copy(commitAgeMs = 200, finalPunctuation = false)
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_MS, required(noPunct))
        assertEquals(
            AdaptiveEndpoint.COMPLETE_SILENCE_AUTO_MS, required(noPunct, auto = true),
        )
        val stale = hint(eou = null).copy(commitAgeMs = 9_000, finalPunctuation = true)
        assertEquals(3000, required(stale))
        val openPartial = hint(eou = null, partial = 2).copy(commitAgeMs = 200, finalPunctuation = true)
        assertEquals(3000, required(openPartial))
    }

    @Test fun stableTextEndsAtAutoFloorBeforeNativeCommit() {
        // Live text unchanged for >=700 ms, settled head, nothing open: complete.
        val stable = hint(eou = null, lastWord = "هارداسان")
            .copy(textStableSinceMs = 10_500 - AdaptiveEndpoint.STABLE_TEXT_MS)
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_AUTO_MS, required(stable, auto = true))
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_MS, required(stable))
        // Just changed: not yet stable.
        val fresh = hint(eou = null).copy(textStableSinceMs = 10_400)
        assertEquals(3000, required(fresh, auto = true))
        // Thinking pause ending in a conjunction never ends early.
        val thinking = hint(eou = null, lastWord = "و")
            .copy(textStableSinceMs = 10_500 - 2_000)
        assertEquals(3000, required(thinking, auto = true))
        val thinkingAz = hint(eou = null, lastWord = "ki")
            .copy(textStableSinceMs = 10_500 - 2_000)
        assertEquals(3000, required(thinkingAz, auto = true))
        // 0.1.17 witness: stable=3, partial=3, text unchanged — this must reach
        // the 1.5 s auto floor instead of waiting for the native commit (~1.9 s).
        val witness = hint(eou = null, partial = 3, stable = 3)
            .copy(textStableSinceMs = 10_500 - 2_000)
        assertEquals(AdaptiveEndpoint.COMPLETE_SILENCE_AUTO_MS, required(witness, auto = true))
        // Mostly open / too little settled: keep waiting.
        val open = hint(eou = null, partial = 6, stable = 3)
            .copy(textStableSinceMs = 10_500 - 2_000)
        assertEquals(3000, required(open, auto = true))
    }

    @Test fun neverAboveUserMaximum() {
        assertEquals(1200, required(hint(), max = 1200))
    }

    @Test fun livePreviewParsesEouAndResumedSpeechClearsIt() {
        val preview = LivePreview()
        preview.apply("""[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"}],"tail":[]}]""")
        preview.apply("""[{"type":"eou","at":2.5,"p":0.93}]""")
        assertEquals(0.93f, preview.lastEouP)
        assertEquals(2.5, preview.lastEouAtSec!!, 0.001)
        // Speaker resumed: new partial words invalidate the hint.
        preview.apply("""[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"}],"tail":[]}]""")
        assertNull(preview.lastEouP)
    }

    /** Detector: adaptive hint ends after ~1.2 s silence; without it the full 3 s is required. */
    @Test fun detectorUsesAdaptiveHintAndSpeechInvalidatesIt() {
        fun detector(adaptive: Boolean): EnergyVad.AutoStopDetector {
            val d = EnergyVad.AutoStopDetector(trailingSilenceMs = 3000, adaptiveEnabled = adaptive)
            // 1.5 s of loud speech (20 ms frames of constant amplitude).
            val speech = ShortArray(16000 * 3 / 2) { 8000 }
            d.processChunk(speech)
            return d
        }
        val silence = ShortArray(16000 / 20) // 50 ms

        val adaptive = detector(true)
        adaptive.updateEndpointHint(hint(receivedAt = System.currentTimeMillis()))
        var stoppedAtMs = -1
        for (i in 1..80) {
            if (adaptive.processChunk(silence)) { stoppedAtMs = i * 50; break }
        }
        assertTrue("adaptive should stop near 1.2s, was $stoppedAtMs", stoppedAtMs in 1100..1500)
        assertEquals(EnergyVad.EndpointReason.ADAPTIVE_EOU, adaptive.stats.endpointReason)

        val fixed = detector(false)
        fixed.updateEndpointHint(hint(receivedAt = System.currentTimeMillis()))
        var fixedAtMs = -1
        for (i in 1..80) {
            if (fixed.processChunk(silence)) { fixedAtMs = i * 50; break }
        }
        assertTrue("fixed should stop near 3s, was $fixedAtMs", fixedAtMs in 2900..3200)

        // Returning speech invalidates the hint: after a resume, full silence is required.
        val resumed = detector(true)
        resumed.updateEndpointHint(hint(receivedAt = System.currentTimeMillis()))
        repeat(10) { resumed.processChunk(silence) } // 500 ms pause
        resumed.processChunk(ShortArray(16000 / 2) { 8000 }) // speech returns
        var resumedAtMs = -1
        for (i in 1..80) {
            if (resumed.processChunk(silence)) { resumedAtMs = i * 50; break }
        }
        assertTrue("resumed should need ~3s again, was $resumedAtMs", resumedAtMs in 2900..3200)
    }
}

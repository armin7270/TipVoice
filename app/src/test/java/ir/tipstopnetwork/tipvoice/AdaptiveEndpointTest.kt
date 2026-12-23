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
        eou: Float? = null, lastWord: String = "است", partial: Int = 0,
        stable: Int = 6, committed: Int = 6, receivedAt: Long = 10_000,
        speculative: Boolean = true, stableForMs: Long = 600,
        finalPunctuation: Boolean = false, commitAgeMs: Long? = null,
    ) = AdaptiveEndpoint.Hint(
        eouP = eou, eouAtSec = 3.0, committedWords = committed,
        stableWords = stable, partialWords = partial, lastWord = lastWord,
        receivedAtMs = receivedAt, commitAgeMs = commitAgeMs,
        finalPunctuation = finalPunctuation,
        textStableSinceMs = receivedAt + 500 - stableForMs,
        speculativeActive = speculative,
    )

    private fun required(
        h: AdaptiveEndpoint.Hint?, speechMs: Long = 3000, softTail: Boolean = false,
        now: Long = 10_500, max: Int = 3000,
    ) = AdaptiveEndpoint.requiredSilenceMs(max, h, speechMs, softTail, now)

    @Test fun completeSentenceWithSpeculativeEndsAt1350() {
        // 0.1.34: 45% of a 3 s setting, floored 1.2 s / capped 1.5 s.
        assertEquals(1350, AdaptiveEndpoint.completeMs(3000))
        assertEquals(1200, AdaptiveEndpoint.completeMs(2000))
        assertEquals(1500, AdaptiveEndpoint.completeMs(4000))
        assertEquals(1350, required(hint()))
        // Same confident sentence, no speculative decode: 2/3 (decode to run).
        assertEquals(2000, AdaptiveEndpoint.mediumMs(3000))
        assertEquals(2000, required(hint(speculative = false)))
    }

    @Test fun dictation2PatternShortSettledEndsEarly() {
        // Armin 0.1.33 dictation 2: speechMs=1400, settled/stable 5,
        // partial 0, no speculative (old 3 s minimum), required was 2700,
        // speechEndToInsert 3711. Now speculative runs and endpoint is 1350.
        val h = hint(stable = 5, committed = 5, partial = 0)
        assertEquals(1350, required(h, speechMs = 1400))
    }

    @Test fun dictation1PatternLongMostlySettledEndsEarly() {
        // Dictation 1: long take, speculative done, finalPass 41 ms, but
        // required 2700 made speechEndToInsert 3124. A settled majority
        // with a 1-2 word open tail, text unchanged 1 s, ends at 1350.
        val h = hint(stable = 12, committed = 10, partial = 2, stableForMs = 1_200)
        assertEquals(1350, required(h, speechMs = 6_000))
        // Same shape but text only just stable: keep waiting.
        val fresh = hint(stable = 12, committed = 10, partial = 2, stableForMs = 600)
        assertEquals(3000, required(fresh, speechMs = 6_000))
    }

    @Test fun thinkingPauseIncompleteEndingWaitsFullSetting() {
        for (w in listOf("و", "که", "رو", "را", "اگه", "چون", "کی", "می‌", "خونه،")) {
            assertEquals("ending=$w", 3000, required(hint(lastWord = w)))
        }
        assertEquals(3000, required(hint(lastWord = "çünki")))
    }

    @Test fun unstableOrOpenTailWaitsFullSetting() {
        // Open tail of 3, settled minority.
        assertEquals(3000, required(hint(stable = 3, committed = 3, partial = 3, stableForMs = 2_000)))
        // Text still changing (stable < 500 ms), no commit.
        assertEquals(3000, required(hint(stableForMs = 200)))
        // Too few settled words without punctuation.
        assertEquals(3000, required(hint(stable = 2, committed = 2)))
        // Two settled words WITH final punctuation is a complete short sentence.
        assertEquals(1350, required(hint(stable = 2, committed = 2, finalPunctuation = true)))
        // One open word is fine only with final punctuation.
        assertEquals(3000, required(hint(partial = 1)))
        assertEquals(1350, required(hint(partial = 1, finalPunctuation = true)))
    }

    @Test fun eouPaths() {
        assertEquals(1350, required(hint(eou = 0.95f, stableForMs = 0)))
        assertEquals(2000, required(hint(eou = 0.95f, stableForMs = 0, speculative = false)))
        // Medium/weak/low EOU: full setting.
        assertEquals(3000, required(hint(eou = 0.7f, stableForMs = 0)))
        assertEquals(3000, required(hint(eou = 0.3f, stableForMs = 0)))
    }

    @Test fun nativeCommitFallbackWhenPackHasNoEouHead() {
        val committed = hint(commitAgeMs = 200, stableForMs = 0)
        assertEquals(1350, required(committed))
        val stale = hint(commitAgeMs = 9_000, stableForMs = 0)
        assertEquals(3000, required(stale))
    }

    @Test fun softTailAndShortSpeechAndStaleHintKeepMaximum() {
        assertEquals(3000, required(hint(), softTail = true))
        assertEquals(3000, required(hint(), speechMs = 500))
        assertEquals(3000, required(hint(), now = 10_000 + AdaptiveEndpoint.HINT_TTL_MS + 1))
        assertEquals(3000, required(null))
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
        preview.apply("""[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"}],"tail":[]}]""")
        assertNull(preview.lastEouP)
    }

    /** Detector simulation of both 0.1.33 patterns + thinking pause. */
    @Test fun detectorStopsCompleteAt1350ThinkingAt3000() {
        fun detector(): EnergyVad.AutoStopDetector {
            val d = EnergyVad.AutoStopDetector(trailingSilenceMs = 3000, adaptiveEnabled = true)
            d.processChunk(ShortArray(16000 * 3 / 2) { 8000 }) // 1.5 s speech
            return d
        }
        val silence = ShortArray(16000 / 20) // 50 ms
        fun stopAt(d: EnergyVad.AutoStopDetector): Int {
            for (i in 1..80) if (d.processChunk(silence)) return i * 50
            return -1
        }

        val complete = detector()
        complete.updateEndpointHint(
            hint(receivedAt = System.currentTimeMillis(), stable = 5, committed = 5)
                .copy(textStableSinceMs = System.currentTimeMillis() - 600)
        )
        val completeAt = stopAt(complete)
        assertTrue("complete should stop ~1350, was $completeAt", completeAt in 1250..1500)
        assertEquals(EnergyVad.EndpointReason.ADAPTIVE_EOU, complete.stats.endpointReason)
        assertEquals(1350, complete.stats.requiredSilenceMs)
        assertTrue(complete.stats.speculativeActive)

        val thinking = detector()
        thinking.updateEndpointHint(
            hint(receivedAt = System.currentTimeMillis(), lastWord = "و")
                .copy(textStableSinceMs = System.currentTimeMillis() - 2_000)
        )
        val thinkingAt = stopAt(thinking)
        assertTrue("thinking should stop ~3000, was $thinkingAt", thinkingAt in 2900..3200)

        // Returning speech invalidates the hint: full silence required again.
        val resumed = detector()
        resumed.updateEndpointHint(
            hint(receivedAt = System.currentTimeMillis())
                .copy(textStableSinceMs = System.currentTimeMillis() - 600)
        )
        repeat(10) { resumed.processChunk(silence) } // 500 ms pause
        resumed.processChunk(ShortArray(16000 / 2) { 8000 })
        val resumedAt = stopAt(resumed)
        assertTrue("resumed should need ~3000, was $resumedAt", resumedAt in 2900..3200)
    }
}

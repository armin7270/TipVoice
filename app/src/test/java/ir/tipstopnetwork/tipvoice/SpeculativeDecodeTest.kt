// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LivePreview
import ir.tipstopnetwork.tipvoice.engine.SpeculativeAttempt
import ir.tipstopnetwork.tipvoice.engine.SpeculativeCheckpointPolicy
import ir.tipstopnetwork.tipvoice.engine.SpeculativeSegments
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.engine.SpeculativeGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeculativeDecodeTest {

    @Test fun speechResumedInvalidatesSpeculativeResult() {
        val gate = SpeculativeGate()
        val token = gate.begin()
        assertTrue(gate.isCurrent(token))
        // Speaker resumed after the snapshot: the decode is stale, never consumed.
        assertTrue(gate.invalidate())
        assertFalse(gate.isCurrent(token))
        assertFalse(gate.consume(token))
        // A fresh checkpoint in the next silence run gets a new token.
        val token2 = gate.begin()
        assertTrue(token2 != token)
        assertTrue(gate.consume(token2))
        // Consumed once only.
        assertFalse(gate.consume(token2))
    }

    @Test fun invalidateWithoutActiveDecodeIsNoop() {
        val gate = SpeculativeGate()
        assertFalse(gate.invalidate())
        val token = gate.begin()
        gate.reset()
        assertFalse(gate.consume(token))
    }

    @Test fun livePreviewExposesScoreAndStableSince() {
        val preview = LivePreview()
        preview.apply(
            """[{"type":"commit","words":[
                {"text":"سلام","lp":-0.4,"nt":2},{"text":"دنیا","lp":-0.6,"nt":3}]}]"""
        )
        assertEquals(-1.0, preview.logpSum, 0.001)
        assertEquals(5, preview.tokenCount)
        assertEquals(2, preview.wordCount)
        val stableSince = preview.textStableSinceMs
        assertTrue(stableSince > 0)
        // Same text again: stability clock does not restart.
        preview.apply("""[{"type":"eou","at":1.0,"p":0.9}]""")
        assertEquals(stableSince, preview.textStableSinceMs)
        // Hint carries it for the endpoint policy.
        assertEquals(stableSince, preview.endpointHint(stableSince + 100).textStableSinceMs)
    }

    private fun segment(
        text: String, from: Int, to: Int, words: Int, tokens: Int, logp: Double,
    ) = SpeculativeAttempt(
        code = "fa", packId = "en-fa",
        result = SttResult.Success(
            text = text, latencyMs = 100, detectedLanguage = "fa",
            logpSum = logp, tokenCount = tokens, wordCount = words,
            audioMs = (to - from) * 1000L / 16_000,
        ),
        decodeMs = 100, startedAtSilenceMs = 0,
        coveredFromSample = from, coveredToSample = to,
    )

    @Test fun periodicCheckpointPolicy() {
        // Pause boundary after enough speech: checkpoint.
        assertTrue(SpeculativeCheckpointPolicy.shouldCheckpoint(5_000, 350, false))
        // Sentence checkpoint (0.1.19): a pause after ~1.2 s of speech segments
        // the take for per-segment language choice.
        assertTrue(SpeculativeCheckpointPolicy.shouldCheckpoint(1_200, 350, false))
        // Not enough speech yet, even with a pause.
        assertFalse(SpeculativeCheckpointPolicy.shouldCheckpoint(1_000, 1_000, false))
        // Continuous speech is forced at the cap (manual-tap witness).
        assertTrue(SpeculativeCheckpointPolicy.shouldCheckpoint(9_000, 0, false))
        // Never two checkpoint decodes at once.
        assertFalse(SpeculativeCheckpointPolicy.shouldCheckpoint(9_000, 0, true))
    }

    @Test fun segmentsMergeWithTailOverlapDeduped() {
        val merged = SpeculativeSegments.merge(
            listOf(
                segment("سلام دنیا امروز", 0, 96_000, words = 3, tokens = 6, logp = -1.2),
                // Tail re-decoded with overlap: first word repeats the boundary.
                segment("امروز به خانه می‌روم", 89_600, 160_000, words = 4, tokens = 8, logp = -1.6),
            )
        )
        assertTrue(merged != null)
        val result = merged!!.result as SttResult.Success
        assertEquals("سلام دنیا امروز به خانه می‌روم", result.text)
        assertEquals(6, result.wordCount)
        assertEquals(2, merged.segmentCount)
        assertEquals(160_000, merged.coveredToSample)
    }

    @Test fun mergeRejectsGapsMissingHeadAndFailures() {
        // Gap between segments.
        assertEquals(
            null,
            SpeculativeSegments.merge(
                listOf(
                    segment("سلام", 0, 16_000, 1, 2, -0.4),
                    segment("دنیا", 32_000, 48_000, 1, 2, -0.4),
                )
            ),
        )
        // Missing head.
        assertEquals(
            null,
            SpeculativeSegments.merge(listOf(segment("سلام", 16_000, 32_000, 1, 2, -0.4))),
        )
        // A failed segment falls back to whole decode.
        val failed = segment("سلام", 0, 16_000, 1, 2, -0.4)
            .copy(result = SttResult.Error("boom"))
        assertEquals(null, SpeculativeSegments.merge(listOf(failed)))
        assertEquals(null, SpeculativeSegments.merge(emptyList()))
    }

    @Test fun blankSegmentDoesNotPoisonMergedLogp() {
        // 2026-12-20 19:59 witness: first az segment blank (tokens=0,
        // logpSum=null) poisoned the merged az attempt to logpSum=null and
        // fa won a 17 s Azerbaijani take on fake scorer defaults. A blank
        // segment contributes zero; the real segments' score survives.
        val blank = segment("", 0, 37_600, words = 0, tokens = 0, logp = 0.0)
            .copy(
                result = SttResult.Success(
                    text = "", latencyMs = 100, detectedLanguage = "az",
                    logpSum = null, tokenCount = 0, wordCount = 0, audioMs = 2_350,
                ),
            )
        val merged = SpeculativeSegments.merge(
            listOf(
                blank,
                segment("sən halın necədir", 37_600, 125_600, words = 3, tokens = 12, logp = -6.0),
            )
        )
        assertTrue(merged != null)
        val result = merged!!.result as SttResult.Success
        assertEquals(-6.0, result.logpSum!!, 0.001)
        assertEquals(12, result.tokenCount)
    }

    @Test fun mergeTextOverlapRules() {
        assertEquals("a b c d", SpeculativeSegments.mergeText("a b c", "c d"))
        assertEquals("a b c d", SpeculativeSegments.mergeText("a b", "c d"))
        assertEquals("a b", SpeculativeSegments.mergeText("", "a b"))
        assertEquals("a b", SpeculativeSegments.mergeText("a b", ""))
    }
}

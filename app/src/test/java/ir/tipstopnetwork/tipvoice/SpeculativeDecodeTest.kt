// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LivePreview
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
}

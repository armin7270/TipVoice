// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import ir.tipstopnetwork.tipvoice.network.SttResult

/**
 * Speculative decode (0.1.16). Armin's 0.1.15 device logs: adaptive endpoint stopped
 * after ~1.9 s of silence, then BOTH packs re-decoded sequentially (616+612 ms /
 * 400+411 ms), so speech-end to insert stayed ~3.2-3.5 s. Now, in automatic fa/az
 * mode, the non-prior pack starts decoding the buffered audio during the trailing
 * silence (the prior language is scored from the live-final, which already decoded
 * the take incrementally), so at the endpoint both attempts are ready.
 *
 * Safety: a generation gate. Speech resuming after the snapshot invalidates the
 * speculative result — it is discarded, recording continues, and a fresh checkpoint
 * may start a new one. A stale result can therefore never be inserted, and no audio
 * is lost: the recorder buffer is untouched, only a copy is decoded.
 */
class SpeculativeGate {
    private var generation = 0
    private var active = false

    /** Starts a speculative decode; returns its generation token. */
    @Synchronized fun begin(): Int {
        active = true
        return ++generation
    }

    /** Speech resumed (or recording ended otherwise): any in-flight result is stale. */
    @Synchronized fun invalidate(): Boolean {
        if (!active) return false
        active = false
        generation++
        return true
    }

    @Synchronized fun isCurrent(token: Int): Boolean = active && token == generation

    /** Consumes the result at the endpoint; false when it was invalidated meanwhile. */
    @Synchronized fun consume(token: Int): Boolean {
        if (!isCurrent(token)) return false
        active = false
        return true
    }

    @Synchronized fun reset() {
        active = false
        generation++
    }
}

/** A finished speculative decode of one pack, ready for the auto fa/az scorer. */
data class SpeculativeAttempt(
    /** Language code decoded ("fa" or "az") — always the non-prior language. */
    val code: String,
    val packId: String,
    val result: SttResult,
    /** Wall time the decode itself took (mostly overlapped with the silence wait). */
    val decodeMs: Long,
    /** Trailing silence already elapsed when the decode started. */
    val startedAtSilenceMs: Long,
)

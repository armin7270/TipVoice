// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript

/**
 * Decides whether the live session's finished transcript may stand in for the final pass.
 *
 * The live session already decoded the take incrementally: commits are full-context
 * re-decodes and finish() re-decodes the open tail, so reusing it removes the second
 * whole-recording decode the user waited through after the endpoint silence (0.1.5 log:
 * finalPassMs 1115/1776). Reuse is deliberately narrow — anything doubtful falls back to
 * the whole decode, which stays authoritative:
 * - only a single locked on-device profile (auto-routing across profiles/languages must
 *   still hear the take itself, and a server profile never reuses on-device text);
 * - the live session must be the same pack the profile would decode with;
 * - the session must have heard (nearly) the whole take: a tail chunk lost between the
 *   recorder and the preview would silently shave the sentence end;
 * - the text must be non-blank.
 */
object FinalPassChoice {

    /** Live audio may trail the recording by at most this much and still count as complete. */
    const val MAX_MISSING_AUDIO_MS = 500L

    enum class Decision { USE_LIVE_FINAL, WHOLE_DECODE }

    fun decide(
        liveFinal: LiveFinalTranscript?,
        lockedOnDevicePackId: String?,
        recordedMs: Long,
    ): Decision {
        if (liveFinal == null) return Decision.WHOLE_DECODE
        if (lockedOnDevicePackId.isNullOrEmpty()) return Decision.WHOLE_DECODE
        if (liveFinal.packId != lockedOnDevicePackId) return Decision.WHOLE_DECODE
        if (liveFinal.text.isBlank()) return Decision.WHOLE_DECODE
        if (recordedMs > 0 && liveFinal.audioMs < recordedMs - MAX_MISSING_AUDIO_MS) {
            return Decision.WHOLE_DECODE
        }
        return Decision.USE_LIVE_FINAL
    }
}

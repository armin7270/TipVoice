// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript

/**
 * Decides the source of the inserted text (0.1.28).
 *
 * The whole-recording decode of the trimmed take (FINAL_BEAM) is always the
 * final pass. The live session is preview + endpoint hint only: its
 * incremental transcript is decoded greedily mid-sentence with a narrower
 * beam on the open tail, and early mis-hearings get locked in as commits.
 * Armin's 0.1.27 device samples proved it again in manual mode («برقصیم»
 * inserted as «برقزیم» every time, «شپش» as «شیپیشه»), the same failure
 * 0.1.18 fixed for the old automatic mode but manual mode kept.
 *
 * The live transcript survives only as the last fallback, so the user's
 * words are never lost when the whole decode comes back empty or fails:
 * - only when the whole decode did not succeed;
 * - only for the single locked on-device profile, same pack as the live
 *   session (a server profile never inserts on-device preview text);
 * - the session must have heard (nearly) the whole take;
 * - the text must be non-blank.
 */
object FinalPassChoice {

    /** Live audio may trail the recording by at most this much and still count as complete. */
    const val MAX_MISSING_AUDIO_MS = 500L

    enum class Decision { USE_LIVE_FINAL, WHOLE_DECODE }

    /** Outcome of the authoritative whole-recording decode. */
    enum class WholeOutcome { SUCCESS, EMPTY, ERROR }

    fun decide(
        liveFinal: LiveFinalTranscript?,
        lockedOnDevicePackId: String?,
        recordedMs: Long,
        wholeOutcome: WholeOutcome,
    ): Decision {
        // A successful whole decode always wins, however complete the live
        // transcript looks — that is the 0.1.28 accuracy fix.
        if (wholeOutcome == WholeOutcome.SUCCESS) return Decision.WHOLE_DECODE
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

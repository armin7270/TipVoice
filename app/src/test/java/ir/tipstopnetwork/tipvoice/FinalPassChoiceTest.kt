package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript
import ir.tipstopnetwork.tipvoice.text.FinalPassChoice
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 0.1.6: the live session's finished transcript replaces the second whole-recording
 * decode only when it provably covers the take for the locked on-device profile
 * (0.1.5 log: finalPassMs 1115/1776 after the 1.5 s endpoint silence).
 */
class FinalPassChoiceTest {

    private fun liveFinal(
        text: String = "سلام دنیا امروز هوا خوبه.",
        packId: String = "en-fa",
        audioMs: Long = 12_800,
    ) = LiveFinalTranscript(
        text = text,
        packId = packId,
        languages = setOf("fa"),
        audioMs = audioMs,
        finishMs = 180,
        liveCharsBeforeFinish = 126,
        committedWords = 19,
    )

    @Test fun completeLiveFinalForLockedPackIsReused() {
        assertEquals(
            FinalPassChoice.Decision.USE_LIVE_FINAL,
            FinalPassChoice.decide(liveFinal(), lockedOnDevicePackId = "en-fa", recordedMs = 12_875)
        )
    }

    @Test fun missingTailChunkFallsBackToWholeDecode() {
        // Live session heard 2 s less than the recording: the sentence tail may be missing.
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(audioMs = 10_800),
                lockedOnDevicePackId = "en-fa",
                recordedMs = 12_875
            )
        )
    }

    @Test fun autoRoutingServerAndPackMismatchNeverReuse() {
        // No locked on-device profile (auto routing or server profile).
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(liveFinal(), lockedOnDevicePackId = null, recordedMs = 12_875)
        )
        // Live session ran a different pack than the profile would decode with.
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(packId = "en"),
                lockedOnDevicePackId = "en-fa",
                recordedMs = 12_875
            )
        )
        // Blank live text and no live session at all.
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(liveFinal(text = "  "), "en-fa", recordedMs = 12_875)
        )
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(null, "en-fa", recordedMs = 12_875)
        )
    }
}

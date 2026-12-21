package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LiveFinalTranscript
import ir.tipstopnetwork.tipvoice.text.FinalPassChoice
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 0.1.28: the inserted text always comes from the whole-recording decode
 * (FINAL_BEAM) when it succeeds. The live incremental transcript — greedy
 * mid-sentence, beam-4 open tail — is preview/fallback only, after Armin's
 * 0.1.27 device samples («برقصیم» inserted as «برقزیم», «شپش» as «شیپیشه»)
 * proved manual mode still locked in live mis-hearings. It is used only
 * when the whole decode is empty or fails, so words are never lost.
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

    @Test fun successfulWholeDecodeAlwaysWinsOverCompleteLiveFinal() {
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(),
                lockedOnDevicePackId = "en-fa",
                recordedMs = 12_875,
                wholeOutcome = FinalPassChoice.WholeOutcome.SUCCESS,
            )
        )
    }

    @Test fun emptyOrFailedWholeDecodeFallsBackToCompleteLiveFinal() {
        for (outcome in listOf(
            FinalPassChoice.WholeOutcome.EMPTY,
            FinalPassChoice.WholeOutcome.ERROR,
        )) {
            assertEquals(
                FinalPassChoice.Decision.USE_LIVE_FINAL,
                FinalPassChoice.decide(
                    liveFinal(),
                    lockedOnDevicePackId = "en-fa",
                    recordedMs = 12_875,
                    wholeOutcome = outcome,
                )
            )
        }
    }

    @Test fun missingTailChunkNeverFallsBack() {
        // Live session heard 2 s less than the recording: the sentence tail may be missing.
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(audioMs = 10_800),
                lockedOnDevicePackId = "en-fa",
                recordedMs = 12_875,
                wholeOutcome = FinalPassChoice.WholeOutcome.EMPTY,
            )
        )
    }

    @Test fun serverPackMismatchBlankAndMissingNeverFallBack() {
        // No locked on-device profile (server profile).
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(),
                lockedOnDevicePackId = null,
                recordedMs = 12_875,
                wholeOutcome = FinalPassChoice.WholeOutcome.ERROR,
            )
        )
        // Live session ran a different pack than the profile would decode with.
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(packId = "en"),
                lockedOnDevicePackId = "en-fa",
                recordedMs = 12_875,
                wholeOutcome = FinalPassChoice.WholeOutcome.EMPTY,
            )
        )
        // Blank live text and no live session at all.
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                liveFinal(text = "  "),
                "en-fa",
                recordedMs = 12_875,
                wholeOutcome = FinalPassChoice.WholeOutcome.EMPTY,
            )
        )
        assertEquals(
            FinalPassChoice.Decision.WHOLE_DECODE,
            FinalPassChoice.decide(
                null,
                "en-fa",
                recordedMs = 12_875,
                wholeOutcome = FinalPassChoice.WholeOutcome.ERROR,
            )
        )
    }
}

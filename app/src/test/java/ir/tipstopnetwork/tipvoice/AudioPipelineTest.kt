package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.AudioTuning
import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import ir.tipstopnetwork.tipvoice.engine.TinyAsrTranscriber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Telegram-style audio pipeline: adaptive VAD endpointing with hangover, pre-roll trimming,
 * soft-clip gain, and the live/final beam split. Pure JVM; amplitudes are constant chunks,
 * so RMS equals the amplitude.
 */
class AudioPipelineTest {

    /** [ms] of constant-amplitude audio at 16 kHz (RMS == [amplitude]). */
    private fun chunk(ms: Int, amplitude: Int): ShortArray =
        ShortArray(ms * 16) { amplitude.toShort() }

    /** Feeds [totalMs] in 100 ms chunks; returns the last processChunk result. */
    private fun feed(detector: EnergyVad.AutoStopDetector, totalMs: Int, amplitude: Int): Boolean {
        var stopped = false
        var fed = 0
        while (fed < totalMs) {
            stopped = detector.processChunk(chunk(100, amplitude))
            fed += 100
        }
        return stopped
    }

    @Test fun endpointAfterConfiguredTrailingSilence_withStats() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_800, minSpeechMs = 300)
        assertFalse(feed(detector, 500, 2_500))
        assertTrue(detector.hasSpeech)
        // 1.7 s of silence is not the endpoint yet; the next 100 ms completes it.
        assertFalse(feed(detector, 1_700, 0))
        assertEquals(EnergyVad.EndpointReason.NONE, detector.endpointReason)
        assertTrue(feed(detector, 100, 0))
        assertEquals(EnergyVad.EndpointReason.TRAILING_SILENCE, detector.endpointReason)
        assertEquals(500L, detector.speechMs)
        assertEquals(1_800L, detector.silenceMs)
        assertEquals(0.0, detector.noiseFloor, 1e-9)
        // Latched until reset.
        assertTrue(detector.processChunk(chunk(100, 2_500)))
        detector.reset()
        assertEquals(EnergyVad.EndpointReason.NONE, detector.endpointReason)
        assertEquals(0L, detector.speechMs)
    }

    @Test fun endpointSilenceIsConfigurable() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 600, minSpeechMs = 300)
        assertFalse(feed(detector, 400, 2_500))
        assertFalse(feed(detector, 500, 0))
        assertTrue(feed(detector, 100, 0))
    }

    @Test fun shortPauseMidSentenceDoesNotEndRecording() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_800, minSpeechMs = 300)
        assertFalse(feed(detector, 500, 2_500))
        // A 600 ms thinking pause, then speech resumes: the silence run must reset.
        assertFalse(feed(detector, 600, 0))
        assertEquals(600L, detector.currentSilenceMs)
        assertFalse(feed(detector, 500, 2_500))
        assertEquals(0L, detector.currentSilenceMs)
        assertFalse(feed(detector, 1_700, 0))
        assertTrue(feed(detector, 100, 0))
        assertEquals(1_000L, detector.speechMs)
    }

    @Test fun hangoverBridgesShortDipAndExpires() {
        val detector = EnergyVad.AutoStopDetector(
            trailingSilenceMs = 1_800, minSpeechMs = 300, hangoverMs = 300
        )
        assertFalse(feed(detector, 500, 2_500))
        assertTrue(detector.isInSpeech)
        // 200 ms dip: still in speech (word tail / breath), recording nowhere near endpoint.
        assertFalse(feed(detector, 200, 0))
        assertTrue(detector.isInSpeech)
        // Past the 300 ms hangover the speech state ends, but the endpoint needs the full silence.
        assertFalse(feed(detector, 200, 0))
        assertFalse(detector.isInSpeech)
        assertEquals(EnergyVad.EndpointReason.NONE, detector.endpointReason)
    }

    @Test fun speechBelowMinimumNeverArmsEndpoint() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 600, minSpeechMs = 300)
        assertFalse(feed(detector, 200, 2_500))
        assertFalse(detector.hasSpeech)
        assertFalse(feed(detector, 3_000, 0))
        assertEquals(EnergyVad.EndpointReason.NONE, detector.endpointReason)
    }

    @Test fun adaptiveThresholdLearnsNoiseFloorInSilence() {
        val detector = EnergyVad.AutoStopDetector(
            energyThreshold = 350.0, trailingSilenceMs = 1_800, minSpeechMs = 300
        )
        // Quiet room: the base threshold stands.
        assertFalse(feed(detector, 1_000, 0))
        assertEquals(350.0, detector.currentThreshold, 1e-9)

        // Ambient hum at RMS 200 (below the base threshold) is learned as the noise floor,
        // raising the bar to floor * 2.5 = 500.
        assertFalse(feed(detector, 2_000, 200))
        assertEquals(200.0, detector.noiseFloor, 5.0)
        assertEquals(500.0, detector.currentThreshold, 15.0)

        // A noise burst at 400 would have passed the fixed 350 threshold; now it is not speech.
        assertFalse(feed(detector, 500, 400))
        assertEquals(0L, detector.speechMs)
        assertFalse(detector.hasSpeech)

        // Real speech still clears the adaptive threshold.
        assertFalse(feed(detector, 500, 2_500))
        assertEquals(500L, detector.speechMs)

        // And the ambient noise afterwards counts as silence, so the endpoint still fires
        // instead of the hum resetting the timer forever.
        assertFalse(feed(detector, 1_700, 400))
        assertTrue(feed(detector, 100, 400))
        assertEquals(EnergyVad.EndpointReason.TRAILING_SILENCE, detector.endpointReason)
    }

    @Test fun adaptiveThresholdIsCapped() {
        val detector = EnergyVad.AutoStopDetector(
            energyThreshold = 350.0, trailingSilenceMs = 1_800, minSpeechMs = 300
        )
        // A slowly rising room: each stage is silence under the threshold the previous stage set,
        // so the floor chases it up — but the threshold must stop at 6x the base.
        feed(detector, 2_000, 300)
        feed(detector, 2_000, 700)
        feed(detector, 2_000, 1_700)
        assertTrue(detector.noiseFloor > 1_000.0)
        assertEquals(350.0 * 6.0, detector.currentThreshold, 1e-9)
        // Loud speech is still heard above the cap.
        assertFalse(feed(detector, 500, 2_500))
        assertEquals(500L, detector.speechMs)
    }

    @Test fun silenceGuardKeepsPreRollAndHangoverTail() {
        // 1 s silence + 0.5 s speech + 1.5 s silence at 16 kHz.
        val samples = ShortArray(48_000)
        for (i in 16_000 until 24_000) samples[i] = 2_500

        val eval = SilenceGuard.evaluate(samples)
        assertTrue(eval.hasSpeech)
        // 350 ms pre-roll (5_600) + 0.5 s speech (8_000) + 350 ms padding + 300 ms hangover (10_400).
        assertEquals(5_600 + 8_000 + 10_400, eval.trimmedSamples.size)
        assertEquals(350, SilenceGuard.DEFAULT_PADDING_MS)
        assertEquals(300, SilenceGuard.DEFAULT_HANGOVER_MS)

        // EnergyVad.trimSilence follows the same pre-roll/hangover defaults.
        assertEquals(eval.trimmedSamples.size, EnergyVad.trimSilence(samples).size)

        // Explicit padding/hangover are honoured exactly.
        val tight = SilenceGuard.evaluate(samples, paddingMs = 100, hangoverMs = 0)
        assertEquals(1_600 + 8_000 + 1_600, tight.trimmedSamples.size)
    }

    @Test fun softClipIsLinearBelowKneeAndCompressesAbove() {
        assertEquals(1_000.toShort(), AudioTuning.softClip(1_000.0))
        assertEquals((-1_000).toShort(), AudioTuning.softClip(-1_000.0))
        assertEquals(0.toShort(), AudioTuning.softClip(0.0))

        // At full scale the output is compressed below the rail instead of flat-topping on it.
        val atFullScale = AudioTuning.softClip(32_768.0).toInt()
        assertTrue(atFullScale in 30_000 until Short.MAX_VALUE.toInt())
        assertEquals(-atFullScale, AudioTuning.softClip(-32_768.0).toInt())

        // Monotonic across the knee, saturating only for truly extreme values.
        var previous = Int.MIN_VALUE
        for (v in listOf(0, 10_000, 20_000, 27_852, 30_000, 32_768, 36_000, 40_000, 42_598)) {
            val out = AudioTuning.softClip(v.toDouble()).toInt()
            assertTrue("softClip($v)=$out not above $previous", out > previous)
            previous = out
        }
        assertEquals(Short.MAX_VALUE, AudioTuning.softClip(60_000.0))
        assertEquals(Short.MIN_VALUE, AudioTuning.softClip(-60_000.0))
    }

    @Test fun gainSoftClipsInsteadOfHardClipping() {
        // 4x gain: hard clipping would pin all three to the rail; soft clip keeps them distinct.
        val samples = shortArrayOf(9_000, 10_000, 11_000)
        AudioTuning(400, 50).applyGain(samples)
        assertTrue(samples[0] < samples[1])
        assertTrue(samples[1] < samples[2])
        assertTrue(samples[0] < Short.MAX_VALUE)
        // Quiet samples under gain stay exactly linear.
        val quiet = shortArrayOf(1_000, -1_000)
        AudioTuning(300, 50).applyGain(quiet)
        assertEquals(listOf<Short>(3_000, -3_000), quiet.toList())
    }

    @Test fun finalBeamIsWiderThanLiveBeam() {
        assertEquals(5, TinyAsrTranscriber.FINAL_BEAM)
        assertEquals(3, TinyAsrTranscriber.LIVE_BEAM)
        assertTrue(TinyAsrTranscriber.FINAL_BEAM > TinyAsrTranscriber.LIVE_BEAM)
    }
}

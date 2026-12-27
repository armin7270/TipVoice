package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.AudioNormalize
import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.1.37 regression: Armin's 0.1.36 device log (Xiaomi, on-device Persian) —
 * noise floor 25-36, initialRms 12-13, quiet speech far under the fixed 350
 * bar, take peak 0.215, result NoSpeech / blank-on-speech. Constant-amplitude
 * chunks, so RMS equals the amplitude.
 */
class QuietSpeechTest {

    private fun chunk(ms: Int, amplitude: Int): ShortArray =
        ShortArray(ms * 16) { amplitude.toShort() }

    private fun feed(detector: EnergyVad.AutoStopDetector, totalMs: Int, amplitude: Int): Boolean {
        var stopped = false
        var fed = 0
        while (fed < totalMs) {
            stopped = detector.processChunk(chunk(20, amplitude))
            fed += 20
        }
        return stopped
    }

    @Test fun quietSpeechAboveMeasuredFloorCountsAsSpeechAndEndpoints() {
        val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        // Room tone at the logged floor, then quiet speech RMS 100 (well under old 350 bar).
        assertFalse(feed(detector, 1_000, 30))
        assertTrue("bar=${detector.currentThreshold}", detector.currentThreshold in 60.0..100.0)
        assertFalse(feed(detector, 1_000, 100))
        assertTrue(detector.hasSpeech)
        assertTrue(detector.speechMs >= 900L)
        // Back to room tone: endpoint fires on the configured silence.
        assertFalse(feed(detector, 1_400, 30))
        assertTrue(feed(detector, 200, 30))
        assertEquals(EnergyVad.EndpointReason.TRAILING_SILENCE, detector.endpointReason)
    }

    @Test fun quietSpeechRms60To200AllDetected() {
        for (speechRms in listOf(70, 120, 200)) {
            val detector = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
            feed(detector, 1_000, 25)
            feed(detector, 800, speechRms)
            assertTrue("rms=$speechRms speechMs=${detector.speechMs}", detector.hasSpeech)
        }
    }

    @Test fun pureSilenceAndRoomToneStayNoSpeech() {
        val silent = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(silent, 5_000, 0))
        assertFalse(silent.hasSpeech)
        assertEquals(0L, silent.speechMs)

        val roomTone = EnergyVad.AutoStopDetector(trailingSilenceMs = 1_500, minSpeechMs = 300)
        assertFalse(feed(roomTone, 5_000, 30))
        assertFalse(roomTone.hasSpeech)

        assertFalse(SilenceGuard.evaluate(ShortArray(16_000 * 2)).hasSpeech)
        assertFalse(SilenceGuard.evaluate(ShortArray(16_000 * 2) { 30 }).hasSpeech)
    }

    @Test fun silenceGuardKeepsQuietTake() {
        // 0.5 s room tone (30) + 1 s quiet speech (100) + 0.5 s room tone.
        val samples = ShortArray(32_000) { 30 }
        for (i in 8_000 until 24_000) samples[i] = 100
        val eval = SilenceGuard.evaluate(samples)
        assertTrue("bar=${eval.effectiveThreshold} speechMs=${eval.speechDurationMs}", eval.hasSpeech)
        assertTrue(eval.speechDurationMs >= 900)
        assertTrue(eval.effectiveThreshold in 60.0..100.0)
        assertTrue(eval.trimmedSamples.isNotEmpty())
    }

    @Test fun normalizeLiftsLoggedPeakTowardTargetWithCap() {
        // Peak 0.215 like the device log (amplitude ~7045), speech-like body.
        val samples = ShortArray(16_000) { 1_000 }
        samples[100] = 7_045
        val normalized = AudioNormalize.normalizePeak(samples)
        assertEquals(0.215, normalized.peakBefore, 0.001)
        assertTrue("gain=${normalized.gain}", normalized.gain in 3.0..4.0)
        assertEquals(0.7, AudioNormalize.peak(normalized.samples), 0.02)

        // Silence and healthy audio are never amplified.
        assertEquals(1.0, AudioNormalize.normalizePeak(ShortArray(16_000)).gain, 1e-9)
        assertEquals(1.0, AudioNormalize.normalizePeak(ShortArray(16_000) { 20_000 }).gain, 1e-9)
    }

    @Test fun adaptiveGainRisesSlowlyAndReleasesInstantly() {
        val gain = AudioNormalize.AdaptiveGain()
        // Quiet chunks (peak 2000): gain climbs but never past the cap.
        repeat(100) { gain.process(ShortArray(800) { 2_000 }, 800) }
        assertTrue("gain=${gain.gain}", gain.gain in 2.5..AudioNormalize.MAX_GAIN)
        // One loud chunk releases it at once so nothing clips through stale gain.
        gain.process(ShortArray(800) { 30_000 }, 800)
        assertEquals(1.0, gain.gain, 0.05)
    }
}

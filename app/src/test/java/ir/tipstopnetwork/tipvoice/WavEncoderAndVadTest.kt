package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavEncoderAndVadTest {

    @Test
    fun createSilenceWav_producesValid16kHzMonoPcm16Header() {
        val wav = WavEncoder.createSilenceWav(durationMs = 1_000)
        // 44-byte header + 16000 samples * 2 bytes
        assertEquals(44 + 32_000, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))

        val header = ByteBuffer.wrap(wav, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1.toShort(), header.getShort(20)) // PCM
        assertEquals(1.toShort(), header.getShort(22)) // Mono
        assertEquals(16_000, header.getInt(24))        // 16 kHz
        assertEquals(16.toShort(), header.getShort(34)) // 16-bit
        assertEquals(32_000, header.getInt(40))        // data size
    }

    @Test
    fun trimSilence_trimsLeadingAndTrailingSilenceAndReturnsEmptyForPureSilence() {
        val pureSilence = ShortArray(16_000)
        assertEquals(0, EnergyVad.trimSilence(pureSilence).size)

        // 1s silence + 0.5s speech + 1s silence at 16 kHz
        val samples = ShortArray(40_000)
        for (i in 16_000 until 24_000) {
            samples[i] = 2_000
        }
        val trimmed = EnergyVad.trimSilence(samples, paddingMs = 100)
        assertTrue(trimmed.size < samples.size)
        assertTrue(trimmed.size >= 8_000)
    }

    @Test
    fun autoStopDetector_triggersAfterSpeechFollowedByTrailingSilence() {
        val detector = EnergyVad.AutoStopDetector(
            sampleRate = 16_000,
            energyThreshold = 350.0,
            trailingSilenceMs = 400,
            minSpeechMs = 200
        )
        val silentChunk = ShortArray(1_600) // 100 ms
        val loudChunk = ShortArray(1_600) { 2_500 }

        // Initial silence should not stop
        assertFalse(detector.processChunk(silentChunk))
        // 200 ms of speech
        assertFalse(detector.processChunk(loudChunk))
        assertFalse(detector.processChunk(loudChunk))
        // 300 ms of trailing silence -> not yet
        assertFalse(detector.processChunk(silentChunk))
        assertFalse(detector.processChunk(silentChunk))
        assertFalse(detector.processChunk(silentChunk))
        // 400 ms of trailing silence -> triggers auto-stop
        assertTrue(detector.processChunk(silentChunk))
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import ir.tipstopnetwork.tipvoice.audio.EnergyVad
import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import kotlin.math.sqrt

/**
 * Speculative whole-decode during the trailing silence (0.1.33).
 *
 * Root cause of speechEndToInsertMs=4120 on Armin's 0.1.32 log: the final
 * whole-decode (finalPassMs=1397) only started after the endpoint silence
 * had fully elapsed, so silence wait + decode + insert stacked serially.
 * The decode itself cannot get much faster (FINAL_BEAM=5 accuracy, and
 * parallel segment decode contended: segments 1002+1067+342 ms in parallel
 * vs ~463+494+593 ms serial on the previous log; tinyasr's own threads
 * already split each pass and only one parallel step runs at a time).
 * But the trailing silence is idle time: once speech has been silent for
 * [SILENCE_TRIGGER_MS], the take is very likely finished, so the exact
 * same whole-decode (same trimmed audio, same FINAL_BEAM) runs then and
 * overlaps the remaining silence wait. If speech resumes, the result is
 * discarded by generation and the final pass decodes fresh — the inserted
 * text is still always the whole-decode of the final trimmed take, proven
 * by an exact audio match before a cached result is used.
 *
 * Pure parts (trigger, trim, match) live here and are unit-tested; the
 * engine owns the threads and the native calls.
 */
object SpeculativeDecode {

    /** Trailing silence after which the speculative decode starts. */
    const val SILENCE_TRIGGER_MS = 700L

    /** Short takes decode fast anyway; only speculate when it can save real time. */
    const val MIN_SPEECH_MS = 3_000L

    /** Speech RMS bar in float PCM (the 350 default threshold / 32768). */
    const val SPEECH_RMS_FLOAT = 350.0 / 32768.0

    fun shouldStart(speechMs: Long, silenceMs: Long, alreadyStartedForThisSilence: Boolean): Boolean =
        !alreadyStartedForThisSilence && speechMs >= MIN_SPEECH_MS && silenceMs >= SILENCE_TRIGGER_MS

    fun chunkRms(pcm: FloatArray): Double {
        if (pcm.isEmpty()) return 0.0
        var sum = 0.0
        for (v in pcm) sum += v.toDouble() * v.toDouble()
        return sqrt(sum / pcm.size)
    }

    fun isSpeechChunk(pcm: FloatArray): Boolean = chunkRms(pcm) >= SPEECH_RMS_FLOAT

    /**
     * Float twin of [SilenceGuard.evaluate]'s trim (same frames, sustained
     * runs, soft threshold, padding and hangover), so the speculative audio
     * is byte-for-byte the audio the final pass would decode. Any mismatch
     * is a cache miss, never a wrong transcript.
     */
    fun trimFloats(
        samples: FloatArray,
        sampleRate: Int = 16_000,
        energyThreshold: Double = EnergyVad.DEFAULT_ENERGY_THRESHOLD,
        paddingMs: Int = SilenceGuard.DEFAULT_PADDING_MS,
        hangoverMs: Int = SilenceGuard.DEFAULT_HANGOVER_MS,
    ): FloatArray {
        if (samples.isEmpty()) return samples
        val frameSize = ((sampleRate * EnergyVad.DEFAULT_FRAME_MS) / 1_000).coerceAtLeast(1)
        val totalFrames = (samples.size + frameSize - 1) / frameSize
        val loudFloat = energyThreshold / 32768.0
        val softFloat = loudFloat * SilenceGuard.SOFT_THRESHOLD_FACTOR
        var firstSpeechFrame = -1
        var lastSpeechFrame = -1
        var firstSustainedFrame = -1
        var lastSustainedFrame = -1
        var runStart = -1
        var runLength = 0
        for (frame in 0 until totalFrames) {
            val start = frame * frameSize
            val len = (samples.size - start).coerceAtMost(frameSize)
            var sum = 0.0
            for (i in start until start + len) sum += samples[i].toDouble() * samples[i].toDouble()
            val rms = if (len > 0) sqrt(sum / len) else 0.0
            if (rms >= loudFloat) {
                if (firstSpeechFrame == -1) firstSpeechFrame = frame
                lastSpeechFrame = frame
            }
            if (rms >= softFloat) {
                if (runLength == 0) runStart = frame
                runLength++
                if (runLength >= SilenceGuard.SUSTAINED_RUN_FRAMES) {
                    if (firstSustainedFrame == -1) firstSustainedFrame = runStart
                    lastSustainedFrame = frame
                }
            } else {
                runLength = 0
            }
        }
        if (firstSustainedFrame != -1 && firstSpeechFrame != -1) {
            firstSpeechFrame = firstSustainedFrame
            lastSpeechFrame = lastSustainedFrame
        }
        if (firstSpeechFrame == -1) return FloatArray(0)
        val preRollSamples = (sampleRate * paddingMs.coerceAtLeast(0)) / 1_000
        val tailSamples =
            (sampleRate * (paddingMs.coerceAtLeast(0) + hangoverMs.coerceAtLeast(0))) / 1_000
        val startSample = (firstSpeechFrame * frameSize - preRollSamples).coerceAtLeast(0)
        val endSample = (((lastSpeechFrame + 1) * frameSize) + tailSamples).coerceAtMost(samples.size)
        return samples.copyOfRange(startSample, endSample)
    }

    /** Exact-match gate: a cached decode is used only for identical audio. */
    fun matches(cachedTrimmed: FloatArray, finalTrimmed: FloatArray): Boolean =
        cachedTrimmed.size == finalTrimmed.size && cachedTrimmed.contentEquals(finalTrimmed)
}

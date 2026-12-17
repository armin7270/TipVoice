package ir.tipstopnetwork.tipvoice.audio

import kotlin.math.sqrt

object EnergyVad {
    const val DEFAULT_ENERGY_THRESHOLD = 350.0
    const val DEFAULT_FRAME_MS = 20

    fun computeRms(samples: ShortArray, offset: Int = 0, length: Int = samples.size): Double {
        if (length <= 0 || offset >= samples.size) return 0.0
        val end = (offset + length).coerceAtMost(samples.size)
        var sumSquares = 0.0
        for (i in offset until end) {
            val s = samples[i].toDouble()
            sumSquares += s * s
        }
        val count = end - offset
        return if (count > 0) sqrt(sumSquares / count) else 0.0
    }

    fun trimSilence(
        samples: ShortArray,
        sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        energyThreshold: Double = DEFAULT_ENERGY_THRESHOLD,
        paddingMs: Int = 200
    ): ShortArray {
        if (samples.isEmpty()) return samples
        val frameSize = ((sampleRate * DEFAULT_FRAME_MS) / 1000).coerceAtLeast(1)
        val totalFrames = (samples.size + frameSize - 1) / frameSize

        var firstSpeechFrame = -1
        var lastSpeechFrame = -1

        for (frame in 0 until totalFrames) {
            val start = frame * frameSize
            val len = (samples.size - start).coerceAtMost(frameSize)
            if (computeRms(samples, start, len) >= energyThreshold) {
                if (firstSpeechFrame == -1) firstSpeechFrame = frame
                lastSpeechFrame = frame
            }
        }

        if (firstSpeechFrame == -1) return ShortArray(0)

        val paddingSamples = (sampleRate * paddingMs) / 1000
        val startSample = (firstSpeechFrame * frameSize - paddingSamples).coerceAtLeast(0)
        val endSample = (((lastSpeechFrame + 1) * frameSize) + paddingSamples).coerceAtMost(samples.size)
        return samples.copyOfRange(startSample, endSample)
    }

    class AutoStopDetector(
        private val sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        private val energyThreshold: Double = DEFAULT_ENERGY_THRESHOLD,
        private val trailingSilenceMs: Int = 1_800,
        private val minSpeechMs: Int = 300
    ) {
        private var speechSamples = 0
        private var silentSamplesAfterSpeech = 0

        fun processChunk(samples: ShortArray, length: Int = samples.size): Boolean {
            if (length <= 0) return false
            val rms = computeRms(samples, 0, length)
            val minSpeechSamples = (sampleRate * minSpeechMs) / 1000
            val trailingSilenceSamples = (sampleRate * trailingSilenceMs) / 1000

            if (rms >= energyThreshold) {
                speechSamples += length
                silentSamplesAfterSpeech = 0
            } else if (speechSamples >= minSpeechSamples) {
                silentSamplesAfterSpeech += length
                if (silentSamplesAfterSpeech >= trailingSilenceSamples) {
                    return true
                }
            }
            return false
        }

        fun reset() {
            speechSamples = 0
            silentSamplesAfterSpeech = 0
        }
    }
}

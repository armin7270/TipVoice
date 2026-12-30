package ir.tipstopnetwork.tipvoice.audio

import kotlin.math.abs

/**
 * Quiet-voice level rescue (0.1.37).
 *
 * Armin's 0.1.36 device log: microphone signal reached the app very quiet
 * (initialRms 12-13, noise floor 25-36, take peak 0.215) and the on-device
 * recogniser returned blank-on-speech. Two bounded, pure stages lift such
 * takes without pumping silence into hallucinations:
 *
 * - [AdaptiveGain] in the recorder: gain rises slowly toward a healthy peak
 *   and falls instantly when a loud chunk arrives, capped at [MAX_GAIN].
 *   Applied before VAD, live preview and the recorded buffer alike.
 * - [normalizePeak] on the trimmed take before the final decode: only when
 *   the peak is low but real (silence is never amplified — SilenceGuard has
 *   already required sustained speech), gain toward [TARGET_PEAK], capped,
 *   through the existing soft clipper so nothing flat-tops.
 */
object AudioNormalize {
    const val MAX_GAIN = 3.0
    const val TARGET_PEAK = 0.7
    const val MIN_PEAK_TO_NORMALIZE = 0.02
    /** At/above this peak the take is healthy and is never amplified. */
    const val HEALTHY_PEAK = 0.5
    const val MAX_NORMALIZE_GAIN = 4.0

    /** Peak of [samples] as a fraction of full scale (0..1). */
    fun peak(samples: ShortArray): Double {
        var peakAbs = 0
        for (sample in samples) {
            val a = abs(sample.toInt())
            if (a > peakAbs) peakAbs = a
        }
        return peakAbs / 32768.0
    }

    data class Normalized(val samples: ShortArray, val gain: Double, val peakBefore: Double)

    /**
     * Returns a gained copy when [samples] peak below [TARGET_PEAK] but above
     * [MIN_PEAK_TO_NORMALIZE]; otherwise the input unchanged with gain 1.
     */
    fun normalizePeak(samples: ShortArray): Normalized {
        val peakBefore = peak(samples)
        if (peakBefore < MIN_PEAK_TO_NORMALIZE || peakBefore >= HEALTHY_PEAK) {
            return Normalized(samples, 1.0, peakBefore)
        }
        val gain = (TARGET_PEAK / peakBefore).coerceAtMost(MAX_NORMALIZE_GAIN)
        val out = ShortArray(samples.size) { i ->
            AudioTuning.softClip(samples[i] * gain)
        }
        return Normalized(out, gain, peakBefore)
    }

    /**
     * Streaming gain for the recorder thread. Not thread-safe; one per take.
     * Slow attack upward (silence between words is not pumped), instant
     * release downward (a loud syllable never clips through stale gain).
     */
    class AdaptiveGain(
        private val targetPeakAbs: Double = 16_384.0,
        private val maxGain: Double = MAX_GAIN,
    ) {
        var gain: Double = 1.0
            private set

        /** Applies the current gain to [chunk] in place, then adapts from its raw peak. */
        fun process(chunk: ShortArray, count: Int) {
            val n = count.coerceIn(0, chunk.size)
            if (n <= 0) return
            var peakAbs = 0
            for (i in 0 until n) {
                val a = abs(chunk[i].toInt())
                if (a > peakAbs) peakAbs = a
            }
            if (gain != 1.0) {
                for (i in 0 until n) {
                    chunk[i] = AudioTuning.softClip(chunk[i] * gain)
                }
            }
            if (peakAbs <= 0) return
            val desired = (targetPeakAbs / peakAbs).coerceIn(1.0, maxGain)
            gain = if (desired < gain) {
                desired
            } else {
                gain + (desired - gain) * RISE_ALPHA
            }
        }

        companion object {
            /** Per-50 ms-chunk rise weight: full rescue takes about a second of quiet speech. */
            const val RISE_ALPHA = 0.08
        }
    }
}

package ir.tipstopnetwork.tipvoice.audio

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Input gain and voice-detection sensitivity, so quiet speakers are not cut off.
 * Gain is applied to the recorded samples; sensitivity moves the speech threshold (higher = picks up quieter speech).
 */
data class AudioTuning(
    val gainPercent: Int = DEFAULT_GAIN,
    val sensitivityPercent: Int = DEFAULT_SENSITIVITY,
) {
    fun sanitized() = AudioTuning(gainPercent.coerceIn(MIN_GAIN, MAX_GAIN), sensitivityPercent.coerceIn(0, 100))

    private val gainFactor: Float get() = sanitized().gainPercent / 100f

    /** RMS threshold: 350 at the default (50), halving every 12.5 steps up and doubling every 12.5 down. */
    val energyThreshold: Double
        get() = EnergyVad.DEFAULT_ENERGY_THRESHOLD * Math.pow(2.0, (DEFAULT_SENSITIVITY - sanitized().sensitivityPercent) / 25.0)

    /**
     * Applies the gain in place through a soft clipper instead of hard clipping: samples below the knee
     * scale linearly, louder ones are compressed smoothly towards full scale, so a loud syllable under
     * high gain rounds off instead of flat-topping into distortion that hurts recognition.
     */
    fun applyGain(samples: ShortArray, count: Int = samples.size) {
        val g = gainFactor
        if (g == 1f) return
        for (i in 0 until count.coerceAtMost(samples.size)) {
            samples[i] = softClip(samples[i] * g.toDouble())
        }
    }

    companion object {
        const val DEFAULT_GAIN = 100
        const val MIN_GAIN = 100
        const val MAX_GAIN = 400
        const val DEFAULT_SENSITIVITY = 50

        /** Fraction of full scale where soft compression starts; below it the gain is exactly linear. */
        const val SOFT_CLIP_KNEE = 0.85

        /** Fraction of full scale (after gain) at which the output reaches full scale and saturates. */
        const val SOFT_CLIP_SATURATION = 1.3

        private const val FULL_SCALE = 32768.0

        /**
         * Soft-clips one already-gained sample value to 16-bit range.
         *
         * Cubic (Hermite) knee between [SOFT_CLIP_KNEE] and [SOFT_CLIP_SATURATION] of full scale with
         * unit slope at the knee and zero slope at saturation, so the curve is monotonic, joins the
         * linear region without a kink, and only truly extreme values reach [Short.MAX_VALUE] /
         * [Short.MIN_VALUE]. Values below the knee pass through unchanged (rounded).
         */
        fun softClip(scaledSample: Double): Short {
            if (scaledSample.isNaN()) return 0
            val x = abs(scaledSample) / FULL_SCALE
            val y = when {
                x <= SOFT_CLIP_KNEE -> x
                x >= SOFT_CLIP_SATURATION -> 1.0
                else -> {
                    val d = SOFT_CLIP_SATURATION - SOFT_CLIP_KNEE
                    val t = (x - SOFT_CLIP_KNEE) / d
                    // h(0)=0, h'(0)=1, h(1)=(1-knee)/d, h'(1)=0 for the chosen knee/saturation.
                    val r = (1.0 - SOFT_CLIP_KNEE) / d
                    val b = 3.0 * r - 2.0
                    val c = 1.0 - 2.0 * r
                    SOFT_CLIP_KNEE + d * (t + b * t * t + c * t * t * t)
                }
            }
            val magnitude = (y * FULL_SCALE).roundToInt()
            return if (scaledSample.sign < 0) {
                (-magnitude).coerceAtLeast(Short.MIN_VALUE.toInt()).toShort()
            } else {
                magnitude.coerceAtMost(Short.MAX_VALUE.toInt()).toShort()
            }
        }
    }
}

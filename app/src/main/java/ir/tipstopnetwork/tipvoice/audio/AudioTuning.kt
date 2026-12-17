package ir.tipstopnetwork.tipvoice.audio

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

    /** Applies the gain in place with clipping. */
    fun applyGain(samples: ShortArray, count: Int = samples.size) {
        val g = gainFactor
        if (g == 1f) return
        for (i in 0 until count.coerceAtMost(samples.size)) {
            samples[i] = (samples[i] * g).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    companion object {
        const val DEFAULT_GAIN = 100
        const val MIN_GAIN = 100
        const val MAX_GAIN = 400
        const val DEFAULT_SENSITIVITY = 50
    }
}

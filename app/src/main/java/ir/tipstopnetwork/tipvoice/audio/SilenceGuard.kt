package ir.tipstopnetwork.tipvoice.audio

/**
 * Prevents Whisper hallucinations on silence (SPEC.md "Silence guard"):
 * - Never sends audio unless VAD detects speech above [energyThreshold].
 * - Requires at least [minSpeechDurationMs] (~300 ms) of detected speech.
 * - Trims leading and trailing silence, but keeps a generous pre-roll before the first speech frame and
 *   a hangover tail after the last one, so a soft word onset or a fading word ending is never clipped
 *   by the cut (the recorder keeps the whole take; this trim is where the pre-roll is preserved).
 */
data class VadEvaluation(
    val hasSpeech: Boolean,
    val speechDurationMs: Int,
    val trimmedSamples: ShortArray
)

object SilenceGuard {
    const val MIN_SPEECH_DURATION_MS = 300

    /** Pre-roll kept before the first speech frame (and the base tail after the last one). */
    const val DEFAULT_PADDING_MS = EnergyVad.DEFAULT_PADDING_MS

    /** Extra tail kept after the last speech frame, on top of [DEFAULT_PADDING_MS]. */
    const val DEFAULT_HANGOVER_MS = EnergyVad.DEFAULT_HANGOVER_MS

    fun evaluate(
        samples: ShortArray,
        sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        energyThreshold: Double = EnergyVad.DEFAULT_ENERGY_THRESHOLD,
        minSpeechDurationMs: Int = MIN_SPEECH_DURATION_MS,
        paddingMs: Int = DEFAULT_PADDING_MS,
        hangoverMs: Int = DEFAULT_HANGOVER_MS
    ): VadEvaluation {
        if (samples.isEmpty()) {
            return VadEvaluation(hasSpeech = false, speechDurationMs = 0, trimmedSamples = ShortArray(0))
        }

        val frameMs = EnergyVad.DEFAULT_FRAME_MS
        val frameSize = ((sampleRate * frameMs) / 1_000).coerceAtLeast(1)
        val totalFrames = (samples.size + frameSize - 1) / frameSize

        var firstSpeechFrame = -1
        var lastSpeechFrame = -1
        var speechFrames = 0

        for (frame in 0 until totalFrames) {
            val start = frame * frameSize
            val len = (samples.size - start).coerceAtMost(frameSize)
            if (EnergyVad.computeRms(samples, start, len) >= energyThreshold) {
                if (firstSpeechFrame == -1) firstSpeechFrame = frame
                lastSpeechFrame = frame
                speechFrames++
            }
        }

        val speechDurationMs = speechFrames * frameMs
        if (firstSpeechFrame == -1 || speechDurationMs < minSpeechDurationMs) {
            return VadEvaluation(
                hasSpeech = false,
                speechDurationMs = speechDurationMs,
                trimmedSamples = ShortArray(0)
            )
        }

        val preRollSamples = (sampleRate * paddingMs.coerceAtLeast(0)) / 1_000
        val tailSamples =
            (sampleRate * (paddingMs.coerceAtLeast(0) + hangoverMs.coerceAtLeast(0))) / 1_000
        val startSample = (firstSpeechFrame * frameSize - preRollSamples).coerceAtLeast(0)
        val endSample = (((lastSpeechFrame + 1) * frameSize) + tailSamples).coerceAtMost(samples.size)

        return VadEvaluation(
            hasSpeech = true,
            speechDurationMs = speechDurationMs,
            trimmedSamples = samples.copyOfRange(startSample, endSample)
        )
    }

    fun shouldDropResult(
        speechDurationMs: Int,
        minSpeechDurationMs: Int = MIN_SPEECH_DURATION_MS
    ): Boolean = speechDurationMs < minSpeechDurationMs
}

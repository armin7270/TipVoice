package ir.tipstopnetwork.tipvoice.audio

import kotlin.math.sqrt

/**
 * Energy voice-activity detection for the dictation pipeline (Telegram-style endpointing).
 *
 * This is the cheap, always-on gate in front of the real recogniser (tinyasr runs its own Silero VAD
 * internally): it decides when a recording may auto-stop and how much silence may be trimmed, never what
 * was said. Three ideas keep it from cutting people off or from never stopping in a noisy room:
 *
 * - **Adaptive threshold.** While the input is silence, an exponential moving average tracks the ambient
 *   noise floor; speech must then clear `max(baseThreshold, noiseFloor * noiseFactor)`. A fan or street
 *   hum that sits under the fixed base threshold therefore raises the bar instead of repeatedly resetting
 *   the endpoint timer, while a quiet room keeps the plain base threshold.
 * - **Hangover.** For [AutoStopDetector.hangoverMs] after the last above-threshold frame the detector
 *   still reports "in speech", bridging the short energy dips inside a word/sentence (a soft word ending,
 *   a breath) so they are not treated as the end of the utterance. The hangover window is *inside* the
 *   trailing-silence endpoint budget, so the total silence before auto-stop stays exactly the configured
 *   [AutoStopDetector.trailingSilenceMs].
 * - **Pre-roll / tail padding.** Trimming keeps [DEFAULT_PADDING_MS] before the first speech frame and
 *   padding + [DEFAULT_HANGOVER_MS] after the last one, so soft onsets and word tails survive the cut.
 */
object EnergyVad {
    const val DEFAULT_ENERGY_THRESHOLD = 350.0
    const val DEFAULT_FRAME_MS = 20

    /** Silence kept before the first speech frame when trimming (pre-roll for soft onsets). */
    const val DEFAULT_PADDING_MS = 350

    /** Extra tail kept after the last speech frame when trimming, on top of the padding. */
    const val DEFAULT_HANGOVER_MS = 300

    /**
     * Default continuous silence (hangover included) after speech that ends a recording and
     * auto-inserts. 1.5 s: a short mid-sentence pause (breath, thinking beat) does not cut the
     * dictation, and the user is not left waiting after the sentence ends. Device log 0.1.1
     * showed the old 1.8 s endpoint plus final pass felt like a long wait before insertion.
     */
    const val DEFAULT_TRAILING_SILENCE_MS = 1_500

    /** Speech must exceed the ambient noise floor by this factor once the floor is known. */
    const val DEFAULT_NOISE_FACTOR = 2.5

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

    /**
     * Trims leading/trailing silence, keeping [paddingMs] of pre-roll before the first speech frame and
     * [paddingMs] + [hangoverMs] after the last one. Returns an empty array when nothing clears
     * [energyThreshold].
     */
    fun trimSilence(
        samples: ShortArray,
        sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        energyThreshold: Double = DEFAULT_ENERGY_THRESHOLD,
        paddingMs: Int = DEFAULT_PADDING_MS,
        hangoverMs: Int = DEFAULT_HANGOVER_MS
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

        val preRollSamples = (sampleRate * paddingMs.coerceAtLeast(0)) / 1000
        val tailSamples = (sampleRate * (paddingMs.coerceAtLeast(0) + hangoverMs.coerceAtLeast(0))) / 1000
        val startSample = (firstSpeechFrame * frameSize - preRollSamples).coerceAtLeast(0)
        val endSample = (((lastSpeechFrame + 1) * frameSize) + tailSamples).coerceAtMost(samples.size)
        return samples.copyOfRange(startSample, endSample)
    }

    /** Why [AutoStopDetector] ended (or has not ended) the recording. */
    enum class EndpointReason {
        /** No endpoint yet: still recording, or speech never reached the minimum. */
        NONE,

        /** At least the minimum speech was heard, then the configured trailing silence. */
        TRAILING_SILENCE
    }

    /** Point-in-time VAD statistics; counts and levels only, safe to log. */
    data class VadStats(
        val speechMs: Long,
        val silenceMs: Long,
        val noiseFloor: Double,
        val threshold: Double,
        val endpointReason: EndpointReason,
        /** Continuous silence run that ended the recording (not cumulative silence). */
        val trailingSilenceActualMs: Long = 0,
        /** Real wait from the end of the last confirmed speech frame to the endpoint. */
        val lastSpeechToStopMs: Long = 0,
        /** Isolated above-threshold blips during trailing silence that did not reset the endpoint. */
        val blipsIgnored: Int = 0
    )

    /**
     * Streaming endpoint detector: feed it the recording chunks, it returns `true` once the speaker has
     * said at least [minSpeechMs] of speech and then stayed silent for [trailingSilenceMs] (the endpoint
     * silence, configurable here). A shorter pause mid-sentence never ends the recording: any new speech
     * frame resets the silence run, and dips shorter than [hangoverMs] do not even leave the speech state.
     *
     * Chunks are analysed in [DEFAULT_FRAME_MS] frames regardless of the chunk size the recorder delivers.
     * Not thread-safe; drive it from the recording thread.
     *
     * @param energyThreshold base RMS threshold (from the user's sensitivity setting); the effective
     *   threshold is `max(energyThreshold, noiseFloor * noiseFactor)`, capped at
     *   `energyThreshold * MAX_THRESHOLD_MULTIPLE` so a contaminated floor can never lock speech out.
     * @param noiseEmaAlpha per-frame weight of the newest silence frame in the noise-floor average.
     */
    class AutoStopDetector(
        private val sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        private val energyThreshold: Double = DEFAULT_ENERGY_THRESHOLD,
        private val trailingSilenceMs: Int = DEFAULT_TRAILING_SILENCE_MS,
        private val minSpeechMs: Int = 300,
        val hangoverMs: Int = DEFAULT_HANGOVER_MS,
        private val noiseFactor: Double = DEFAULT_NOISE_FACTOR,
        private val noiseEmaAlpha: Double = DEFAULT_NOISE_EMA_ALPHA
    ) {
        private var speechSamples = 0L
        private var silenceSamples = 0L
        private var silentSamplesAfterSpeech = 0L
        private var hangoverSamplesLeft = 0L
        private var totalSamples = 0L
        private var lastSpeechEndSample = 0L
        private var pendingBlipSamples = 0L
        private var blipsIgnored = 0
        private var lastRms = 0.0

        /** Ambient noise floor (RMS), learned from silence frames only. 0 until silence is heard. */
        var noiseFloor: Double = 0.0
            private set

        /** Effective RMS threshold right now: `max(base, noiseFloor * noiseFactor)`, capped. */
        val currentThreshold: Double
            get() = maxOf(energyThreshold, noiseFloor * noiseFactor)
                .coerceAtMost(energyThreshold * MAX_THRESHOLD_MULTIPLE)

        /** Above-threshold speech heard so far (hangover frames are not counted as speech). */
        val speechMs: Long get() = samplesToMs(speechSamples)

        /** Below-threshold audio heard so far, leading silence included. */
        val silenceMs: Long get() = samplesToMs(silenceSamples)

        /** Continuous silence since the last speech frame; resets on any speech frame. */
        val currentSilenceMs: Long get() = samplesToMs(silentSamplesAfterSpeech)

        /** True while speaking and for [hangoverMs] after the last speech frame. */
        val isInSpeech: Boolean get() = hangoverSamplesLeft > 0

        /** True once at least [minSpeechMs] of real speech has been heard (endpoint is armed). */
        val hasSpeech: Boolean get() = speechMs >= minSpeechMs

        var endpointReason: EndpointReason = EndpointReason.NONE
            private set

        val stats: VadStats
            get() = VadStats(
                speechMs = speechMs,
                silenceMs = silenceMs,
                noiseFloor = noiseFloor,
                threshold = currentThreshold,
                endpointReason = endpointReason,
                trailingSilenceActualMs = currentSilenceMs,
                lastSpeechToStopMs = if (lastSpeechEndSample > 0) {
                    samplesToMs((totalSamples - lastSpeechEndSample).coerceAtLeast(0))
                } else {
                    0
                },
                blipsIgnored = blipsIgnored
            )

        /**
         * Feeds one chunk; returns `true` when the endpoint is reached. Once reached it stays reached
         * (latched) until [reset], so a caller that polls again still sees the stop.
         */
        fun processChunk(samples: ShortArray, length: Int = samples.size): Boolean {
            if (endpointReason != EndpointReason.NONE) return true
            val count = length.coerceIn(0, samples.size)
            if (count <= 0) return false

            val frameSize = ((sampleRate * DEFAULT_FRAME_MS) / 1000).coerceAtLeast(1)
            var offset = 0
            while (offset < count) {
                val frameLength = minOf(frameSize, count - offset)
                if (processFrame(computeRms(samples, offset, frameLength), frameLength)) return true
                offset += frameLength
            }
            return false
        }

        /** One frame; returns `true` exactly when this frame completes the endpoint silence. */
        private fun processFrame(rms: Double, frameLength: Int): Boolean {
            totalSamples += frameLength
            lastRms = rms
            if (rms >= currentThreshold) {
                // After speech has started and a silence run is under way, an isolated loud blip
                // (a click, a chair, AGC pumping the room noise over the threshold for a frame or
                // two) must not reset the endpoint timer: 0.1.2 device logs showed the wait after
                // the sentence stretching well past the configured trailing silence. Speech that
                // really resumes is sustained, so require a short run of loud frames to confirm
                // it; until then the blip frames count towards the silence budget. Continuous
                // speech (no silence run) and the first speech are confirmed immediately.
                val needsConfirm = hasSpeech && silentSamplesAfterSpeech > 0
                if (!needsConfirm) {
                    confirmSpeech(frameLength)
                    return false
                }
                pendingBlipSamples += frameLength
                if (pendingBlipSamples >= msToSamples(BLIP_CONFIRM_MS)) {
                    confirmSpeech(pendingBlipSamples.toInt())
                    pendingBlipSamples = 0
                    return false
                }
                return countSilenceFrame(frameLength, learnFloor = false)
            }

            if (pendingBlipSamples > 0) {
                blipsIgnored++
                pendingBlipSamples = 0
            }
            return countSilenceFrame(frameLength, learnFloor = true)
        }

        private fun confirmSpeech(samples: Int) {
            speechSamples += samples
            silentSamplesAfterSpeech = 0
            hangoverSamplesLeft = msToSamples(hangoverMs)
            lastSpeechEndSample = totalSamples
        }

        private fun countSilenceFrame(frameLength: Int, learnFloor: Boolean): Boolean {
            silenceSamples += frameLength
            if (hangoverSamplesLeft > 0) {
                // Word tail / short dip: still "in speech", and the floor must not learn from a
                // decaying voice tail. The frame does count towards the endpoint silence budget.
                hangoverSamplesLeft = (hangoverSamplesLeft - frameLength).coerceAtLeast(0)
            } else if (learnFloor) {
                // Genuine silence: adapt the noise floor towards what the room actually sounds like.
                // (learnFloor is false for blip frames, whose RMS is by definition loud.)
                val alpha = noiseEmaAlpha.coerceIn(0.0, 1.0)
                noiseFloor += alpha * (lastRms - noiseFloor)
            }

            if (!hasSpeech) return false
            silentSamplesAfterSpeech += frameLength
            if (silentSamplesAfterSpeech >= msToSamples(trailingSilenceMs)) {
                endpointReason = EndpointReason.TRAILING_SILENCE
                return true
            }
            return false
        }

        fun reset() {
            speechSamples = 0
            silenceSamples = 0
            silentSamplesAfterSpeech = 0
            hangoverSamplesLeft = 0
            totalSamples = 0
            lastSpeechEndSample = 0
            pendingBlipSamples = 0
            blipsIgnored = 0
            lastRms = 0.0
            noiseFloor = 0.0
            endpointReason = EndpointReason.NONE
        }

        private fun msToSamples(ms: Int): Long = (sampleRate.toLong() * ms.coerceAtLeast(0)) / 1000

        private fun samplesToMs(samples: Long): Long =
            if (sampleRate > 0) (samples * 1000) / sampleRate else 0

        companion object {
            /** Per-20 ms-frame EMA weight; the floor settles within roughly a third of a second. */
            const val DEFAULT_NOISE_EMA_ALPHA = 0.12

            /** Sustained loud audio needed to confirm resumed speech during trailing silence. */
            const val BLIP_CONFIRM_MS = 60

            /** The adaptive threshold never rises above this multiple of the base threshold. */
            const val MAX_THRESHOLD_MULTIPLE = 6.0
        }
    }
}

package ir.tipstopnetwork.tipvoice.audio

import kotlin.math.sqrt

/**
 * Energy voice-activity detection for the dictation pipeline (Telegram-style endpointing).
 *
 * This is the cheap, always-on gate in front of the real recogniser (tinyasr runs its own Silero VAD
 * internally): it decides when a recording may auto-stop and how much silence may be trimmed, never what
 * was said. Three ideas keep it from cutting people off or from never stopping in a noisy room:
 *
 * - **Adaptive threshold.** The first [AutoStopDetector.CALIBRATION_MS] of below-base audio estimates
 *   the ambient noise floor (25th-percentile frame RMS, so speech dips do not poison it); speech must
 *   then clear `clamp(noiseFloor * noiseFactor, minimum, baseThreshold * 2)`. A fan or street hum
 *   therefore raises the bar instead of repeatedly resetting the endpoint timer, while a quiet room
 *   *lowers* it far below the fixed base — 0.1.36 device log: floor 25-36 but threshold stuck at 350,
 *   so Armin's quiet speech counted as silence and the take ended as NoSpeech.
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

    /** Detector hangover: bridges soft word endings inside a sentence (trim keeps 300 ms). */
    const val DETECTOR_HANGOVER_MS = 450

    /**
     * Default continuous silence (hangover included) after speech that ends a recording and
     * auto-inserts. 3.0 s: Armin on 0.1.9 still felt a mid-sentence pause cut him off,
     * even though the log showed the full 2.3 s endpoint — it counts from the last
     * *detected* speech frame, and a quiet sentence tail or a level dip starts that
     * clock before he has really finished. 3.0 s keeps 1-2 s thinking pauses safe;
     * insertion itself is
     * still immediate once the full silence really elapsed. User-adjustable in Settings
     * between [MIN_TRAILING_SILENCE_MS] and [MAX_TRAILING_SILENCE_MS].
     */
    const val DEFAULT_TRAILING_SILENCE_MS = 3_000
    const val MIN_TRAILING_SILENCE_MS = 1_200
    const val MAX_TRAILING_SILENCE_MS = 4_000

    fun sanitizeTrailingSilenceMs(ms: Int): Int =
        ms.coerceIn(MIN_TRAILING_SILENCE_MS, MAX_TRAILING_SILENCE_MS)

    /** Previous shipped default; migrated once so existing installs get the 3.0 s pause. */
    const val LEGACY_DEFAULT_TRAILING_SILENCE_MS = 2_300

    fun resolveTrailingSilenceMs(storedMs: Int?, defaultMigrated: Boolean): Int =
        sanitizeTrailingSilenceMs(
            when {
                storedMs == null -> DEFAULT_TRAILING_SILENCE_MS
                !defaultMigrated && storedMs == LEGACY_DEFAULT_TRAILING_SILENCE_MS ->
                    DEFAULT_TRAILING_SILENCE_MS
                else -> storedMs
            }
        )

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
        TRAILING_SILENCE,

        /** Adaptive endpoint (0.1.15): EOU said the sentence is complete before the maximum wait. */
        ADAPTIVE_EOU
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
        /** Isolated above-threshold blips in the final trailing silence that did not reset the endpoint. */
        val blipsIgnored: Int = 0,
        /** Total duration / peak RMS of those blips, and confirmed speech resumes after a pause. */
        val blipMs: Long = 0,
        val blipPeakRms: Double = 0.0,
        val speechResumes: Int = 0,
        /** RMS of the first analysed frame (microphone start transient check). */
        val initialRms: Double = 0.0,
        /** Noise floor the session started from (healthy seed, never a poisoned carry-over). */
        val noiseFloorStart: Double = 0.0,
        /** Highest noise floor / threshold reached during the session. */
        val noiseFloorPeak: Double = 0.0,
        val thresholdPeak: Double = 0.0,
        /** Milliseconds from recording start to the first confirmed speech frame; -1 if none. */
        val firstSpeechAtMs: Long = -1,
        /** Quiet-tail audio kept as speech instead of silence (soft sentence endings). */
        val softTailMs: Long = 0,
        /** Silence actually required at the endpoint (adaptive may lower it below the maximum). */
        val requiredSilenceMs: Int = 0,
        /** Last EOU probability seen, -1 when none. Numbers only, safe to log. */
        val eouP: Float = -1f,
        /** Endpoint-hint snapshot at the stop (0.1.34 diagnostics). */
        val hintStableWords: Int = -1,
        val hintPartialWords: Int = -1,
        val speculativeActive: Boolean = false,
        val finalPunctuation: Boolean = false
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
     * @param energyThreshold base RMS threshold (from the user's sensitivity setting); during the
     *   opening calibration it is the threshold, afterwards the effective threshold is
     *   `clamp(noiseFloor * noiseFactor, MIN_ADAPTIVE_THRESHOLD scaled by sensitivity,
     *   energyThreshold * MAX_THRESHOLD_MULTIPLE)` so a quiet room lowers the bar for quiet speech
     *   and a contaminated floor can never lock speech out.
     * @param noiseEmaAlpha per-frame weight of the newest silence frame in the noise-floor average.
     */
    class AutoStopDetector(
        private val sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        private val energyThreshold: Double = DEFAULT_ENERGY_THRESHOLD,
        private val trailingSilenceMs: Int = DEFAULT_TRAILING_SILENCE_MS,
        private val minSpeechMs: Int = 300,
        val hangoverMs: Int = DETECTOR_HANGOVER_MS,
        private val noiseFactor: Double = DEFAULT_NOISE_FACTOR,
        private val noiseEmaAlpha: Double = DEFAULT_NOISE_EMA_ALPHA,
        /** Adaptive endpoint (0.1.15): [trailingSilenceMs] is the maximum wait. */
        private val adaptiveEnabled: Boolean = false,
        /** Automatic fa/az mode uses a more conservative adaptive floor. */
    ) {
        @Volatile private var endpointHint: AdaptiveEndpoint.Hint? = null
        private var lastRequiredSilenceMs: Int = trailingSilenceMs

        /** Silence currently required to end (adaptive may lower it); speculative gate. */
        val requiredSilenceMs: Int get() = lastRequiredSilenceMs
        /** Confirmed speech resumes after a real pause; speculative invalidation. */
        val speechResumeCount: Int get() = speechResumes
        /** Record-relative first confirmed speech (ms), -1 if none yet. */
        val firstSpeechAtMsValue: Long get() = firstSpeechAtMs

        /** Thread-safe: called from the ASR thread while recording runs on its own thread. */
        fun updateEndpointHint(hint: AdaptiveEndpoint.Hint?) {
            endpointHint = hint
        }
        private var speechSamples = 0L
        private var silenceSamples = 0L
        private var silentSamplesAfterSpeech = 0L
        private var hangoverSamplesLeft = 0L
        private var totalSamples = 0L
        private var lastSpeechEndSample = 0L
        private var pendingBlipSamples = 0L
        private var pendingBlipPeakRms = 0.0
        private var blipsIgnored = 0
        private var blipSamples = 0L
        private var blipPeakRms = 0.0
        private var speechResumes = 0
        private var lastRms = 0.0
        private var initialRms = -1.0
        private var noiseFloorPeak = SEED_NOISE_FLOOR
        private var thresholdPeak = 0.0
        private var firstSpeechAtMs = -1L
        private var everConfirmedSpeech = false
        private var pendingSoftSamples = 0L
        private var softTailSamples = 0L
        private var calibrated = false
        private val calibrationRms = ArrayList<Double>()

        /**
         * Ambient noise floor (RMS). Seeded healthy every session and learned only from genuinely
         * quiet frames (below the base threshold): the 0.1.4 device log showed the old learner
         * chasing the user's own voice up to noiseFloor=860 / threshold=2100, after which quiet
         * speech counted as silence and taught the floor even higher — a poisoning loop.
         */
        var noiseFloor: Double = SEED_NOISE_FLOOR
            private set

        /**
         * Effective RMS threshold right now. During calibration the plain base threshold stands
         * (a loud start confirms speech immediately); afterwards the measured floor decides,
         * clamped so quiet speech in a quiet room clears it and noise cannot raise it without bound.
         */
        val currentThreshold: Double
            get() = if (!calibrated) {
                energyThreshold
            } else {
                (noiseFloor * noiseFactor).coerceIn(
                    MIN_ADAPTIVE_THRESHOLD * (energyThreshold / DEFAULT_ENERGY_THRESHOLD),
                    energyThreshold * MAX_THRESHOLD_MULTIPLE
                )
            }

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
                blipsIgnored = blipsIgnored,
                blipMs = samplesToMs(blipSamples),
                blipPeakRms = blipPeakRms,
                speechResumes = speechResumes,
                initialRms = if (initialRms < 0) 0.0 else initialRms,
                noiseFloorStart = SEED_NOISE_FLOOR,
                noiseFloorPeak = noiseFloorPeak,
                thresholdPeak = thresholdPeak,
                firstSpeechAtMs = firstSpeechAtMs,
                softTailMs = samplesToMs(softTailSamples),
                requiredSilenceMs = lastRequiredSilenceMs,
                eouP = endpointHint?.eouP ?: -1f,
                hintStableWords = endpointHint?.stableWords ?: -1,
                hintPartialWords = endpointHint?.partialWords ?: -1,
                speculativeActive = endpointHint?.speculativeActive == true,
                finalPunctuation = endpointHint?.finalPunctuation == true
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
            if (initialRms < 0) initialRms = rms
            if (!calibrated && !everConfirmedSpeech && rms < energyThreshold) {
                calibrationRms.add(rms)
                if (calibrationRms.size * DEFAULT_FRAME_MS >= CALIBRATION_MS) finishCalibration()
            }
            if (currentThreshold > thresholdPeak) thresholdPeak = currentThreshold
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
                if (rms > pendingBlipPeakRms) pendingBlipPeakRms = rms
                if (pendingBlipSamples >= msToSamples(BLIP_CONFIRM_MS)) {
                    // Speech really resumed: earlier blips belonged to a mid-sentence pause,
                    // not the trailing silence, so the blip counters restart for the next run.
                    // (0.1.5 log blipsIgnored=7/3 counted every pause of the whole take.)
                    // Count a resume only after a real pause longer than the hangover: short
                    // inside-word energy dips are bridged by the hangover and are not resumes
                    // (0.1.6 device log counted 36 of them in one sentence). Endpoint and
                    // threshold behaviour are unchanged, so quiet speech is not lost.
                    val pauseSamples = silentSamplesAfterSpeech - pendingBlipSamples
                    if (pauseSamples > msToSamples(hangoverMs)) speechResumes++
                    blipsIgnored = 0
                    blipSamples = 0
                    blipPeakRms = 0.0
                    confirmSpeech(pendingBlipSamples.toInt())
                    pendingBlipSamples = 0
                    pendingBlipPeakRms = 0.0
                    return false
                }
                return countSilenceFrame(frameLength, learnFloor = false)
            }

            // Quiet sentence tail: below the speech threshold but clearly above the room
            // (soft word endings, voice dropping at the end of a phrase). Once speech has
            // started, a sustained soft run is still speech — it must not start the
            // endpoint clock early (Armin 0.1.7: a ~1 s pause ended the dictation).
            if (everConfirmedSpeech && rms >= softTailThreshold()) {
                pendingSoftSamples += frameLength
                if (pendingSoftSamples >= msToSamples(SOFT_TAIL_CONFIRM_MS)) {
                    softTailSamples += pendingSoftSamples
                    confirmSpeech(pendingSoftSamples.toInt())
                    pendingSoftSamples = 0
                }
                return false
            }
            // A soft tail dips in and out of the bar; decay the pending run instead of
            // wiping it, so intermittent quiet speech still confirms as speech.
            pendingSoftSamples = (pendingSoftSamples - frameLength).coerceAtLeast(0)

            if (pendingBlipSamples > 0) {
                blipsIgnored++
                blipSamples += pendingBlipSamples
                if (pendingBlipPeakRms > blipPeakRms) blipPeakRms = pendingBlipPeakRms
                pendingBlipSamples = 0
                pendingBlipPeakRms = 0.0
            }
            return countSilenceFrame(frameLength, learnFloor = true)
        }

        /** Level a sustained run must clear to count as a quiet speech tail, not silence. */
        private fun softTailThreshold(): Double =
            maxOf(noiseFloor * SOFT_TAIL_NOISE_FACTOR, currentThreshold * SOFT_TAIL_THRESHOLD_FRACTION)

        private fun confirmSpeech(samples: Int) {
            if (!everConfirmedSpeech) {
                everConfirmedSpeech = true
                firstSpeechAtMs = samplesToMs((totalSamples - samples).coerceAtLeast(0))
                // Loud speech before calibration finished: keep the healthy seed floor and let
                // the bar drop to seed * factor, so a quieter following phrase still counts.
                if (!calibrated) {
                    calibrated = true
                    calibrationRms.clear()
                }
            }
            speechSamples += samples
            // Speech returned: any EOU hint from the previous pause is stale.
            endpointHint = null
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
                learnNoiseFloor()
            }

            if (!hasSpeech) return false
            silentSamplesAfterSpeech += frameLength
            val requiredMs = if (adaptiveEnabled) {
                AdaptiveEndpoint.requiredSilenceMs(
                    maxSilenceMs = trailingSilenceMs,
                    hint = endpointHint,
                    speechMs = speechMs,
                    softTailActive = pendingSoftSamples > 0,
                    nowMs = System.currentTimeMillis(),
                )
            } else {
                trailingSilenceMs
            }
            lastRequiredSilenceMs = requiredMs
            if (silentSamplesAfterSpeech >= msToSamples(requiredMs)) {
                endpointReason = if (requiredMs < trailingSilenceMs) {
                    EndpointReason.ADAPTIVE_EOU
                } else {
                    EndpointReason.TRAILING_SILENCE
                }
                return true
            }
            return false
        }

        /**
         * Robust floor learning. Only genuinely quiet frames teach (RMS below the base threshold —
         * anything louder may be the user's voice and must never raise the bar against itself),
         * the first [TRANSIENT_IGNORE_MS] of microphone start-up teaches nothing, the floor rises
         * slowly and falls faster, it is hard-capped, and once speech has been confirmed it never
         * rises again this session (downward-only, very slow).
         */
        private fun learnNoiseFloor() {
            if (!calibrated) return
            if (samplesToMs(totalSamples) <= TRANSIENT_IGNORE_MS) return
            // Only frames below the *effective* bar teach: quiet speech above it must never
            // raise the floor against itself (the old below-base rule would do exactly that
            // now that the bar can sit far below the base threshold).
            if (lastRms >= currentThreshold) return
            val alpha = when {
                everConfirmedSpeech -> if (lastRms < noiseFloor) POST_SPEECH_ALPHA else return
                lastRms > noiseFloor -> noiseEmaAlpha.coerceIn(0.0, 1.0)
                else -> FALL_ALPHA
            }
            noiseFloor = (noiseFloor + alpha * (lastRms - noiseFloor))
                .coerceIn(0.0, energyThreshold * MAX_FLOOR_FRACTION)
            if (noiseFloor > noiseFloorPeak) noiseFloorPeak = noiseFloor
        }

        /** Floor = 25th-percentile calibration RMS: steady hum teaches its level, speech dips teach the room. */
        private fun finishCalibration() {
            calibrated = true
            if (calibrationRms.isEmpty()) return
            val sorted = calibrationRms.sorted()
            val p25 = sorted[(sorted.size / 4).coerceAtMost(sorted.size - 1)]
            noiseFloor = p25.coerceIn(0.0, energyThreshold * MAX_FLOOR_FRACTION)
            if (noiseFloor > noiseFloorPeak) noiseFloorPeak = noiseFloor
            calibrationRms.clear()
        }

        fun reset() {
            speechSamples = 0
            silenceSamples = 0
            silentSamplesAfterSpeech = 0
            hangoverSamplesLeft = 0
            totalSamples = 0
            lastSpeechEndSample = 0
            pendingBlipSamples = 0
            pendingBlipPeakRms = 0.0
            blipsIgnored = 0
            blipSamples = 0
            blipPeakRms = 0.0
            speechResumes = 0
            lastRms = 0.0
            initialRms = -1.0
            noiseFloor = SEED_NOISE_FLOOR
            noiseFloorPeak = SEED_NOISE_FLOOR
            thresholdPeak = 0.0
            firstSpeechAtMs = -1L
            everConfirmedSpeech = false
            pendingSoftSamples = 0
            softTailSamples = 0
            calibrated = false
            calibrationRms.clear()
            endpointReason = EndpointReason.NONE
            endpointHint = null
            lastRequiredSilenceMs = trailingSilenceMs
        }

        private fun msToSamples(ms: Int): Long = (sampleRate.toLong() * ms.coerceAtLeast(0)) / 1000

        private fun samplesToMs(samples: Long): Long =
            if (sampleRate > 0) (samples * 1000) / sampleRate else 0

        companion object {
            /** Per-20 ms-frame EMA weight for a rising floor: slow, so voice cannot poison it. */
            const val DEFAULT_NOISE_EMA_ALPHA = 0.03

            /** Per-frame weight when the room gets quieter: the floor recovers quickly. */
            const val FALL_ALPHA = 0.12

            /** Downward-only drift after speech has been confirmed. */
            const val POST_SPEECH_ALPHA = 0.01

            /** Healthy floor every session starts from (device log: quiet room floor ~56). */
            const val SEED_NOISE_FLOOR = 60.0

            /** Microphone start-up transient window that never teaches the floor. */
            const val TRANSIENT_IGNORE_MS = 250

            /** The floor itself never exceeds this fraction of the base threshold. */
            const val MAX_FLOOR_FRACTION = 0.8

            /** Sustained loud audio needed to confirm resumed speech during trailing silence. */
            const val BLIP_CONFIRM_MS = 60

            /** Sustained soft audio needed to count a quiet tail as speech, and its level bar. */
            const val SOFT_TAIL_CONFIRM_MS = 80
            const val SOFT_TAIL_NOISE_FACTOR = 2.2
            const val SOFT_TAIL_THRESHOLD_FRACTION = 0.42

            /**
             * The adaptive threshold never rises above this multiple of the base threshold.
             * 2x (700 at the default) still rejects a noisy room without locking quiet speech
             * out; the old 6x cap is exactly what the poisoned 0.1.4 session hit (2100).
             */
            const val MAX_THRESHOLD_MULTIPLE = 2.0

            /** Lowest adaptive bar (quiet room, quiet speech); scaled by sensitivity. */
            const val MIN_ADAPTIVE_THRESHOLD = 60.0

            /** Opening below-base audio used to measure the room floor. */
            const val CALIBRATION_MS = 600
        }
    }
}

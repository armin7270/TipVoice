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
    val trimmedSamples: ShortArray,
    /** Lengths for diagnostics (no content): whole take, what the final pass actually decodes. */
    val originalMs: Int = 0,
    /** Peak (0..1) and RMS of the whole take; levels only, safe to log. */
    val peak: Double = 0.0,
    val rms: Double = 0.0,
    /** Adaptive bar actually used for this take (see [SilenceGuard.evaluate]). */
    val effectiveThreshold: Double = 0.0,
    val trimmedMs: Int = 0,
    val leadingTrimMs: Int = 0,
    val trailingTrimMs: Int = 0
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
        var peakAbs = 0
        for (sample in samples) {
            val a = kotlin.math.abs(sample.toInt())
            if (a > peakAbs) peakAbs = a
        }
        val peak = peakAbs / 32768.0
        val takeRms = EnergyVad.computeRms(samples)

        val frameMs = EnergyVad.DEFAULT_FRAME_MS
        val frameSize = ((sampleRate * frameMs) / 1_000).coerceAtLeast(1)
        val totalFrames = (samples.size + frameSize - 1) / frameSize

        var firstSpeechFrame = -1
        var lastSpeechFrame = -1
        var speechFrames = 0
        // Boundaries come from *sustained* speech runs, not isolated loud frames: on the 0.1.4
        // device log, stray blips near the start/end kept almost the whole 15 s take in the
        // final decode (audioMs=15350). A click must not stretch the trimmed audio.
        var firstSustainedFrame = -1
        var lastSustainedFrame = -1
        var runStart = -1
        var runLength = 0
        var sustainedFrames = 0
        // Adaptive bar (0.1.37): the take's own quiet frames estimate the room (10th-percentile
        // frame RMS); the bar is clamp(floor * 2.5, 60 scaled by sensitivity, base threshold).
        // 0.1.36 device log: floor 25-36, quiet speech RMS far under the fixed 350 bar, so the
        // take was dropped / decoded blank. A steady hum raises its own floor and stays rejected;
        // pure silence has floor 0 and still finds no speech above the 60 minimum.
        val frameRms = DoubleArray(totalFrames) { frame ->
            val start = frame * frameSize
            EnergyVad.computeRms(samples, start, (samples.size - start).coerceAtMost(frameSize))
        }
        val sortedRms = frameRms.sortedArray()
        val floorEstimate = sortedRms[(sortedRms.size / 10).coerceAtMost(sortedRms.size - 1)]
        val effectiveThreshold = (floorEstimate * EnergyVad.DEFAULT_NOISE_FACTOR).coerceIn(
            EnergyVad.AutoStopDetector.MIN_ADAPTIVE_THRESHOLD *
                (energyThreshold / EnergyVad.DEFAULT_ENERGY_THRESHOLD),
            energyThreshold
        )
        // Soft sustained speech (quiet sentence tail) extends trim boundaries at a lower
        // bar than loud speech, aligning trim with the endpoint detector's soft-tail
        // accounting (0.1.8: detector speechMs=2870 vs trim speechMs=1900, trailingTrimMs=5380).
        val softThreshold = effectiveThreshold * SOFT_THRESHOLD_FACTOR

        for (frame in 0 until totalFrames) {
            val start = frame * frameSize
            val len = (samples.size - start).coerceAtMost(frameSize)
            val rms = EnergyVad.computeRms(samples, start, len)
            if (rms >= effectiveThreshold) {
                if (firstSpeechFrame == -1) firstSpeechFrame = frame
                lastSpeechFrame = frame
                speechFrames++
            }
            if (rms >= softThreshold) {
                if (runLength == 0) runStart = frame
                runLength++
                if (runLength >= SUSTAINED_RUN_FRAMES) {
                    if (firstSustainedFrame == -1) firstSustainedFrame = runStart
                    lastSustainedFrame = frame
                    sustainedFrames = maxOf(sustainedFrames, frame - firstSustainedFrame + 1)
                }
            } else {
                runLength = 0
            }
        }
        // Soft sustained audio only extends boundaries around real (loud) speech; alone
        // it must not invent speech (quiet-room tone below the user's threshold).
        if (firstSustainedFrame != -1 && firstSpeechFrame != -1) {
            firstSpeechFrame = firstSustainedFrame
            lastSpeechFrame = lastSustainedFrame
        }

        val speechDurationMs = maxOf(speechFrames, sustainedFrames) * frameMs
        if (firstSpeechFrame == -1 || speechDurationMs < minSpeechDurationMs) {
            return VadEvaluation(
                hasSpeech = false,
                speechDurationMs = speechDurationMs,
                trimmedSamples = ShortArray(0),
                originalMs = samples.size * 1_000 / sampleRate.coerceAtLeast(1),
                peak = peak,
                rms = takeRms,
                effectiveThreshold = effectiveThreshold
            )
        }

        val preRollSamples = (sampleRate * paddingMs.coerceAtLeast(0)) / 1_000
        val tailSamples =
            (sampleRate * (paddingMs.coerceAtLeast(0) + hangoverMs.coerceAtLeast(0))) / 1_000
        val startSample = (firstSpeechFrame * frameSize - preRollSamples).coerceAtLeast(0)
        val endSample = (((lastSpeechFrame + 1) * frameSize) + tailSamples).coerceAtMost(samples.size)

        fun samplesToMs(count: Int) = if (sampleRate > 0) count * 1_000 / sampleRate else 0
        return VadEvaluation(
            hasSpeech = true,
            speechDurationMs = speechDurationMs,
            trimmedSamples = samples.copyOfRange(startSample, endSample),
            peak = peak,
            rms = takeRms,
            effectiveThreshold = effectiveThreshold,
            originalMs = samplesToMs(samples.size),
            trimmedMs = samplesToMs(endSample - startSample),
            leadingTrimMs = samplesToMs(startSample),
            trailingTrimMs = samplesToMs(samples.size - endSample)
        )
    }

    /** Consecutive above-threshold 20 ms frames that count as real speech for trim boundaries. */
    const val SUSTAINED_RUN_FRAMES = 3

    /** Sustained frames above this fraction of the loud threshold count as soft speech for trim. */
    const val SOFT_THRESHOLD_FACTOR = 0.55

    /**
     * Splits a long take at natural pauses so the final pass decodes bounded segments instead of
     * one 24 s block (0.1.4 device log: decodeMs=3026 for a single long sentence). Each segment
     * is at most about [maxSegmentMs]; the cut lands in the middle of the longest quiet run near
     * the boundary, with [overlapMs] kept on both sides so no word tail or onset is clipped.
     * Short takes come back as a single segment, unchanged.
     */
    fun segmentAtPauses(
        samples: ShortArray,
        sampleRate: Int = WavEncoder.DEFAULT_SAMPLE_RATE,
        energyThreshold: Double = EnergyVad.DEFAULT_ENERGY_THRESHOLD,
        maxSegmentMs: Int = DEFAULT_MAX_SEGMENT_MS,
        overlapMs: Int = DEFAULT_SEGMENT_OVERLAP_MS
    ): List<ShortArray> {
        val maxSamples = sampleRate * maxSegmentMs.coerceAtLeast(1_000) / 1_000
        if (samples.size <= maxSamples) return listOf(samples)
        val frameSize = ((sampleRate * EnergyVad.DEFAULT_FRAME_MS) / 1_000).coerceAtLeast(1)
        val overlap = sampleRate * overlapMs.coerceAtLeast(0) / 1_000
        val segments = ArrayList<ShortArray>()
        var start = 0
        while (samples.size - start > maxSamples) {
            // Search the quietest cut in the last third of the allowed window.
            val windowEnd = start + maxSamples
            val searchFrom = start + maxSamples * 2 / 3
            var bestCut = windowEnd
            var bestRms = Double.MAX_VALUE
            var pos = searchFrom
            while (pos < windowEnd) {
                val len = minOf(frameSize * 5, samples.size - pos)
                val rms = EnergyVad.computeRms(samples, pos, len)
                if (rms < bestRms) { bestRms = rms; bestCut = pos + len / 2 }
                pos += frameSize
            }
            val segEnd = (bestCut + overlap).coerceAtMost(samples.size)
            segments.add(samples.copyOfRange(start, segEnd))
            start = (bestCut - overlap).coerceAtLeast(start + frameSize)
        }
        if (start < samples.size) segments.add(samples.copyOfRange(start, samples.size))
        return segments.ifEmpty { listOf(samples) }
    }

    /** Longest single final-pass decode; longer takes are segmented at pauses. */
    const val DEFAULT_MAX_SEGMENT_MS = 10_000

    /** Audio kept on both sides of a segment cut so tails/onsets survive. */
    const val DEFAULT_SEGMENT_OVERLAP_MS = 250

    fun shouldDropResult(
        speechDurationMs: Int,
        minSpeechDurationMs: Int = MIN_SPEECH_DURATION_MS
    ): Boolean = speechDurationMs < minSpeechDurationMs
}

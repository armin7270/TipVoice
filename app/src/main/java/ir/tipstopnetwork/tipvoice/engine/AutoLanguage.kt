// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

/** One tinylid verdict: the likeliest candidate language and its probability among the candidates. */
data class LidDetection(val language: String, val probability: Float)

/**
 * Spoken-language detection on the phone (tinylid, 0.1.38). Implementations return null when
 * the model is not downloaded, the native library is missing, or there is no speech to judge.
 * Audio never leaves the device; only the language code and probability come back.
 */
interface LanguageDetector {
    /** Detects among [candidates] (model codes, e.g. "fa","az") in mono 16 kHz PCM. */
    suspend fun detect(samples: ShortArray, candidates: List<String>): LidDetection?

    /** True when the pack for [packId] is downloaded and usable right now. */
    fun isPackInstalled(packId: String): Boolean

    /** True when the tinylid model itself is downloaded. */
    fun isDetectorInstalled(): Boolean
}

/**
 * Pure decision for the opt-in automatic Persian/Azerbaijani choice (0.1.38).
 *
 * The manual language stays the default and the fallback: detection only reroutes this one
 * dictation when it is confident, the take has enough speech to judge, and the other
 * language's pack is actually installed. The user's manual setting is never flipped.
 * Candidates are only ever "fa" and "az" — tinylid is restricted to them, so other
 * languages (Arabic, Turkish of Istanbul, English…) can never hijack a dictation; speech
 * in none of them comes back with a low probability and stays manual.
 */
object AutoLanguageDecision {
    /**
     * Switch only at p >= 0.65 among {fa, az}. tinylid's probability is renormalized over
     * the two candidates, so 0.5 is a coin flip; 0.65 demands a clear margin while still
     * catching ordinary sentences. Short or mixed takes land below it and stay manual —
     * a wrong switch garbles the whole sentence, a missed switch only keeps the status quo.
     */
    const val MIN_PROBABILITY = 0.65f

    /** Below ~1.2 s of speech there is too little to judge (tinylid wants a few seconds). */
    const val MIN_SPEECH_MS = 1_200

    val CANDIDATES = listOf("fa", "az")

    enum class Reason {
        AUTO_OFF, SERVER_PROFILE, TOO_SHORT, NO_DETECTION, LOW_CONFIDENCE,
        SAME_AS_MANUAL, PACK_MISSING, SWITCH,
    }

    data class Decision(val language: String, val reason: Reason) {
        val switched: Boolean get() = reason == Reason.SWITCH
    }

    /**
     * @param manualCode the user's manual dictation language ("fa" or "az")
     * @param detection tinylid verdict, or null when unavailable/no speech
     * @param packInstalled whether the detected language's pack is on the phone
     */
    fun decide(
        autoEnabled: Boolean,
        onDeviceProfile: Boolean,
        manualCode: String,
        speechMs: Int,
        detection: LidDetection?,
        packInstalled: (String) -> Boolean,
    ): Decision {
        if (!autoEnabled) return Decision(manualCode, Reason.AUTO_OFF)
        // A server profile keeps its own language hint; auto never reroutes server dictation.
        if (!onDeviceProfile) return Decision(manualCode, Reason.SERVER_PROFILE)
        if (speechMs < MIN_SPEECH_MS) return Decision(manualCode, Reason.TOO_SHORT)
        if (detection == null || detection.language !in CANDIDATES) {
            return Decision(manualCode, Reason.NO_DETECTION)
        }
        if (detection.probability < MIN_PROBABILITY) return Decision(manualCode, Reason.LOW_CONFIDENCE)
        if (detection.language == manualCode) return Decision(manualCode, Reason.SAME_AS_MANUAL)
        if (!packInstalled(detection.language)) return Decision(manualCode, Reason.PACK_MISSING)
        return Decision(detection.language, Reason.SWITCH)
    }
}

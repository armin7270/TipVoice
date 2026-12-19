// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.audio

/**
 * Adaptive endpoint policy (0.1.15). The user's trailing-silence setting becomes the
 * *maximum* wait; tinyasr's end-of-utterance (EOU) signal may end a clearly complete
 * sentence sooner, which is what Armin felt as slowness (0.1.14 log: 3000 ms silence +
 * ~300 ms final pass after he had already finished speaking).
 *
 * Host smoke (0.1.15) proved neither the en-fa nor the tr-az pack carries tinyasr's
 * EOU head, so no `eou` events arrive on Armin's packs. The policy therefore also
 * accepts the equivalent native signal: a sentence commit (tinyasr commits after
 * ~1.6 s of silence without a head) with no open partial and stable text. EOU, when
 * a future pack provides it, still takes the faster path.
 *
 * Pure and testable. The recorder/VAD stays the only stop decision-maker; this only
 * computes how much silence is required right now. Any doubt — low EOU, unstable
 * partial, soft tail, a conjunction-like ending, very short speech, stale hint, or
 * adaptive mode off — falls back to the user's maximum, i.e. the old behaviour.
 * Returning speech invalidates the hint in the detector, so a stale hint from an
 * earlier pause can never cut the next sentence.
 *
 * Numbers are starting points for Armin's phone calibration, not proven constants.
 */
object AdaptiveEndpoint {

    /** Snapshot from the live session; counts/probability only, plus the last word for the
     *  incomplete-ending check (in-memory only, never logged). */
    data class Hint(
        val eouP: Float?,
        /** Audio-session time of the EOU event, seconds. */
        val eouAtSec: Double?,
        val committedWords: Int,
        val stableWords: Int,
        val partialWords: Int,
        val lastWord: String,
        /** Wall-clock receipt time; hints older than [HINT_TTL_MS] are ignored. */
        val receivedAtMs: Long,
        /** Age of the latest native sentence commit, or null when none this take. */
        val commitAgeMs: Long? = null,
        /** Last word ends with final punctuation (. ؟ ! …). */
        val finalPunctuation: Boolean = false,
        /** Wall-clock time the live text last changed (0.1.16); 0 when unknown. */
        val textStableSinceMs: Long = 0L,
    )

    const val HINT_TTL_MS = 4_000L
    /** A native commit older than this no longer proves the sentence just ended. */
    const val COMMIT_FRESH_MS = 3_000L
    /** Complete sentence, high EOU, stable text. */
    const val COMPLETE_SILENCE_MS = 1_200
    /** Same in automatic fa/az mode: EOU comes from the prior-language session. */
    const val COMPLETE_SILENCE_AUTO_MS = 1_500
    const val MEDIUM_SILENCE_MS = 1_800
    const val MEDIUM_SILENCE_AUTO_MS = 2_100
    const val WEAK_SILENCE_MS = 2_400
    /** Below this much speech, never end early (greetings, one-word answers). */
    const val MIN_SPEECH_FOR_EARLY_MS = 900L
    /** Live text unchanged this long (with a settled head) counts as sentence-complete. */
    const val STABLE_TEXT_MS = 500L

    /**
     * Required trailing silence (ms) given the current hint. Never above [maxSilenceMs],
     * never below the complete-sentence floor.
     */
    fun requiredSilenceMs(
        maxSilenceMs: Int,
        hint: Hint?,
        speechMs: Long,
        softTailActive: Boolean,
        autoLanguageMode: Boolean,
        nowMs: Long,
    ): Int {
        if (hint == null || softTailActive) return maxSilenceMs
        if (nowMs - hint.receivedAtMs > HINT_TTL_MS) return maxSilenceMs
        if (speechMs < MIN_SPEECH_FOR_EARLY_MS) return maxSilenceMs
        if (isIncompleteEnding(hint.lastWord)) return maxSilenceMs
        val stable = hint.partialWords <= 1 || hint.stableWords >= hint.committedWords + hint.partialWords - 1
        val eou = hint.eouP
        val required = when {
            eou != null && eou >= 0.85f && stable ->
                if (autoLanguageMode) COMPLETE_SILENCE_AUTO_MS else COMPLETE_SILENCE_MS
            eou != null && eou >= 0.65f && hint.stableWords >= 2 ->
                if (autoLanguageMode) MEDIUM_SILENCE_AUTO_MS else MEDIUM_SILENCE_MS
            eou != null && eou >= 0.5f -> WEAK_SILENCE_MS
            // No EOU head in the fa/az packs: a fresh native commit with nothing open
            // and stable text is the complete-sentence signal. 0.1.15 device log: the
            // commit arrived at ~1.6 s of silence and, without final punctuation, the
            // medium auto floor (2.1 s) stretched the wait to 1.97 s. A native commit
            // already means the engine closed the sentence, so it takes the complete
            // floor with or without punctuation.
            hint.commitAgeMs != null && hint.commitAgeMs <= COMMIT_FRESH_MS &&
                hint.partialWords <= 1 && hint.stableWords >= 3 ->
                if (autoLanguageMode) COMPLETE_SILENCE_AUTO_MS else COMPLETE_SILENCE_MS
            // Stable-text signal (0.1.16, relaxed 0.1.18): the live text has not
            // changed for a while, the settled head covers at least half the words
            // and the ending is not a conjunction (checked above). 0.1.17 witness:
            // trailing silence still ran 1.88-1.98 s because the tail stayed
            // partialWords=3 (stable=3), so this branch never fired and the stop
            // waited for the native commit at ~1.6 s of silence plus push latency.
            // Text truly unchanged for STABLE_TEXT_MS during silence, with a
            // settled majority head, is the complete-sentence signal; a thinking
            // pause ending in و/که is still protected above.
            hint.textStableSinceMs > 0 && nowMs - hint.textStableSinceMs >= STABLE_TEXT_MS &&
                hint.stableWords >= 3 && hint.partialWords <= hint.stableWords ->
                if (autoLanguageMode) COMPLETE_SILENCE_AUTO_MS else COMPLETE_SILENCE_MS
            else -> maxSilenceMs
        }
        return minOf(required, maxSilenceMs)
    }

    /** Endings that mean the speaker is mid-thought in Persian or Azerbaijani. */
    fun isIncompleteEnding(lastWord: String): Boolean {
        val w = lastWord.trim().trim { it in ".,!?؟،؛;:…\"'«»()[]{}" }.lowercase()
        if (w.isEmpty()) return true
        return w in INCOMPLETE_FA || w in INCOMPLETE_AZ ||
            w.endsWith("می‌") || w.endsWith("نمی‌")
    }

    private val INCOMPLETE_FA = setOf(
        "و", "که", "اگر", "چون", "ولی", "اما", "یا", "تا", "برای", "به", "از", "در",
        "با", "بی", "روی", "زیر", "بین", "بعد", "قبل", "وقتی", "یعنی", "مثل", "هم",
        "نیز", "پس", "چونکه", "زیرا", "هرچند", "البته", "مثلا", "مثلاً",
    )
    private val INCOMPLETE_AZ = setOf(
        "və", "ki", "əgər", "çünki", "amma", "lakin", "ya", "üçün", "ilə", "da", "də",
        "sonra", "əvvəl", "vaxtı", "yəni", "kimi", "həm", "ona", "buna", "hansı",
    )
}

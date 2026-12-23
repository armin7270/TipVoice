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
    /** Complete sentence, high EOU, stable text. Floors (0.1.31): the actual
     *  requirement also scales with the user's maximum — with a 3 s setting a
     *  complete sentence waits 1.5 s, not 1.2 s (Armin's 0.1.30 log cut at
     *  1.35 s), and weaker signals wait nearer the user's setting. */
    const val COMPLETE_SILENCE_MS = 1_200
    const val MEDIUM_SILENCE_MS = 1_800
    const val WEAK_SILENCE_MS = 2_400

    // 0.1.33: aligned to the user's setting (0.1.32 log still cut at 2.15 s
    // with requiredSilenceMs=2000 vs 3000 set, because the stable-text branch
    // alone reached the 2/3 complete floor). Only a confident-complete
    // sentence may end early, and then only at 9/10 of the setting (2.7 s at
    // a 3 s setting); medium and weak signals wait the full setting. The
    // speculative whole-decode runs during that silence, so honouring the
    // setting no longer adds its full length to speech-end-to-insert.
    fun completeMs(maxSilenceMs: Int) =
        minOf(maxSilenceMs, maxOf(COMPLETE_SILENCE_MS, maxSilenceMs * 9 / 10))
    fun mediumMs(maxSilenceMs: Int) = maxSilenceMs
    fun weakMs(maxSilenceMs: Int) = maxSilenceMs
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
                completeMs(maxSilenceMs)
            eou != null && eou >= 0.65f && hint.stableWords >= 2 ->
                mediumMs(maxSilenceMs)
            eou != null && eou >= 0.5f -> weakMs(maxSilenceMs)
            // No EOU head in the fa/az packs: a fresh native commit with nothing open
            // and stable text is the complete-sentence signal. 0.1.15 device log: the
            // commit arrived at ~1.6 s of silence and, without final punctuation, the
            // medium auto floor (2.1 s) stretched the wait to 1.97 s. A native commit
            // already means the engine closed the sentence, so it takes the complete
            // floor with or without punctuation.
            // 0.1.33: a native commit alone is not confident-complete (it
            // fires at ~1.6 s of silence on any pause the engine closes);
            // it needs final punctuation to end before the user's setting.
            hint.commitAgeMs != null && hint.commitAgeMs <= COMMIT_FRESH_MS &&
                hint.partialWords <= 1 && hint.stableWords >= 3 && hint.finalPunctuation ->
                completeMs(maxSilenceMs)
            // Stable-text signal (0.1.16, relaxed 0.1.18): the live text has not
            // changed for a while, the settled head covers at least half the words
            // and the ending is not a conjunction (checked above). 0.1.17 witness:
            // trailing silence still ran 1.88-1.98 s because the tail stayed
            // partialWords=3 (stable=3), so this branch never fired and the stop
            // waited for the native commit at ~1.6 s of silence plus push latency.
            // Text truly unchanged for STABLE_TEXT_MS during silence, with a
            // settled majority head, is the complete-sentence signal; a thinking
            // pause ending in و/که is still protected above.
            // 0.1.31: an open tail of >1 word is not "complete" on 500 ms of
            // stable text alone; it needs a full second unchanged (thinking
            // pauses), otherwise the user's maximum applies.
            // 0.1.33: stable text alone cut Armin at 2.15 s vs his 3 s
            // setting (requiredSilenceMs=2000). It is confident-complete only
            // with final punctuation, nothing open, and a full second
            // unchanged; otherwise the user's setting applies in full.
            hint.textStableSinceMs > 0 && hint.stableWords >= 3 &&
                hint.partialWords <= 1 && hint.finalPunctuation &&
                nowMs - hint.textStableSinceMs >= STABLE_TEXT_MS * 2 ->
                completeMs(maxSilenceMs)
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

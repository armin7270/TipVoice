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
        /** Speculative whole-decode for this speech end is running or done
         *  (0.1.34): ending early then costs no extra decode wait, because
         *  the final pass reuses/waits for that exact FINAL_BEAM decode. */
        val speculativeActive: Boolean = false,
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

    // 0.1.34 (Armin's 0.1.33 log, approved): 9/10 of the setting (2.7 s at
    // 3 s) was still the whole perceived delay — speechEndToInsert 3124 /
    // 3711 ms with paste ~230 ms and, when speculative hit, finalPass 41 ms.
    // A confident-complete sentence (settled live text, nothing open or only
    // a punctuated tail, complete ending, no soft tail) whose speculative
    // whole-decode is already running/done ends at ~1.35 s of silence at a
    // 3 s setting (45% of the setting, floored 1.2 s, capped 1.5 s): the
    // decode overlaps that wait, so nothing stacks after it. The same
    // confident sentence without a speculative decode ends at 2/3 (decode
    // still to run). Anything incomplete/thinking/low-confidence waits the
    // user's full setting.
    fun completeMs(maxSilenceMs: Int) =
        minOf(maxSilenceMs, maxOf(COMPLETE_SILENCE_MS, minOf(1_500, maxSilenceMs * 45 / 100)))
    fun mediumMs(maxSilenceMs: Int) =
        minOf(maxSilenceMs, maxOf(1_500, minOf(2_000, maxSilenceMs * 2 / 3)))
    fun weakMs(maxSilenceMs: Int) = maxSilenceMs
    /** Below this much speech, never end early (greetings, one-word answers). */
    const val MIN_SPEECH_FOR_EARLY_MS = 700L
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
        val settled = hint.partialWords == 0 ||
            (hint.partialWords <= 1 && hint.finalPunctuation)
        val enoughWords = hint.stableWords >= 3 ||
            (hint.stableWords >= 2 && hint.finalPunctuation)
        val textStableLongEnough = hint.textStableSinceMs > 0 &&
            nowMs - hint.textStableSinceMs >= STABLE_TEXT_MS
        val freshCommit = hint.commitAgeMs != null &&
            hint.commitAgeMs <= COMMIT_FRESH_MS
        // Confident-complete (0.1.34): settled head covers the shown text
        // (0.1.33 dictation 2: settled/stable 5, partial 0 by push 60),
        // complete ending (checked above), and the text has stopped
        // changing or the engine committed the sentence. Final punctuation
        // is sufficient with a 1-word tail but no longer required when
        // nothing is open — the fa/az live text often ends unpunctuated,
        // which is why 0.1.33 still waited 2.7 s.
        // Long take whose last 1-2 words stay formally open but whose text
        // has not changed for a full second and whose speculative decode is
        // already running/done is likewise complete (settled majority).
        val mostlySettled = hint.speculativeActive && hint.stableWords >= 5 &&
            hint.partialWords <= 2 && hint.stableWords >= hint.partialWords * 2 &&
            hint.textStableSinceMs > 0 &&
            nowMs - hint.textStableSinceMs >= STABLE_TEXT_MS * 2
        val confidentComplete = (settled && enoughWords &&
            (textStableLongEnough || freshCommit)) || mostlySettled
        val eou = hint.eouP
        val required = when {
            eou != null && eou >= 0.85f && settled && enoughWords ->
                if (hint.speculativeActive) completeMs(maxSilenceMs)
                else mediumMs(maxSilenceMs)
            confidentComplete ->
                if (hint.speculativeActive) completeMs(maxSilenceMs)
                else mediumMs(maxSilenceMs)
            // Medium/weak EOU, open partial tail, unstable text, or a
            // thinking pause: the user's full setting (0.1.33 rule kept).
            else -> maxSilenceMs
        }
        return minOf(required, maxSilenceMs)
    }

    /** Endings that mean the speaker is mid-thought in Persian or Azerbaijani. */
    fun isIncompleteEnding(lastWord: String): Boolean {
        // A trailing comma/semicolon is a mid-sentence cue, not an ending.
        if (lastWord.trimEnd().lastOrNull() in setOf('،', '؛', ',', ';')) return true
        val w = lastWord.trim().trim { it in ".,!?؟،؛;:…\"'«»()[]{}" }.lowercase()
        if (w.isEmpty()) return true
        return w in INCOMPLETE_FA || w in INCOMPLETE_AZ ||
            w.endsWith("می‌") || w.endsWith("نمی‌")
    }

    private val INCOMPLETE_FA = setOf(
        "و", "که", "اگر", "چون", "ولی", "اما", "یا", "تا", "برای", "به", "از", "در",
        "با", "بی", "روی", "زیر", "بین", "بعد", "قبل", "وقتی", "یعنی", "مثل", "هم",
        "نیز", "پس", "چونکه", "زیرا", "هرچند", "البته", "مثلا", "مثلاً",
        "را", "رو", "اینکه", "اگه", "مگه", "این", "اون", "همین", "همون",
        "کی", "چونکی", "آما", "لاکین", "اوچون", "ایله", "سونرا", "یعنی",
    )
    private val INCOMPLETE_AZ = setOf(
        "və", "ki", "əgər", "çünki", "amma", "lakin", "ya", "üçün", "ilə", "da", "də",
        "sonra", "əvvəl", "vaxtı", "yəni", "kimi", "həm", "ona", "buna", "hansı",
    )
}

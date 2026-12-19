// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One tinyasr live-session event (see native/tinyasr/include/tinyasr.h). Unknown fields are ignored. */
@Serializable
internal data class LiveEvent(
    val type: String = "",
    val words: List<AsrWord> = emptyList(),
    val open: List<AsrWord> = emptyList(),
    val tail: List<AsrWord> = emptyList(),
    /** EOU events only: audio-session time (s) and end-of-utterance probability. */
    val at: Double? = null,
    val p: Float? = null,
)

/**
 * Accumulates tinyasr live-session events into the preview text shown while recording:
 * committed words (final, appended once) followed by the latest partial (`open` re-decode + `tail` streaming
 * words, replaced wholesale by every new partial). A `replace` event (paragraph formatting at finish) swaps all
 * committed words and drops the stale partial. `language` events carry no text; `eou` events
 * feed the adaptive endpoint hint (0.1.15) instead of being ignored.
 *
 * Stability rules (Telegram-style live text must not flicker or eat itself):
 * - **Overlap de-duplication.** A commit whose head repeats the tail of what is already committed (the
 *   re-decode of the last segment often re-emits its final words) contributes only its new words; the
 *   same stripping applies to a partial that re-states committed words, and to a stale partial left
 *   behind by a commit. Comparison ignores case and edge punctuation, so "سلام." matches "سلام".
 * - **No severe partial regression.** A partial that suddenly shrinks to less than half of the previous
 *   partial (a re-decode hiccup) is ignored unless the same batch carried a fresh commit/replace that
 *   explains the shrink; the displayed text keeps the longer reading instead of collapsing.
 * - **Committed is final.** Nothing except `replace` (and an explicit [reset]) ever removes committed
 *   words; partial churn can only ever change the uncommitted tail.
 *
 * Preview only: this text is never inserted into the target field; the final transcript still comes from the
 * whole-recording pass. Not thread-safe; drive it from the ASR thread.
 */
class LivePreview {
    private val committed = ArrayList<AsrWord>()
    private var partial: List<AsrWord> = emptyList()
    private var previousPartial: List<AsrWord> = emptyList()

    /**
     * Total settled head words (native-committed + stable partial head) shown bold on the
     * card. Native commits only arrive at a sentence end or a long forced cut (0.1.5 log:
     * committedWords stayed 0 until push 80/140 while partialWords reached 13/14, then
     * jumped), so two consecutive re-decodes agreeing on the partial head also settle it,
     * keeping the last [UNSTABLE_TAIL_WORDS] words unsettled. This count is monotonic for
     * the whole take: a native commit absorbing stable words must not reset it (0.1.9 log:
     * stableWords 3 -> 1 and 7 -> 6 across commits, and 0 with settledWords=8 at finish).
     * Display state only — it never freezes text against a later native commit.
     */
    var stableWordCount: Int = 0
        private set

    /** Committed + partial text so far, joined like the final transcript. */
    val text: String
        get() = AsrText.joinWords(committed + partial)

    /** Characters of [text] that are native-committed or stable; the rest is the live tail. */
    val stableCharCount: Int
        get() = AsrText.joinWords(
            committed + partial.take((stableWordCount - committed.size).coerceAtLeast(0))
        ).length

    /**
     * Word counts for diagnostics; safe to log (never the words themselves).
     * [nativeCommittedWordCount] = words tinyasr itself committed (final).
     * [stableWordCount] = total settled head (native commits plus the partial head two
     * re-decodes agree on), shown bold on the card and monotonic for the whole take.
     * [shownSettledWordCount] is the same boundary capped at the words currently shown.
     */
    val nativeCommittedWordCount: Int get() = committed.size
    val shownSettledWordCount: Int
        get() = minOf(maxOf(stableWordCount, committed.size), committed.size + partial.size)
    @Deprecated("Use shownSettledWordCount; this mixed native commits with stable display words")
    val committedWordCount: Int get() = shownSettledWordCount
    val partialWordCount: Int
        get() = (committed.size + partial.size - shownSettledWordCount).coerceAtLeast(0)

    /** Latest tinyasr end-of-utterance probability (p > 0.5: sentence ends), or null. */
    var lastEouP: Float? = null
        private set
    /** Audio-session time (s) of the latest EOU event. */
    var lastEouAtSec: Double? = null
        private set
    /** Wall-clock time of the latest native sentence commit (adaptive endpoint fallback:
     *  the fa/az packs have no EOU head, verified by host smoke in 0.1.15). */
    var lastCommitAtMs: Long? = null
        private set
    /** Wall-clock time the shown text last changed; drives the stable-text endpoint (0.1.16). */
    var textStableSinceMs: Long = 0L
        private set

    /** Decode score over the shown words (native logp patch): lets auto fa/az score the
     *  prior language from the live-final instead of re-decoding it (0.1.16). */
    val logpSum: Double get() = (committed + partial).sumOf { it.lp }
    val tokenCount: Int get() = (committed + partial).sumOf { it.nt }
    val wordCount: Int get() = (committed + partial).count { it.text.isNotBlank() }

    /**
     * Adaptive-endpoint hint snapshot for the recorder. A fresh partial with new words
     * after an EOU means speech resumed, so the EOU is cleared there (see applyPartial);
     * the detector also invalidates on confirmed speech and by age.
     */
    fun endpointHint(nowMs: Long): ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint.Hint =
        ir.tipstopnetwork.tipvoice.audio.AdaptiveEndpoint.Hint(
            eouP = lastEouP,
            eouAtSec = lastEouAtSec,
            committedWords = nativeCommittedWordCount,
            stableWords = shownSettledWordCount,
            partialWords = partialWordCount,
            lastWord = (committed + partial).lastOrNull()?.text ?: "",
            receivedAtMs = nowMs,
            commitAgeMs = lastCommitAtMs?.let { nowMs - it },
            finalPunctuation = (committed + partial).lastOrNull()?.text
                ?.trimEnd()?.lastOrNull() in setOf('.', '؟', '!', '…', '?'),
            textStableSinceMs = textStableSinceMs,
        )

    /**
     * Applies one JSON array of events as returned by a session push/finish and returns the new [text].
     * Null, blank or malformed input leaves the preview untouched.
     */
    fun apply(eventsJson: String?): String {
        val before = text
        if (!eventsJson.isNullOrBlank()) {
            val events = runCatching { json.decodeFromString<List<LiveEvent>>(eventsJson) }.getOrNull()
            if (events != null) {
                // A commit/replace in this batch legitimises a shrinking partial (the words moved
                // into committed, or the whole text was reformatted); without one it is a hiccup.
                var settledInBatch = false
                for (event in events) {
                    when (event.type) {
                        "commit" -> {
                            appendCommitted(event.words)
                            lastCommitAtMs = System.currentTimeMillis()
                            settledInBatch = true
                            // The commit may have absorbed (part of) the standing partial; drop the
                            // now-duplicated head so the words are not shown twice.
                            partial = stripCommittedOverlap(partial)
                            previousPartial = emptyList()
                            // The commit absorbed stable words; the settled head only grows.
                            stableWordCount = maxOf(stableWordCount, committed.size)
                        }
                        "partial" -> applyPartial(event.open + event.tail, settledInBatch)
                        "replace" -> {
                            committed.clear()
                            committed.addAll(event.words)
                            partial = emptyList()
                            previousPartial = emptyList()
                            stableWordCount = maxOf(stableWordCount, committed.size)
                            settledInBatch = true
                        }
                        "eou" -> {
                            lastEouP = event.p
                            lastEouAtSec = event.at
                        }
                        // "language" / anything unknown: no preview text.
                        else -> Unit
                    }
                }
            }
        }
        if (text != before) textStableSinceMs = System.currentTimeMillis()
        return text
    }

    fun reset() {
        committed.clear()
        partial = emptyList()
        previousPartial = emptyList()
        stableWordCount = 0
        lastEouP = null
        lastEouAtSec = null
        lastCommitAtMs = null
        textStableSinceMs = 0L
    }

    /** Appends only the part of [words] that does not repeat the committed tail. */
    private fun appendCommitted(words: List<AsrWord>) {
        if (words.isEmpty()) return
        val overlap = overlapLength(committed, words)
        committed.addAll(words.subList(overlap, words.size))
    }

    private fun applyPartial(words: List<AsrWord>, settledInBatch: Boolean) {
        val candidate = stripCommittedOverlap(words)
        // New partial words after an EOU: the speaker resumed; the old hint is stale.
        if (candidate.size > partial.size) {
            lastEouP = null
            lastEouAtSec = null
            lastCommitAtMs = null
        }
        if (!settledInBatch && isSevereRegression(partial, candidate)) return
        previousPartial = partial
        partial = candidate
        // Monotonic, rate-limited stability (0.1.6 log: stableWords fell 8 -> 1, then jumped
        // to 13; 0.1.9 log: commits reset it 3 -> 1 and 7 -> 6). The settled head is a total
        // across committed + partial, never retreats, and grows by at most a few words per
        // re-decode, so the card colour boundary glides instead of flickering or leaping.
        val agreedTotal = committed.size + stablePrefixLength(previousPartial, candidate)
        stableWordCount = maxOf(
            stableWordCount,
            committed.size,
            minOf(agreedTotal, stableWordCount + MAX_STABLE_GROWTH_WORDS),
        )
    }

    /**
     * Head words two consecutive partials agree on (normalised), never including the last
     * [UNSTABLE_TAIL_WORDS] words: the tail is where re-decodes still revise themselves.
     */
    private fun stablePrefixLength(previous: List<AsrWord>, current: List<AsrWord>): Int {
        if (previous.isEmpty() || current.size <= UNSTABLE_TAIL_WORDS) return 0
        var common = 0
        val limit = minOf(previous.size, current.size)
        while (common < limit &&
            normalize(previous[common].text) == normalize(current[common].text)
        ) {
            common++
        }
        return minOf(common, current.size - UNSTABLE_TAIL_WORDS).coerceAtLeast(0)
    }

    /** [words] without a head that repeats the committed tail. */
    private fun stripCommittedOverlap(words: List<AsrWord>): List<AsrWord> {
        if (words.isEmpty() || committed.isEmpty()) return words
        val overlap = overlapLength(committed, words)
        return if (overlap == 0) words else words.subList(overlap, words.size)
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }

        /**
         * Largest k such that the last k words of [committed] equal the first k words of [incoming]
         * (normalised). This is the segment-merge overlap: a re-decoded segment re-emits the words it
         * shares with the previous one, and only the non-overlapping remainder is new.
         */
        fun overlapLength(committed: List<AsrWord>, incoming: List<AsrWord>): Int {
            val max = minOf(committed.size, incoming.size)
            for (k in max downTo 1) {
                var matches = true
                for (i in 0 until k) {
                    if (normalize(committed[committed.size - k + i].text) != normalize(incoming[i].text)) {
                        matches = false
                        break
                    }
                }
                if (matches) return k
            }
            return 0
        }

        /** Case- and edge-punctuation-insensitive word form for overlap comparison. */
        fun normalize(word: String): String =
            word.trim().trim { it in EDGE_PUNCTUATION }.lowercase()

        private const val EDGE_PUNCTUATION = ".,!?؟،؛;:…\"'«»()[]{}<>-–—"

        /**
         * True when [candidate] collapses to less than half of [previous] (by visible characters, so
         * joined scripts count too) without anything having been committed in between. Small edits and
         * one-word corrections are normal re-decode churn and always pass.
         */
        fun isSevereRegression(previous: List<AsrWord>, candidate: List<AsrWord>): Boolean {
            val before = visibleChars(previous)
            if (before < MIN_REGRESSION_CHARS) return false
            val after = visibleChars(candidate)
            return after * 2 < before
        }

        fun visibleChars(words: List<AsrWord>): Int =
            words.sumOf { w -> w.text.count { !it.isWhitespace() } }

        /** Below this many visible characters a shrink is a correction, not a collapse. */
        const val MIN_REGRESSION_CHARS = 8

        /** Tail words of a partial that are never shown as stable; re-decodes revise these. */
        const val UNSTABLE_TAIL_WORDS = 3

        /** Most words the stable head may advance per re-decode (no 1 -> 13 leaps on the card). */
        const val MAX_STABLE_GROWTH_WORDS = 4
    }
}

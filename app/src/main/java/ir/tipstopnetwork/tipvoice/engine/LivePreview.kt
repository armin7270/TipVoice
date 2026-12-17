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
)

/**
 * Accumulates tinyasr live-session events into the preview text shown while recording:
 * committed words (final, appended once) followed by the latest partial (`open` re-decode + `tail` streaming
 * words, replaced wholesale by every new partial). A `replace` event (paragraph formatting at finish) swaps all
 * committed words and drops the stale partial. `language` / `eou` events carry no text and are ignored.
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
     * Words at the head of the partial that two consecutive re-decodes agree on, keeping the
     * last [UNSTABLE_TAIL_WORDS] words unsettled. Native commits only arrive at a sentence
     * end or a long forced cut (0.1.5 log: committedWords stayed 0 until push 80/140 while
     * partialWords reached 13/14, then jumped), so the card looked uncommitted for most of a
     * sentence even though its head had long stopped changing. This stable prefix is display
     * state only — it never freezes text against a later native commit, which stays final.
     */
    var stableWordCount: Int = 0
        private set

    /** Committed + partial text so far, joined like the final transcript. */
    val text: String
        get() = AsrText.joinWords(committed + partial)

    /** Characters of [text] that are native-committed or stable; the rest is the live tail. */
    val stableCharCount: Int
        get() = AsrText.joinWords(committed + partial.take(stableWordCount)).length

    /**
     * Word counts for diagnostics; safe to log (never the words themselves).
     * [nativeCommittedWordCount] = words tinyasr itself committed (final).
     * [stableWordCount] = extra head words of the partial two re-decodes agree on
     * (display-only, shown bold on the card). [shownSettledWordCount] is their sum —
     * the card's bold boundary. The old log name committedWords mixed the two, which
     * read as committed=22 vs stable=12 in the 0.1.7 log and misled the audit.
     */
    val nativeCommittedWordCount: Int get() = committed.size
    val shownSettledWordCount: Int get() = committed.size + minOf(stableWordCount, partial.size)
    @Deprecated("Use shownSettledWordCount; this mixed native commits with stable display words")
    val committedWordCount: Int get() = shownSettledWordCount
    val partialWordCount: Int get() = (partial.size - stableWordCount).coerceAtLeast(0)

    /**
     * Applies one JSON array of events as returned by a session push/finish and returns the new [text].
     * Null, blank or malformed input leaves the preview untouched.
     */
    fun apply(eventsJson: String?): String {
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
                            settledInBatch = true
                            // The commit may have absorbed (part of) the standing partial; drop the
                            // now-duplicated head so the words are not shown twice.
                            partial = stripCommittedOverlap(partial)
                            previousPartial = emptyList()
                            stableWordCount = 0
                        }
                        "partial" -> applyPartial(event.open + event.tail, settledInBatch)
                        "replace" -> {
                            committed.clear()
                            committed.addAll(event.words)
                            partial = emptyList()
                            previousPartial = emptyList()
                            stableWordCount = 0
                            settledInBatch = true
                        }
                        // "language" / "eou" / anything unknown: no preview text.
                        else -> Unit
                    }
                }
            }
        }
        return text
    }

    fun reset() {
        committed.clear()
        partial = emptyList()
        previousPartial = emptyList()
        stableWordCount = 0
    }

    /** Appends only the part of [words] that does not repeat the committed tail. */
    private fun appendCommitted(words: List<AsrWord>) {
        if (words.isEmpty()) return
        val overlap = overlapLength(committed, words)
        committed.addAll(words.subList(overlap, words.size))
    }

    private fun applyPartial(words: List<AsrWord>, settledInBatch: Boolean) {
        val candidate = stripCommittedOverlap(words)
        if (!settledInBatch && isSevereRegression(partial, candidate)) return
        previousPartial = partial
        partial = candidate
        // Monotonic, rate-limited stability (0.1.6 device log: stableWords fell 8 -> 1 when a
        // re-decode revised an early word, then jumped to 13). The stable head never retreats
        // within a partial and grows by at most a few words per re-decode, so the card colour
        // boundary glides instead of flickering or leaping. A native commit/replace still
        // resets it, because those words move into committed.
        val agreed = stablePrefixLength(previousPartial, candidate)
        stableWordCount = maxOf(
            stableWordCount,
            minOf(agreed, stableWordCount + MAX_STABLE_GROWTH_WORDS),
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

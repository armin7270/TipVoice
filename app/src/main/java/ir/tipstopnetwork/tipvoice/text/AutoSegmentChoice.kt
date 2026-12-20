// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

/**
 * Segment-level automatic fa/az choice (0.1.19). Whole-take choice fails on a
 * mixed dictation: the 2026-12-19 20:20 device witness was a Persian sentence
 * followed by an Azerbaijani one — fa won the whole take (score -0.351 vs az
 * -0.537, because the az decode only covered the Azerbaijani tail) and the
 * Azerbaijani part was inserted Persian-mangled. Now each speech segment
 * (checkpointed at sentence pauses during the take, both packs whole-decoded
 * speculatively) is scored on its own with [AutoLanguageChoice], and the final
 * text is the winners joined in order, each finished with only its own
 * language's corrections.
 *
 * A short/uncertain segment does not flip on its own: when its margin is small
 * it adopts the surrounding language (both neighbours agreeing, else the
 * previous segment), so a two-word aside or a mid-sentence pause checkpoint
 * cannot switch the language spuriously. A clear margin always wins, which is
 * what lets a genuine fa→az (or az→fa) sentence switch through.
 */
object AutoSegmentChoice {

    data class SegmentInput(
        val fa: AutoLanguageChoice.Attempt,
        val az: AutoLanguageChoice.Attempt,
        val speechMs: Long,
    )

    data class SegmentDecision(
        val index: Int,
        val decision: AutoLanguageChoice.Decision,
        /** True when neighbour smoothing overrode the segment's own winner. */
        val smoothed: Boolean = false,
    ) {
        val winnerCode: String get() = decision.winner.attempt.code
        val winnerText: String get() = decision.winner.attempt.text
    }

    /** Margin below which a short segment follows its neighbours instead. */
    const val SHORT_SEGMENT_MARGIN = 0.6

    /** Winner word count at/below which a segment counts as short. */
    const val SHORT_SEGMENT_WORDS = 3

    fun chooseAll(segments: List<SegmentInput>, prior: String): List<SegmentDecision> {
        if (segments.isEmpty()) return emptyList()
        val raw = segments.mapIndexed { i, seg ->
            SegmentDecision(i, AutoLanguageChoice.choose(seg.fa, seg.az, seg.speechMs, prior))
        }
        if (raw.size == 1) return raw
        return raw.mapIndexed { i, seg ->
            val winnerWords = seg.decision.winner.attempt.wordCount
            val short = winnerWords in 1..SHORT_SEGMENT_WORDS || segments[i].speechMs < 1_500
            if (!short || seg.decision.margin >= SHORT_SEGMENT_MARGIN) return@mapIndexed seg
            val prev = raw.getOrNull(i - 1)?.winnerCode
            val next = raw.getOrNull(i + 1)?.winnerCode
            val neighbour = when {
                prev != null && prev == next -> prev
                prev != null && next == null -> prev
                prev == null && next != null -> next
                else -> null // neighbours disagree: a real switch point, keep own winner
            }
            // Never smooth onto a blank side: blank is decisive evidence the
            // forced language did not match this segment (0.1.23).
            if (neighbour == null || neighbour == seg.winnerCode ||
                seg.decision.loser.attempt.text.isBlank()
            ) seg
            else SegmentDecision(
                i,
                AutoLanguageChoice.Decision(
                    winner = seg.decision.loser,
                    loser = seg.decision.winner,
                    margin = seg.decision.margin,
                    usedPrior = seg.decision.usedPrior,
                ),
                smoothed = true,
            )
        }
    }

    /**
     * Joins finished segment texts in order: exact word overlap at a boundary
     * (the tail segment re-decodes a small overlap) is de-duplicated, segments
     * are space-joined, and a language switch without terminal punctuation
     * gets a sentence stop so the two sentences do not run together. Same-
     * language segments (a mid-sentence pause checkpoint) get no invented
     * punctuation.
     */
    fun joinSegments(parts: List<Pair<String, String>>): String {
        var out = ""
        var outCode: String? = null
        for ((code, rawText) in parts) {
            val text = rawText.trim()
            if (text.isEmpty()) continue
            if (out.isEmpty()) {
                out = text
                outCode = code
                continue
            }
            val merged = mergeOverlap(out, text)
            out = when {
                merged != null -> merged
                outCode != code && out.last() !in ".!?؟…:؛" -> "$out. $text"
                else -> "$out $text"
            }
            outCode = code
        }
        return out
    }

    /** Returns base+next with the longest exact word overlap removed, or null
     *  when there is no overlap to remove. */
    private fun mergeOverlap(base: String, next: String): String? {
        val a = base.split(Regex("\\s+"))
        val b = next.split(Regex("\\s+"))
        val maxOverlap = minOf(a.size, b.size, 6)
        for (k in maxOverlap downTo 1) {
            // Compare ignoring trailing punctuation on the base side.
            val aTail = a.takeLast(k).map { it.trimEnd('.', '!', '?', '؟', '،', ',') }
            if (aTail == b.take(k)) return (a + b.drop(k)).joinToString(" ")
        }
        return null
    }
}

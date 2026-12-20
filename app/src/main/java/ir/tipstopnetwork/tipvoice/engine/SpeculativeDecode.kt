// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import ir.tipstopnetwork.tipvoice.network.SttResult

/**
 * Speculative decode (0.1.16). Armin's 0.1.15 device logs: adaptive endpoint stopped
 * after ~1.9 s of silence, then BOTH packs re-decoded sequentially (616+612 ms /
 * 400+411 ms), so speech-end to insert stayed ~3.2-3.5 s. Now, in automatic fa/az
 * mode, the non-prior pack starts decoding the buffered audio during the trailing
 * silence, so at the endpoint both attempts are ready. 0.1.18: BOTH packs
 * whole-decode speculatively (other first, then prior) — scoring/inserting the
 * prior from the incremental live-final was fast but misspelled on device.
 *
 * Safety: a generation gate. Speech resuming after the snapshot invalidates the
 * speculative result — it is discarded, recording continues, and a fresh checkpoint
 * may start a new one. A stale result can therefore never be inserted, and no audio
 * is lost: the recorder buffer is untouched, only a copy is decoded.
 */
class SpeculativeGate {
    private var generation = 0
    private var active = false

    /** Starts a speculative decode; returns its generation token. */
    @Synchronized fun begin(): Int {
        active = true
        return ++generation
    }

    /** Speech resumed (or recording ended otherwise): any in-flight result is stale. */
    @Synchronized fun invalidate(): Boolean {
        if (!active) return false
        active = false
        generation++
        return true
    }

    @Synchronized fun isCurrent(token: Int): Boolean = active && token == generation

    /** Consumes the result at the endpoint; false when it was invalidated meanwhile. */
    @Synchronized fun consume(token: Int): Boolean {
        if (!isCurrent(token)) return false
        active = false
        return true
    }

    @Synchronized fun reset() {
        active = false
        generation++
    }
}

/** A finished speculative decode of one pack, ready for the auto fa/az scorer. */
data class SpeculativeAttempt(
    /** Language code decoded ("fa" or "az") — always the non-prior language. */
    val code: String,
    val packId: String,
    val result: SttResult,
    /** Wall time the decode itself took (mostly overlapped with the silence wait). */
    val decodeMs: Long,
    /** Trailing silence already elapsed when the decode started. */
    val startedAtSilenceMs: Long,
    /** Raw PCM sample range this attempt covers (0.1.17 segments); -1 = whole take. */
    val coveredFromSample: Int = 0,
    val coveredToSample: Int = -1,
    /** How many checkpoint segments were merged into this attempt. */
    val segmentCount: Int = 1,
)

/**
 * Periodic speculative checkpoints (0.1.17). The 0.1.16 silence checkpoint only
 * helps silence endpoints: the 2026-12-19 14:26 witness was a 16 s take stopped
 * by manual tap, so the non-prior pack whole-decoded after the tap and
 * finalPass hit ~5 s. Now, during a long automatic take, the non-prior pack
 * decodes the audio in segments at checkpoints (stable-commit pauses when
 * they come, otherwise forced by speech length), on a separate engine thread
 * so the live session is never queued behind it. At the stop — manual or
 * endpoint — only the short tail since the last checkpoint is decoded, the
 * segments merge into one attempt, and the prior language still comes from
 * the live-final. A segment covers past audio only, so speech resuming never
 * invalidates it; it just means another segment/tail follows. Anything
 * doubtful (a segment failed, coverage gaps) falls back to the whole decode.
 */
object SpeculativeCheckpointPolicy {
    /** Speech since the last checkpoint before a pause checkpoint may fire.
     *  0.1.19: sentence-level language choice needs sentence-sized segments,
     *  so a pause checkpoint fires after ~1.2 s of speech, not only on long
     *  takes; neighbour smoothing keeps a mid-sentence pause from flipping
     *  the language. */
    const val MIN_SEGMENT_SPEECH_MS = 1_200L

    /** Pause length that counts as a stable-commit boundary for a checkpoint. */
    const val PAUSE_CHECKPOINT_MS = 350L

    /** Forced checkpoint when speech runs this long without a usable pause. */
    const val MAX_SEGMENT_SPEECH_MS = 9_000L

    /** Tail overlap re-decoded at the stop so a boundary word is not split. */
    const val TAIL_OVERLAP_MS = 400L

    fun shouldCheckpoint(
        speechSinceCheckpointMs: Long,
        currentSilenceMs: Long,
        checkpointInFlight: Boolean,
    ): Boolean {
        if (checkpointInFlight) return false
        if (speechSinceCheckpointMs >= MAX_SEGMENT_SPEECH_MS) return true
        return speechSinceCheckpointMs >= MIN_SEGMENT_SPEECH_MS &&
            currentSilenceMs >= PAUSE_CHECKPOINT_MS
    }
}

/** Merging checkpoint segment decodes into one scorer attempt (pure, tested). */
object SpeculativeSegments {

    /**
     * Merges segment attempts (in audio order) plus an optional tail attempt
     * decoded with [SpeculativeCheckpointPolicy.TAIL_OVERLAP_MS] of overlap.
     * Overlapping words at the tail boundary are de-duplicated by exact word
     * sequence match; scores/tokens/words sum, with the duplicated overlap
     * words' share removed approximately by word fraction. Returns null when
     * any segment failed or coverage is not contiguous — the caller then
     * whole-decodes, exactly the pre-0.1.17 behaviour.
     */
    fun merge(segments: List<SpeculativeAttempt>): SpeculativeAttempt? {
        if (segments.isEmpty()) return null
        val first = segments.first()
        if (segments.any { it.code != first.code || it.packId != first.packId }) return null
        // Coverage must start at the beginning of the take; a missing head
        // would silently drop words, so it falls back to the whole decode.
        if (first.coveredFromSample > 0) return null
        // Contiguous coverage: each segment starts where the previous ended
        // (the tail may start earlier by the overlap, never later = a gap).
        for (i in 1 until segments.size) {
            val prevEnd = segments[i - 1].coveredToSample
            val start = segments[i].coveredFromSample
            if (prevEnd < 0 || start > prevEnd) return null
        }
        val successes = segments.map { it.result as? SttResult.Success ?: return null }
        var text = ""
        var logpSum = 0.0
        var hasLogp = true
        var tokenCount = 0
        var wordCount = 0
        var audioMs = 0L
        for (s in successes) {
            val merged = mergeText(text, s.text)
            val dupWords = wordCountOf(text) + wordCountOf(s.text) - wordCountOf(merged)
            text = merged
            // 0.1.23 root fix: a blank segment (tokens=0, logpSum=null — the
            // forced language did not match that segment's speech) contributes
            // zero, it must not poison the merged score. Armin's 2026-12-20
            // 19:59 log: segment 1 az blank made the whole merged az attempt
            // logpSum=null, the scorer substituted fake defaults
            // (meanLp=-1.2, lpPerSec=-6) and fa won a 17 s Azerbaijani take
            // -0.162 vs -1.440. Only a segment WITH tokens but no score
            // poisons the merge.
            if (s.logpSum == null) {
                if (s.tokenCount > 0) hasLogp = false
            } else logpSum += s.logpSum
            tokenCount += s.tokenCount
            wordCount += s.wordCount
            audioMs += s.audioMs
            if (dupWords > 0 && s.wordCount > 0) {
                // Remove the duplicated overlap share from the tail's counts.
                val frac = dupWords.toDouble() / s.wordCount
                wordCount -= dupWords
                tokenCount -= (s.tokenCount * frac).toInt()
                if (s.logpSum != null) logpSum -= s.logpSum * frac
            }
        }
        return SpeculativeAttempt(
            code = first.code,
            packId = first.packId,
            result = SttResult.Success(
                text = text,
                latencyMs = successes.sumOf { it.latencyMs },
                detectedLanguage = first.code,
                logpSum = if (hasLogp && tokenCount > 0) logpSum else null,
                tokenCount = tokenCount,
                wordCount = wordCount,
                audioMs = audioMs,
            ),
            decodeMs = segments.sumOf { it.decodeMs },
            startedAtSilenceMs = first.startedAtSilenceMs,
            coveredFromSample = first.coveredFromSample,
            coveredToSample = segments.last().coveredToSample,
            segmentCount = segments.size,
        )
    }

    /** Joins [next] onto [base], dropping the longest exact word overlap. */
    fun mergeText(base: String, next: String): String {
        val a = base.trim()
        val b = next.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val aWords = a.split(Regex("\\s+"))
        val bWords = b.split(Regex("\\s+"))
        val maxOverlap = minOf(aWords.size, bWords.size, 6)
        for (k in maxOverlap downTo 1) {
            if (aWords.takeLast(k) == bWords.take(k)) {
                return (aWords + bWords.drop(k)).joinToString(" ")
            }
        }
        return "$a $b"
    }

    private fun wordCountOf(text: String): Int =
        text.split(Regex("\\s+")).count { it.isNotBlank() }
}

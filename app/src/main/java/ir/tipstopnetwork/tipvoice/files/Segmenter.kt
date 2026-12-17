// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import kotlinx.serialization.Serializable
import kotlin.math.sqrt

/** A piece of the recording, in 16 kHz samples. */
@Serializable
data class Span(val start: Long, val end: Long) {
    val length: Long get() = end - start
    val startMs: Long get() = start * 1000 / Pcm.RATE
    val endMs: Long get() = end * 1000 / Pcm.RATE
}

/**
 * Splits a long recording into pieces at pauses. It measures energy in 30 ms frames, finds quiet stretches, and
 * cuts in the quietest stretch once a piece is at least [minSeconds] long, never letting a piece pass [maxSeconds]
 * (a hard cut then lands on the quietest frame near the limit). Leading and trailing silence of each piece is kept
 * short, and pieces that are silence only are dropped. The engines' own VAD then works inside each piece.
 */
class Segmenter(
    private val minSeconds: Double = 8.0,
    private val maxSeconds: Double = 28.0,
    private val pauseMs: Int = 300,
) {
    companion object {
        const val FRAME = Pcm.RATE * 30 / 1000 // 480 samples
        /** Server requests: well under the 25 MB API limit (28 s of 16 kHz WAV is about 0.9 MB). */
        fun forServer() = Segmenter(minSeconds = 8.0, maxSeconds = 28.0)
        /** tinyasr: a little longer; its own Silero VAD splits further inside each piece. */
        fun forDevice() = Segmenter(minSeconds = 12.0, maxSeconds = 30.0)
    }

    /** Frame RMS values for [samples]. */
    fun energies(samples: ShortArray): FloatArray {
        val frames = (samples.size + FRAME - 1) / FRAME
        return FloatArray(frames) { f ->
            val from = f * FRAME
            val to = minOf(samples.size, from + FRAME)
            var sum = 0.0
            for (i in from until to) { val v = samples[i].toDouble(); sum += v * v }
            sqrt(sum / maxOf(1, to - from)).toFloat()
        }
    }

    fun split(samples: ShortArray): List<Span> = splitEnergies(energies(samples), samples.size.toLong())

    /** Works on frame energies only, so long files can be measured in chunks. */
    fun splitEnergies(e: FloatArray, totalSamples: Long): List<Span> {
        if (e.isEmpty()) return emptyList()
        val sorted = e.sortedArray()
        val noise = sorted[(sorted.size * 0.1).toInt().coerceAtMost(sorted.size - 1)]
        val loud = sorted[(sorted.size * 0.9).toInt().coerceAtMost(sorted.size - 1)]
        // A loud recording with almost no dynamic range (talk or music with no pauses) is all "speech";
        // otherwise speech is clearly above the quietest tenth of the file.
        val threshold = if (loud > 300f && loud < noise * 2f) noise * 0.5f
        else maxOf(noise * 2.5f, noise + (loud - noise) * 0.15f, 120f)
        val speech = BooleanArray(e.size) { e[it] > threshold }
        if (speech.none { it }) return emptyList()

        val minF = (minSeconds * 1000 / 30).toInt()
        val maxF = (maxSeconds * 1000 / 30).toInt()
        val pauseF = maxOf(1, pauseMs / 30)
        val pad = 6 // 180 ms kept around speech

        val spans = mutableListOf<Span>()
        var start = speech.indexOfFirst { it }.let { maxOf(0, it - pad) }
        while (start < e.size) {
            val hardEnd = minOf(e.size, start + maxF)
            if (hardEnd == e.size && e.size - start <= maxF) {
                spans += Span(start.toLong() * FRAME, totalSamples)
                break
            }
            // Best cut: the middle of the longest pause after minF, else the quietest frame before hardEnd.
            var cut = -1
            var bestLen = 0
            var i = start + minF
            while (i < hardEnd) {
                if (!speech[i]) {
                    var j = i
                    while (j < hardEnd && !speech[j]) j++
                    val len = j - i
                    if (len >= pauseF && len > bestLen) { bestLen = len; cut = i + len / 2 }
                    i = j
                } else i++
            }
            if (cut < 0) {
                val from = start + maxOf(1, maxF * 3 / 4)
                cut = (from until hardEnd).minByOrNull { e[it] } ?: hardEnd
            }
            spans += Span(start.toLong() * FRAME, minOf(totalSamples, cut.toLong() * FRAME))
            start = cut
        }
        // Trim silence at the edges and drop silent pieces.
        return spans.mapNotNull { s ->
            val f0 = (s.start / FRAME).toInt()
            val f1 = ((s.end + FRAME - 1) / FRAME).toInt().coerceAtMost(e.size)
            val first = (f0 until f1).firstOrNull { speech[it] } ?: return@mapNotNull null
            val last = (f0 until f1).last { speech[it] }
            Span(maxOf(s.start, (first - pad).toLong() * FRAME), minOf(s.end, (last + 1 + pad).toLong() * FRAME))
        }
    }
}

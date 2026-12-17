// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SegmenterTest {
    private val rate = Pcm.RATE

    /** "Speech": loud noise bursts. Silence: faint noise. Returns the samples and each burst's [start, end) in samples. */
    private fun synth(pattern: List<Pair<Double, Boolean>>, seed: Int = 1): Pair<ShortArray, List<LongRange>> {
        val rnd = Random(seed)
        val out = ArrayList<Short>()
        val bursts = ArrayList<LongRange>()
        for ((sec, loud) in pattern) {
            val n = (sec * rate).toInt()
            val start = out.size.toLong()
            repeat(n) { out += (rnd.nextInt(-1, 2) * (if (loud) rnd.nextInt(3000, 9000) else rnd.nextInt(0, 40))).toShort() }
            if (loud) bursts += start until out.size.toLong()
        }
        return out.toShortArray() to bursts
    }

    @Test fun cutsAtPausesAndRespectsTheCap() {
        // Two minutes of 2-6 s utterances separated by 0.4-1.2 s pauses.
        val rnd = Random(7)
        val pattern = ArrayList<Pair<Double, Boolean>>()
        pattern += 0.8 to false
        var total = 0.8
        while (total < 120) {
            val talk = 2.0 + rnd.nextDouble() * 4; val pause = 0.4 + rnd.nextDouble() * 0.8
            pattern += talk to true; pattern += pause to false; total += talk + pause
        }
        val (samples, bursts) = synth(pattern)
        val spans = Segmenter.forServer().split(samples)
        assertTrue("got ${spans.size}", spans.size in 4..20)
        spans.forEach { assertTrue("span ${it.length / rate.toDouble()} s", it.length <= 28L * rate) }
        // Ordered, non-overlapping.
        spans.zipWithNext().forEach { (a, b) -> assertTrue(a.end <= b.start) }
        // No cut lands inside an utterance (cuts are inside pauses, with the 180 ms padding allowed).
        val pad = 6 * Segmenter.FRAME
        for (s in spans) for (b in bursts) {
            val cutsInside = (s.start > b.first + pad && s.start < b.last - pad) || (s.end > b.first + pad && s.end < b.last - pad)
            assertTrue("span $s cuts burst $b", !cutsInside)
        }
        // Every utterance is covered.
        for (b in bursts) {
            val mid = (b.first + b.last) / 2
            assertTrue("burst $b uncovered", spans.any { mid in it.start until it.end })
        }
        // Timestamps are in milliseconds of the original.
        assertEquals(spans.first().start * 1000 / rate, spans.first().startMs)
    }

    @Test fun hardCutsWhenThereIsNoPause() {
        val (samples, _) = synth(listOf(70.0 to true))
        val spans = Segmenter(minSeconds = 8.0, maxSeconds = 28.0).split(samples)
        assertTrue(spans.size >= 3)
        spans.forEach { assertTrue(it.length <= 28L * rate) }
        assertTrue(spans.sumOf { it.length } >= samples.size - rate) // nothing meaningful dropped
    }

    @Test fun shortFileIsOneSpanTrimmed() {
        val (samples, _) = synth(listOf(2.0 to false, 5.0 to true, 3.0 to false))
        val spans = Segmenter.forServer().split(samples)
        assertEquals(1, spans.size)
        assertTrue(spans[0].start in (2 * rate - 7 * Segmenter.FRAME).toLong()..(2 * rate).toLong())
        assertTrue(spans[0].end in (7 * rate).toLong()..(7 * rate + 7 * Segmenter.FRAME).toLong())
    }

    @Test fun silenceGivesNothing() {
        val (samples, _) = synth(listOf(10.0 to false))
        assertTrue(Segmenter.forServer().split(samples).isEmpty())
        assertTrue(Segmenter.forServer().split(ShortArray(0)).isEmpty())
    }

    @Test fun deviceSegmentsAreLonger() {
        val pattern = (0 until 30).flatMap { listOf(3.0 to true, 0.6 to false) }
        val (samples, _) = synth(pattern)
        val server = Segmenter.forServer().split(samples)
        val device = Segmenter.forDevice().split(samples)
        assertTrue(device.size < server.size)
        device.forEach { assertTrue(it.length <= 30L * rate) }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import ir.tipstopnetwork.tipvoice.network.SttResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class FileJobRunnerTest {
    @get:Rule val tmp = TemporaryFolder()

    /** 6 utterances of 4 s with 1 s pauses: about 30 s, split into a few pieces. */
    private fun syntheticPcm(utterances: Int = 6): ByteArray {
        val rnd = Random(3)
        val out = ArrayList<Short>()
        repeat(utterances) {
            repeat(Pcm.RATE) { out += rnd.nextInt(-20, 20).toShort() }
            repeat(4 * Pcm.RATE) { out += (rnd.nextInt(-1, 2) * rnd.nextInt(3000, 9000)).toShort() }
        }
        repeat(Pcm.RATE) { out += 0 }
        return Pcm.toLittleEndianBytes(out.toShortArray())
    }

    private val pcmBytes by lazy { syntheticPcm() }
    private var decodes = 0
    private val decoder = JobDecoder { _, pcm, progress -> decodes++; progress(0.5f); pcm.writeBytes(pcmBytes); progress(1f) }
    /** Small pieces so the synthetic file gives several. */
    private val segmenter = { _: FileJob -> Segmenter(minSeconds = 3.0, maxSeconds = 8.0) }

    private fun newStore(dir: File = tmp.root) = FileJobStore(dir)
    private fun FileJobStore.newJob(cleanup: Boolean = false) = create(
        sourceName = "lecture.m4a", sourceUri = "content://x/1", profileId = "p", profileName = "Phone",
        onDevice = true, language = null, guardLanguages = setOf("en"), cleanup = cleanup,
    )

    @Test fun runsToDoneWithTimestamps() = runTest {
        val store = newStore()
        val job = store.newJob()
        val calls = ArrayList<Int>()
        val runner = FileJobRunner(store, decoder, { wav, _ -> calls += wav.size; SttResult.Success("piece ${calls.size}", 5) }, segmenterFor = segmenter)
        runner.run(job.id)
        val done = store.get(job.id)!!
        assertEquals(JobStatus.DONE, done.status)
        assertTrue(done.prepared)
        assertTrue("segments ${done.segments.size}", done.segments.size >= 3)
        assertEquals(done.segments.size, calls.size)
        assertEquals((1..calls.size).map { "piece $it" }, done.paragraphs.map { it.text })
        assertEquals(31_000L, done.durationMs)
        // Timestamps follow the audio: the first utterance starts after 1 s of quiet (minus padding).
        assertTrue(done.paragraphs.first().startMs in 700L..1000L)
        assertEquals(done.paragraphs.map { it.startMs }.sorted(), done.paragraphs.map { it.startMs })
        assertEquals(1f, done.progress, 0f)
        assertFalse(store.pcmFile(job.id).exists())
        // Each request is a WAV of its piece: 44-byte header + 2 bytes per sample.
        assertEquals(44 + 2 * done.segments[0].span.length.toInt(), calls[0])
    }

    @Test fun guardCleansEachPiece() = runTest {
        val store = newStore()
        val job = store.newJob()
        FileJobRunner(store, decoder, { _, _ -> SttResult.Success("we we we we we we will start now", 1) }, segmenterFor = segmenter).run(job.id)
        val done = store.get(job.id)!!
        assertTrue(done.segments.all { it.text == "we will start now" && it.guarded })
    }

    @Test fun failureStopsAndResumeSkipsFinishedPieces() = runTest {
        val store = newStore()
        val job = store.newJob()
        var calls = 0
        var failAt = 2
        val engine = SegmentEngine { _, _ -> calls++; if (calls == failAt) SttResult.Error("server unreachable") else SttResult.Success("ok $calls", 1) }
        val runner = FileJobRunner(store, decoder, engine, segmenterFor = segmenter)
        runner.run(job.id)
        val failed = store.get(job.id)!!
        assertEquals(JobStatus.FAILED, failed.status)
        assertTrue(failed.error!!.contains("server unreachable"))
        assertTrue(failed.error!!.startsWith("Piece 2 of"))
        assertEquals(1, failed.doneSegments)
        assertTrue(failed.status.canResume)

        failAt = -1
        store.update(job.id) { it.copy(status = JobStatus.QUEUED) }
        runner.run(job.id)
        val done = store.get(job.id)!!
        assertEquals(JobStatus.DONE, done.status)
        assertEquals(1, decodes) // audio was not decoded again
        assertEquals(done.segments.size + 1, calls) // one failed call, every piece transcribed exactly once
        assertEquals("ok 1", done.segments[0].text)
        assertNull(done.error)
    }

    @Test fun cancelKeepsProgressAndResumes() = runTest {
        val store = newStore()
        val job = store.newJob()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val engine = SegmentEngine { _, _ ->
            calls++
            if (calls == 2) { gate.complete(Unit); kotlinx.coroutines.awaitCancellation() }
            SttResult.Success("t$calls", 1)
        }
        val runner = FileJobRunner(store, decoder, engine, segmenterFor = segmenter)
        val run = async { runner.run(job.id) }
        gate.await(); yield()
        run.cancel()
        runCatching { run.await() }
        val cancelled = store.get(job.id)!!
        assertEquals(JobStatus.CANCELLED, cancelled.status)
        assertEquals(1, cancelled.doneSegments)

        store.update(job.id) { it.copy(status = JobStatus.QUEUED) }
        FileJobRunner(store, decoder, { _, _ -> SttResult.Success("r", 1) }, segmenterFor = segmenter).run(job.id)
        val done = store.get(job.id)!!
        assertEquals(JobStatus.DONE, done.status)
        assertEquals("t1", done.segments[0].text)
        assertTrue(done.segments.drop(1).all { it.text == "r" })
    }

    @Test fun processDeathMarksRunningJobsInterrupted() {
        val store = newStore()
        val running = store.newJob()
        val queued = store.newJob()
        store.update(running.id) { it.copy(status = JobStatus.TRANSCRIBING) }
        val reopened = newStore()
        assertEquals(JobStatus.INTERRUPTED, reopened.get(running.id)!!.status)
        assertEquals(JobStatus.QUEUED, reopened.get(queued.id)!!.status)
        assertTrue(reopened.get(running.id)!!.status.canResume)
    }

    @Test fun cleanupRunsPerParagraphWhenOn() = runTest {
        val store = newStore()
        val on = store.newJob(cleanup = true)
        val off = store.newJob(cleanup = false)
        val cleaner = ParagraphCleaner { text, _ -> text.replaceFirstChar { it.uppercase() } + "." }
        val runner = FileJobRunner(store, decoder, { _, _ -> SttResult.Success("hello there", 1) }, cleaner, segmenterFor = segmenter)
        runner.run(on.id); runner.run(off.id)
        assertTrue(store.get(on.id)!!.segments.all { it.text == "Hello there." && it.cleaned })
        assertTrue(store.get(off.id)!!.segments.all { it.text == "hello there" && !it.cleaned })
    }

    @Test fun decodeErrorFailsWithMessage() = runTest {
        val store = newStore()
        val job = store.newJob()
        FileJobRunner(store, { _, _, _ -> throw java.io.IOException("This file has no audio track") }, { _, _ -> SttResult.Success("x", 1) }).run(job.id)
        val failed = store.get(job.id)!!
        assertEquals(JobStatus.FAILED, failed.status)
        assertEquals("This file has no audio track", failed.error)
        assertFalse(failed.prepared)
    }

    @Test fun storeEditsRenameAndDelete() {
        val store = newStore()
        val job = store.newJob()
        store.update(job.id) { it.copy(segments = listOf(JobSegment(0, 16000, "one"), JobSegment(16000, 32000, "two")), status = JobStatus.DONE) }
        store.setSegmentText(job.id, 1, "two, edited")
        store.rename(job.id, "  Lecture 3 ")
        val reopened = newStore()
        assertEquals("Lecture 3", reopened.get(job.id)!!.title)
        assertEquals(listOf("one", "two, edited"), reopened.get(job.id)!!.paragraphs.map { it.text })
        store.pcmFile(job.id).writeBytes(ByteArray(10))
        reopened.delete(job.id)
        assertNull(newStore().get(job.id))
        assertFalse(store.pcmFile(job.id).exists())
        assertEquals("lecture", FileJobStore.defaultTitle("lecture.m4a"))
    }
}

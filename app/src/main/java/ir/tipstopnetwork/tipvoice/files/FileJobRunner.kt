// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.text.AzerbaijaniText
import ir.tipstopnetwork.tipvoice.text.PersianTextNormalizer
import ir.tipstopnetwork.tipvoice.text.TranscriptGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.RandomAccessFile

/** Transcribes one piece (a 16 kHz mono WAV) for [job]. */
fun interface SegmentEngine {
    suspend fun transcribe(wav: ByteArray, job: FileJob): SttResult
}

/** Optional cleanup of one paragraph. Returns the text unchanged when cleanup is not set up. */
fun interface ParagraphCleaner {
    suspend fun clean(text: String, job: FileJob): String
}

/** Decodes the job's source into [pcm] (raw 16 kHz mono 16-bit little-endian); reports 0..1 progress. */
fun interface JobDecoder {
    suspend fun decode(job: FileJob, pcm: File, progress: (Float) -> Unit)
}

/**
 * The job state machine: QUEUED/INTERRUPTED -> DECODING -> TRANSCRIBING -> (CLEANING) -> DONE, with FAILED and
 * CANCELLED as resumable stops. Each step is saved, finished pieces are never redone, so a resume after a crash,
 * cancel or error carries on where it stopped.
 */
class FileJobRunner(
    private val store: FileJobStore,
    private val decoder: JobDecoder,
    private val engine: SegmentEngine,
    private val cleaner: ParagraphCleaner? = null,
    private val guardEnabled: Boolean = true,
    private val segmenterFor: (FileJob) -> Segmenter = { if (it.onDevice) Segmenter.forDevice() else Segmenter.forServer() },
) {
    suspend fun run(jobId: String) {
        var job = store.get(jobId) ?: return
        val startedAt = System.currentTimeMillis()
        LiveLog.add("file", "start format=${FileErrors.formatOf(job.sourceName)} onDevice=${job.onDevice} language=${job.language ?: "auto"}")
        try {
            val pcm = store.pcmFile(jobId)
            if (!job.prepared || !pcm.exists()) {
                job = store.update(jobId) { it.copy(status = JobStatus.DECODING, error = null, decodeProgress = 0f, segments = emptyList(), prepared = false) } ?: return
                decoder.decode(job, pcm) { p -> store.update(jobId) { it.copy(decodeProgress = p) } }
                currentCoroutineContext().ensureActive()
                val totalSamples = pcm.length() / 2
                if (totalSamples <= 0L) throw FileErrors.empty()
                if (totalSamples < Pcm.RATE / 3) throw FileErrors.tooShort()
                val spans = segmenterFor(job).splitEnergies(energiesOf(pcm), totalSamples)
                job = store.update(jobId) {
                    it.copy(
                        prepared = true, decodeProgress = 1f, durationMs = totalSamples * 1000 / Pcm.RATE,
                        segments = spans.map { s -> JobSegment(s.start, s.end) },
                    )
                } ?: return
                LiveLog.add("file", "decoded durationMs=${job.durationMs} segments=${job.segments.size}")
            }
            job = store.update(jobId) { it.copy(status = JobStatus.TRANSCRIBING, error = null) } ?: return
            RandomAccessFile(pcm, "r").use { raf ->
                for ((index, seg) in job.segments.withIndex()) {
                    if (seg.done) continue
                    currentCoroutineContext().ensureActive()
                    val wav = WavEncoder.encodePcm16ToWav(readSamples(raf, seg.span))
                    val text = when (val r = engine.transcribe(wav, job)) {
                        is SttResult.Success -> r.text
                        is SttResult.Error -> {
                            store.update(jobId) {
                                it.copy(status = JobStatus.FAILED, error = FileErrors.pieceFailed(index, job.segments.size, r.message))
                            }
                            return
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val guard = TranscriptGuard.inspect(text.trim(), job.guardLanguages.toSet(), guardEnabled)
                    val normalized = if (job.language == "az" ||
                        (job.language == null && job.guardLanguages.toSet() == setOf("az"))
                    ) {
                        AzerbaijaniText.convert(guard.text)
                    } else {
                        PersianTextNormalizer.normalize(guard.text, forcePersian = job.language == "fa")
                    }
                    job = store.update(jobId) { j ->
                        j.copy(segments = j.segments.mapIndexed { i, s ->
                            if (i == index) s.copy(text = normalized, guarded = guard.isSuspicious) else s
                        })
                    } ?: return
                    LiveLog.add("file", "segment done=${job.doneSegments}/${job.segments.size} chars=${normalized.length}")
                }
            }
            if (job.cleanup && cleaner != null) {
                job = store.update(jobId) { it.copy(status = JobStatus.CLEANING) } ?: return
                for ((index, seg) in job.segments.withIndex()) {
                    if (seg.cleaned || seg.text.isNullOrBlank()) continue
                    currentCoroutineContext().ensureActive()
                    val cleaned = cleaner.clean(seg.text, job)
                    job = store.update(jobId) { j ->
                        j.copy(segments = j.segments.mapIndexed { i, s -> if (i == index) s.copy(text = cleaned, cleaned = true) else s })
                    } ?: return
                }
            }
            val done = store.update(jobId) { it.copy(status = JobStatus.DONE, error = null) }
            LiveLog.add("file", "done durationMs=${done?.durationMs ?: job.durationMs} segments=${job.segments.size} chars=${job.segments.sumOf { it.text?.length ?: 0 }} elapsedMs=${System.currentTimeMillis() - startedAt}")
            store.releaseSource(job)
            // The decoded audio (about 115 MB per hour) is only needed to resume; free it once the text is done.
            pcm.delete()
        } catch (e: CancellationException) {
            LiveLog.add("file", "cancelled done=${store.get(jobId)?.doneSegments ?: 0}/${store.get(jobId)?.segments?.size ?: 0} elapsedMs=${System.currentTimeMillis() - startedAt}")
            store.update(jobId) { if (it.status.isActive) it.copy(status = JobStatus.CANCELLED) else it }
            throw e
        } catch (e: Exception) {
            LiveLog.add("file", "failed format=${FileErrors.formatOf(job.sourceName)} error=${e.javaClass.simpleName} elapsedMs=${System.currentTimeMillis() - startedAt}")
            store.update(jobId) { it.copy(status = JobStatus.FAILED, error = FileErrors.message(e)) }
        }
    }

    companion object {
        /** Frame energies of a raw PCM file, read in chunks so long recordings need little memory. */
        fun energiesOf(pcm: File): FloatArray {
            val frames = ((pcm.length() / 2) + Segmenter.FRAME - 1) / Segmenter.FRAME
            val out = FloatArray(frames.toInt())
            val seg = Segmenter()
            val chunkFrames = 2000
            val buf = ByteArray(chunkFrames * Segmenter.FRAME * 2)
            pcm.inputStream().buffered().use { input ->
                var f = 0
                while (true) {
                    var n = 0
                    while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                    if (n <= 0) break
                    val e = seg.energies(Pcm.fromLittleEndianBytes(buf, n))
                    e.copyInto(out, f, 0, minOf(e.size, out.size - f))
                    f += e.size
                    if (n < buf.size) break
                }
            }
            return out
        }

        fun readSamples(raf: RandomAccessFile, span: Span): ShortArray {
            val bytes = ByteArray(((span.end - span.start) * 2).toInt().coerceAtLeast(0))
            raf.seek(span.start * 2)
            raf.readFully(bytes, 0, minOf(bytes.size.toLong(), raf.length() - span.start * 2).toInt().coerceAtLeast(0))
            return Pcm.fromLittleEndianBytes(bytes)
        }
    }
}

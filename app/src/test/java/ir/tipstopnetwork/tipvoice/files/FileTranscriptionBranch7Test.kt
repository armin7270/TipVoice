// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import ir.tipstopnetwork.tipvoice.data.LiveLog
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.ui.UiLang
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Branch 7 local/virtual checks: formats routing, empty/short/corrupt, cancel, long file, private log. */
class FileTranscriptionBranch7Test {
    @get:Rule val tmp = TemporaryFolder()

    private fun store() = FileJobStore(tmp.root)
    private fun FileJobStore.job(name: String = "voice.m4a") = create(
        sourceName = name, sourceUri = "content://private/secret-name", profileId = "fa",
        profileName = "فارسی آفلاین", onDevice = true, language = "fa",
        guardLanguages = setOf("fa"), cleanup = false,
    )

    private fun speechPcm(seconds: Int): ByteArray {
        val rnd = Random(7)
        val samples = ShortArray(seconds * Pcm.RATE) { i ->
            if ((i / Pcm.RATE) % 5 == 4) rnd.nextInt(-20, 20).toShort()
            else (6000 * sin(2 * PI * 220 * i / Pcm.RATE)).toInt().toShort()
        }
        return Pcm.toLittleEndianBytes(samples)
    }

    @Test fun persianErrorsAreClearAndPrivate() {
        UiLang.set("fa")
        assertTrue(FileErrors.empty().message!!.contains("خالی"))
        assertTrue(FileErrors.tooShort().message!!.contains("کوتاه"))
        assertTrue(FileErrors.unsupported().message!!.contains("پشتیبانی نمی‌شود"))
        assertTrue(FileErrors.message(IOException("codec failed at /storage/emulated/0/secret.m4a")).contains("پشتیبانی نمی‌شود"))
        assertFalse(FileErrors.message(IOException("codec failed at /storage/emulated/0/secret.m4a")).contains("secret"))
        assertEquals("m4a", FileErrors.formatOf("My Private Voice.M4A"))
        assertEquals("unknown", FileErrors.formatOf("no-extension"))
    }

    @Test fun emptyAndTooShortAndCorruptFailWithoutCrash() = runTest {
        UiLang.set("fa")
        val s = store()
        val empty = s.job("empty.wav")
        FileJobRunner(s, { _, pcm, _ -> pcm.writeBytes(ByteArray(0)) }, { _, _ -> SttResult.Success("x", 1) }).run(empty.id)
        assertEquals(JobStatus.FAILED, s.get(empty.id)!!.status)
        assertTrue(s.get(empty.id)!!.error!!.contains("خالی"))

        val short = s.job("short.mp3")
        FileJobRunner(s, { _, pcm, _ -> pcm.writeBytes(speechPcm(0) + ByteArray(2000)) }, { _, _ -> SttResult.Success("x", 1) }).run(short.id)
        assertEquals(JobStatus.FAILED, s.get(short.id)!!.status)
        assertTrue(s.get(short.id)!!.error!!.contains("کوتاه"))

        val corrupt = s.job("broken.ogg")
        FileJobRunner(s, { _, _, _ -> throw IOException("extractor exploded /private/path") }, { _, _ -> SttResult.Success("x", 1) }).run(corrupt.id)
        assertEquals(JobStatus.FAILED, s.get(corrupt.id)!!.status)
        assertTrue(s.get(corrupt.id)!!.error!!.contains("پشتیبانی نمی‌شود"))
        assertFalse(s.get(corrupt.id)!!.error!!.contains("/private"))
    }

    @Test fun silenceCompletesWithNoSpeech() = runTest {
        val s = store(); val job = s.job("silence.wav")
        FileJobRunner(s, { _, pcm, p -> p(1f); pcm.writeBytes(ByteArray(5 * Pcm.RATE * 2)) }, { _, _ -> SttResult.Success("نباید", 1) }).run(job.id)
        val done = s.get(job.id)!!
        assertEquals(JobStatus.DONE, done.status)
        assertTrue(done.segments.isEmpty())
        assertTrue(done.paragraphs.isEmpty())
    }

    @Test fun cancelDuringDecodeIsSafeAndResumable() = runTest {
        val s = store(); val job = s.job("long.opus")
        val gate = CompletableDeferred<Unit>()
        val runner = FileJobRunner(s, { _, _, p -> p(0.25f); gate.complete(Unit); kotlinx.coroutines.awaitCancellation() }, { _, _ -> SttResult.Success("x", 1) })
        val run = async { runner.run(job.id) }
        gate.await(); yield(); run.cancel(); runCatching { run.await() }
        assertEquals(JobStatus.CANCELLED, s.get(job.id)!!.status)
        assertTrue(s.get(job.id)!!.status.canResume)
    }

    @Test fun longFileStreamsInSegmentsWithProgressAndPrivateLog() = runTest {
        UiLang.set("fa"); LiveLog.clear()
        val s = store(); val job = s.job("private-meeting-name.flac")
        val progress = mutableListOf<Float>()
        // 3 minutes written in chunks by the decoder double; the runner must segment, not hold one giant WAV.
        val decoder = JobDecoder { _, pcm, p ->
            pcm.outputStream().buffered().use { out ->
                repeat(18) { i -> out.write(speechPcm(10)); p((i + 1) / 18f) }
            }
        }
        var calls = 0
        FileJobRunner(s, decoder, { wav, _ ->
            calls++; assertTrue(wav.size <= 44 + 31 * Pcm.RATE * 2); SttResult.Success("بخش $calls", 1)
        }).run(job.id)
        val done = s.get(job.id)!!
        assertEquals(JobStatus.DONE, done.status)
        assertEquals(180_000L, done.durationMs)
        assertTrue("segments=${done.segments.size}", done.segments.size >= 6)
        assertEquals(done.segments.size, calls)
        assertEquals(1f, done.progress, 0f)
        assertFalse(s.pcmFile(job.id).exists())
        val log = LiveLog.snapshotText("")
        assertTrue(log.contains("[file] start format=flac"))
        assertTrue(log.contains("[file] done"))
        assertFalse(log.contains("private-meeting-name"))
        assertFalse(log.contains("بخش"))
        // Export/copy/share share this plain-text path; txt export must carry the edited text.
        val txt = TranscriptExport.txt(TranscriptDoc.of(done), timestamps = false)
        assertTrue(txt.contains("بخش 1"))
    }

    @Test fun compressedHeadersRouteToMediaCodecAndWavResamples() {
        // m4a/mp3/ogg/opus/aac/flac containers are not WAV: they must reach MediaExtractor/MediaCodec on device.
        for (head in listOf("....ftypM4A ", "ID3\u0004mp3-data", "OggS-opus-data", "fLaC-flac-data", "\u00ff\u00f1aac-data")) {
            var routed = false
            val n = AudioDecoder.decodeWith(
                open = { ByteArrayInputStream(head.toByteArray(Charsets.ISO_8859_1)) },
                compressed = { routed = true; 16000L },
                out = ByteArrayOutputStream(),
            )
            assertTrue(routed); assertEquals(16000L, n)
        }
    }
}

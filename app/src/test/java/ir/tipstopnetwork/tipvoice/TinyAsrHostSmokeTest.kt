package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.AsrText
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import ir.tipstopnetwork.tipvoice.engine.TinyAsrNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Loads the real JNI library and a real pack, and transcribes a WAV. Skipped unless native/host-smoke.sh
 * passes -Dtipvoice.asr.hostLibDir, -Dtipvoice.asr.models and -Dtipvoice.asr.wav.
 */
class TinyAsrHostSmokeTest {
    @Test
    fun loadsLibraryAndTranscribes() {
        val models = System.getProperty("tipvoice.asr.models").orEmpty()
        val wav = System.getProperty("tipvoice.asr.wav").orEmpty()
        assumeTrue(models.isNotEmpty() && wav.isNotEmpty())

        assertNull(TinyAsrNative.loadError)
        assertEquals(ModelPacks.LIBRARY_VERSION, TinyAsrNative.nativeVersion())
        val pack = File(models).listFiles { f -> f.name.endsWith(".tzf") }!!.sorted().first()
        val handle = TinyAsrNative.nativeLoad(pack.path, File(models, "silero_vad.onnx").path, 1)
        try {
            val langs = TinyAsrNative.nativeLanguages(handle).toList()
            assertTrue(langs.isNotEmpty())
            val (lang, text) = AsrText.parse(
                TinyAsrNative.nativeTranscribe(handle, AsrText.wavToFloats(File(wav).readBytes()), null, 0)
            )
            println("tinyasr ${pack.name} $langs -> [$lang] $text")
            assertTrue(lang in langs)
            assertTrue(text.isNotBlank())
        } finally {
            TinyAsrNative.nativeFree(handle)
        }
    }

    /** The tr-az pack loads on the real engine and really offers Azerbaijani. */
    @Test
    fun loadsAzerbaijaniPack() {
        val models = System.getProperty("tipvoice.asr.models").orEmpty()
        val wav = System.getProperty("tipvoice.asr.wav").orEmpty()
        val pack = File(models, "tr-az.tzf")
        assumeTrue(models.isNotEmpty() && wav.isNotEmpty() && pack.isFile)
        assertNull(TinyAsrNative.loadError)
        val handle = TinyAsrNative.nativeLoad(pack.path, File(models, "silero_vad.onnx").path, 1)
        try {
            val langs = TinyAsrNative.nativeLanguages(handle).toList()
            println("tinyasr tr-az langs=$langs")
            assertTrue("az in $langs", "az" in langs)
            assertTrue("tr in $langs", "tr" in langs)
            val (lang, text) = AsrText.parse(
                TinyAsrNative.nativeTranscribe(handle, AsrText.wavToFloats(File(wav).readBytes()), "az", 0)
            )
            println("tinyasr tr-az az -> [$lang] $text")
            // The CI clip is English, so only the load + language offer is asserted;
            // Azerbaijani accuracy is proven by Armin's own voice test.
            val shown = ir.tipstopnetwork.tipvoice.text.AzerbaijaniText.convert(text)
            assertFalse(shown, shown.any { it in "əğışçöüƏĞIŞÇÖÜ" })
        } finally {
            TinyAsrNative.nativeFree(handle)
        }
    }

    /**
     * Files tab end to end on the real engine: the clip is repeated six times with pauses into a stereo WAV
     * (about 80 s), then decoded, split, transcribed piece by piece and exported, exactly as a job runs.
     */
    @Test
    fun longRecordingEndToEnd() {
        val models = System.getProperty("tipvoice.asr.models").orEmpty()
        val wav = System.getProperty("tipvoice.asr.wav").orEmpty()
        assumeTrue(models.isNotEmpty() && wav.isNotEmpty())
        val clip = File(wav).inputStream().buffered().use { input ->
            val info = ir.tipstopnetwork.tipvoice.files.Pcm.readWavHeader(input)!!
            val out = java.io.ByteArrayOutputStream()
            ir.tipstopnetwork.tipvoice.files.AudioDecoder.decodeWavBody(input, info, out)
            ir.tipstopnetwork.tipvoice.files.Pcm.fromLittleEndianBytes(out.toByteArray())
        }
        val pause = ShortArray(ir.tipstopnetwork.tipvoice.files.Pcm.RATE * 3 / 2)
        val mono = (0 until 6).flatMap { clip.toList() + pause.toList() }.toShortArray()
        val stereo = ShortArray(mono.size * 2) { mono[it / 2] }
        val dir = kotlin.io.path.createTempDirectory("tipvoice-e2e").toFile()
        val source = File(dir, "lecture.wav").apply {
            writeBytes(ir.tipstopnetwork.tipvoice.audio.WavEncoder.encodePcm16ToWav(stereo).also {
                // Patch the header to 2 channels at 16 kHz (byte rate and block align follow).
                java.nio.ByteBuffer.wrap(it).order(java.nio.ByteOrder.LITTLE_ENDIAN).putShort(22, 2).putInt(28, 64000).putShort(32, 4)
            })
        }
        assertNull(TinyAsrNative.loadError)
        val pack = File(models).listFiles { f -> f.name.endsWith(".tzf") }!!.sorted().first()
        val handle = TinyAsrNative.nativeLoad(pack.path, File(models, "silero_vad.onnx").path, 2)
        try {
            val store = ir.tipstopnetwork.tipvoice.files.FileJobStore(File(dir, "jobs"))
            val job = store.create("lecture.wav", source.toURI().toString(), "p", "On this phone", true, "en", setOf("en"), false)
            val decoder = ir.tipstopnetwork.tipvoice.files.JobDecoder { _, pcm, progress ->
                source.inputStream().buffered().use { input ->
                    val info = ir.tipstopnetwork.tipvoice.files.Pcm.readWavHeader(input)!!
                    pcm.outputStream().use { ir.tipstopnetwork.tipvoice.files.AudioDecoder.decodeWavBody(input, info, it, progress = { f -> progress(f) }) }
                }
            }
            val engine = ir.tipstopnetwork.tipvoice.files.SegmentEngine { piece, _ ->
                val (_, text) = AsrText.parse(TinyAsrNative.nativeTranscribe(handle, AsrText.wavToFloats(piece), null, 0))
                ir.tipstopnetwork.tipvoice.network.SttResult.Success(text, 0)
            }
            val started = System.nanoTime()
            kotlinx.coroutines.runBlocking { ir.tipstopnetwork.tipvoice.files.FileJobRunner(store, decoder, engine).run(job.id) }
            val done = store.get(job.id)!!
            val seconds = (System.nanoTime() - started) / 1e9
            val doc = ir.tipstopnetwork.tipvoice.files.TranscriptDoc.of(done)
            println("e2e: ${done.durationMs / 1000.0} s audio, ${done.segments.size} pieces, ${"%.1f".format(seconds)} s\n" +
                ir.tipstopnetwork.tipvoice.files.TranscriptExport.markdown(doc, timestamps = true))
            assertEquals(ir.tipstopnetwork.tipvoice.files.JobStatus.DONE, done.status)
            assertTrue(done.segments.size >= 3)
            val all = done.paragraphs.joinToString(" ") { it.text }.lowercase()
            val hits = Regex("ask not").findAll(all).count()
            assertTrue("found 'ask not' $hits times in: $all", hits >= 5)
            assertTrue(all.contains("country"))
            val docx = ir.tipstopnetwork.tipvoice.files.TranscriptExport.docx(doc, timestamps = true)
            assertTrue(docx.size > 1000)
        } finally {
            TinyAsrNative.nativeFree(handle)
            dir.deleteRecursively()
        }
    }
}

package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscribeRequest
import ir.tipstopnetwork.tipvoice.network.SttTranscriber
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationPipelineRoutingTest {
    private val wav = byteArrayOf(1, 2, 3)

    private fun profile(id: String, langs: List<String>, cleanup: Boolean = false, url: String = "http://stt.example.test") =
        ServerProfile(
            id = id,
            name = id,
            baseUrl = url,
            authType = AuthType.NONE,
            sttModel = "whisper-large-v3-turbo",
            cleanupEnabled = cleanup,
            languages = langs,
            enabled = true
        )

    private fun settings(vararg profiles: ServerProfile, active: String = profiles.first().id) =
        AppSettings(profiles = profiles.toList(), activeProfileId = active, transcriptGuard = true)

    private fun pipeline(fake: FakeStt) = DictationPipeline(sttClient = fake)

    private fun run(p: DictationPipeline, s: AppSettings) = runBlocking {
        p.processTrimmedWav(wav, speechDurationMs = 1_000, settings = s, secretsFor = { ProfileSecrets() })
    }

    @Test fun oneEnabledSendsLockedLanguage() {
        val fake = FakeStt { req ->
            assertEquals("en", req.language)
            assertEquals(null, req.responseFormat)
            SttResult.Success("hello world", 10)
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")).copy(enabled = false)))
        val ok = result as PipelineResult.Success
        assertTrue(ok.rawText.contains("hello", ignoreCase = true))
        assertEquals(1, fake.calls.size)
    }

    @Test fun twoEnabledAutoDetectsAndRoutesToPersianProfile() {
        val fake = FakeStt { req ->
            if (req.language == null && req.responseFormat == "verbose_json") {
                SttResult.Success("سلام دنیا", 12, detectedLanguage = "fa")
            } else error("unexpected ${req.language} ${req.responseFormat}")
        }
        val en = profile("en", listOf("en"), cleanup = true)
        val fa = profile("fa", listOf("fa"), cleanup = false)
        val result = run(pipeline(fake), settings(en, fa, active = "en")) as PipelineResult.Success
        assertEquals("سلام دنیا", result.rawText)
        assertEquals(1, fake.calls.size)
        assertEquals(null, fake.calls[0].language)
        assertEquals("verbose_json", fake.calls[0].responseFormat)
    }

    @Test fun twoEnabledRoutesEnglishDetectedNameToEnglishProfile() {
        val fake = FakeStt { req ->
            SttResult.Success("this is a short test", 8, detectedLanguage = "english")
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertEquals("this is a short test", result.rawText.lowercase())
        assertEquals(1, fake.calls.size)
    }

    @Test fun missingLanguageInResponseFallsBackGracefullyThenRetriesIfUnmatched() {
        // Czech-looking text, no language field, does not match fa/en by script as English (latin).
        // Script guess is "en", which matches the English profile, and guard may drop nothing.
        // Use a string with heavy repetition so the first pass is suspicious and locked retry runs.
        val loop = "که " + "که ".repeat(20)
        val fake = FakeStt { req ->
            when (req.language) {
                null -> SttResult.Success(loop + " Čero", 10, detectedLanguage = null)
                "en" -> SttResult.Success("this is a clean english sentence", 11)
                "fa" -> SttResult.Success("این یک جملهی تمیز است", 11)
                else -> error("unexpected language ${req.language}")
            }
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertTrue("calls=${fake.calls.map { it.language }} text=${result.rawText}", fake.calls.size >= 2)
        assertTrue(result.rawText.contains("clean") || result.rawText.contains("تمیز"))
        assertFalseLoop(result.rawText)
    }

    @Test fun guardFlagOnFirstPassRetriesLockedLanguagesAndKeepsCleanest() {
        val fake = FakeStt { req ->
            when {
                req.language == null -> SttResult.Success("میگه " + "میگه ".repeat(30), 9, detectedLanguage = "fa")
                req.language == "fa" -> SttResult.Success("بذار ببینم چی میگه", 10)
                req.language == "en" -> SttResult.Success("okay let me see", 10)
                else -> error("unexpected")
            }
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertEquals("بذار ببینم چی میگه", result.rawText)
        assertTrue(fake.calls.any { it.language == "fa" })
        assertTrue(fake.calls.any { it.language == "en" })
    }

    @Test fun verboseJsonRejectionFallsBackToPlainJson() {
        val fake = FakeStt { req ->
            if (req.responseFormat == "verbose_json") SttResult.Error("bad format", httpCode = 400)
            else SttResult.Success("hello there", 7, detectedLanguage = null)
        }
        val result = run(pipeline(fake), settings(profile("en", listOf("en")), profile("fa", listOf("fa")))) as PipelineResult.Success
        assertTrue(result.rawText.contains("hello", ignoreCase = true))
        assertEquals(2, fake.calls.size)
        assertEquals("verbose_json", fake.calls[0].responseFormat)
        assertEquals(null, fake.calls[1].responseFormat)
    }

    private fun assertFalseLoop(text: String) {
        val words = text.trim().split(Regex("\\s+"))
        if (words.size >= 8) {
            val unique = words.toSet().size
            assertTrue("still looks like a loop: $text", unique > 1)
        }
    }

    private class FakeStt(val handler: (SttTranscribeRequest) -> SttResult) : SttTranscriber {
        val calls = mutableListOf<SttTranscribeRequest>()
        override suspend fun transcribe(request: SttTranscribeRequest): SttResult {
            calls += request
            return handler(request)
        }
    }
}

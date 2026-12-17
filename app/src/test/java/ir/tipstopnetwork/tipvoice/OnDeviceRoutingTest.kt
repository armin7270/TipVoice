package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileRouting
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscriber
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceRoutingTest {
    private val wav = byteArrayOf(1, 2, 3)

    private class FakeEngine(val reply: (packId: String, langs: Set<String>) -> SttResult) : OnDeviceTranscriber {
        val calls = mutableListOf<Pair<String, Set<String>>>()
        override suspend fun transcribe(wav: ByteArray, packId: String, languages: Set<String>): SttResult {
            calls += packId to languages
            return reply(packId, languages)
        }
    }

    private val noServer = SttTranscriber { error("server must not be called") }

    private fun device(id: String, pack: String, langs: List<String>) =
        ServerProfile.onDevice(pack, langs, id).copy(id = id)

    private fun server(id: String, langs: List<String>) = ServerProfile(
        id = id, name = id, baseUrl = "http://stt.example.test", authType = AuthType.NONE, languages = langs
    )

    private fun run(engine: FakeEngine?, stt: SttTranscriber, vararg profiles: ServerProfile) = runBlocking {
        DictationPipeline(sttClient = stt, onDevice = engine).processTrimmedWav(
            wav, 1_000, AppSettings(profiles = profiles.toList(), activeProfileId = profiles.first().id), secretsFor = { ProfileSecrets() }
        )
    }

    @Test fun oldProfileJsonLoadsAsServer() {
        val old = """{"id":"x","name":"Home","baseUrl":"http://stt.example.test","languages":["en"],"enabled":true}"""
        val p = Json { ignoreUnknownKeys = true }.decodeFromString<ServerProfile>(old)
        assertEquals(SpeechEngine.SERVER, p.engine)
        assertEquals("", p.packId)
        assertEquals(false, p.isOnDevice)
    }

    @Test fun lockedOnDeviceProfileUsesItsPackAndLanguage() {
        val engine = FakeEngine { _, _ -> SttResult.Success("hello there", 5, detectedLanguage = "en") }
        val result = run(engine, noServer, device("a", "en-fa", listOf("en")))
        assertTrue((result as PipelineResult.Success).rawText.contains("hello"))
        assertEquals(listOf("en-fa" to setOf("en")), engine.calls)
    }

    @Test fun onDeviceProfileWithTwoLanguagesLetsThePackDecide() {
        val engine = FakeEngine { _, _ -> SttResult.Success("hola amigos", 5, detectedLanguage = "es") }
        run(engine, noServer, device("a", "en-es-it-pt", listOf("en", "es")))
        assertEquals(listOf("en-es-it-pt" to setOf("en", "es")), engine.calls)
    }

    @Test fun twoProfilesOnOnePackShareOnePassAndRouteByDetectedLanguage() {
        val engine = FakeEngine { _, _ -> SttResult.Success("hola amigos", 5, detectedLanguage = "es") }
        val en = device("en", "en-es-it-pt", listOf("en")).copy(cleanupEnabled = false)
        val es = device("es", "en-es-it-pt", listOf("es"))
        val result = run(engine, noServer, en, es)
        assertTrue(result is PipelineResult.Success)
        assertEquals(listOf("en-es-it-pt" to setOf("en", "es")), engine.calls)
    }

    @Test fun differentPacksAreEachTriedAndTheCleanestWins() {
        val engine = FakeEngine { pack, _ ->
            if (pack == "en-ru-uk") SttResult.Success("привет как дела", 5, detectedLanguage = "ru")
            else SttResult.Success("Bonjour à tous", 5, detectedLanguage = "fr")
        }
        val ru = device("ru", "en-ru-uk", listOf("ru"))
        val fr = device("fr", "fr-de", listOf("fr"))
        // The ru pack heard Cyrillic; the French profile would drop it, so ru's own text is the clean one.
        val result = run(engine, noServer, ru, fr) as PipelineResult.Success
        assertEquals(setOf("en-ru-uk", "fr-de"), engine.calls.map { it.first }.toSet())
        assertTrue(result.rawText.isNotBlank())
        assertTrue(ProfileRouting.mixedEngines(listOf(ru, fr)))
    }

    @Test fun mixedDeviceAndServerTriesBoth() {
        var serverCalls = 0
        val stt = SttTranscriber { serverCalls++; SttResult.Success("سلام خوبی", 5) }
        val engine = FakeEngine { _, _ -> SttResult.Success("hello", 5, detectedLanguage = "en") }
        val result = run(engine, stt, device("en", "en-ru-uk", listOf("en")), server("fa", listOf("fa")))
        assertTrue(result is PipelineResult.Success)
        assertEquals(1, engine.calls.size)
        assertEquals(1, serverCalls)
    }

    @Test fun missingEngineIsAnError() {
        val result = run(null, noServer, device("a", "en-fa", listOf("en")))
        assertTrue(result is PipelineResult.Error)
    }

    @Test fun engineErrorIsReported() {
        val engine = FakeEngine { _, _ -> SttResult.Error("Download the English · Persian language pack in TipVoice settings.") }
        val result = run(engine, noServer, device("a", "en-fa", listOf("en")))
        assertTrue((result as PipelineResult.Error).message.contains("language pack"))
    }
}

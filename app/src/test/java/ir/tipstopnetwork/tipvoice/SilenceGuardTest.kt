package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.SilenceGuard
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.text.DictationPipeline
import ir.tipstopnetwork.tipvoice.text.PipelineResult
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SilenceGuardTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testSettings(): AppSettings {
        val profile = ServerProfile(
            id = "p1",
            name = "Local",
            baseUrl = server.url("/").toString(),
            authType = AuthType.NONE,
            languages = listOf("en")
        )
        return AppSettings(
            profiles = listOf(profile),
            activeProfileId = profile.id,
            activeSecrets = ProfileSecrets(),
            language = ir.tipstopnetwork.tipvoice.data.LanguageOption.ENGLISH,
            languages = setOf("en")
        )
    }

    @Test
    fun pureSilence_neverSendsAudioAndReturnsNoSpeech() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"text":"hallucinated"}"""))

        val silence = ShortArray(16_000) // 1 second of pure silence
        val eval = SilenceGuard.evaluate(silence)
        assertFalse(eval.hasSpeech)
        assertEquals(0, eval.trimmedSamples.size)

        val result = DictationPipeline().processPcm(silence, testSettings())
        assertTrue(result is PipelineResult.NoSpeech)
        assertEquals("Silence must never hit STT server", 0, server.requestCount)
    }

    @Test
    fun speechUnder300Ms_isDroppedWithoutCallingServer() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"text":"hallucinated"}"""))

        // 160 ms loud blip (below 300 ms minimum)
        val shortBlip = ShortArray(16_000)
        for (i in 4_000 until 6_560) {
            shortBlip[i] = 2_500
        }

        val eval = SilenceGuard.evaluate(shortBlip)
        assertFalse(eval.hasSpeech)
        assertTrue(eval.speechDurationMs < SilenceGuard.MIN_SPEECH_DURATION_MS)

        val result = DictationPipeline().processPcm(shortBlip, testSettings())
        assertTrue(result is PipelineResult.NoSpeech)
        assertEquals("Short <0.3s audio must not be sent", 0, server.requestCount)
    }

    @Test
    fun speechAboveThresholdAnd300Ms_trimsSilenceAndSendsToServer() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"text":"Hello world"}"""))

        // 0.5s silence + 0.5s speech + 0.5s silence at 16 kHz
        val samples = ShortArray(24_000)
        for (i in 8_000 until 16_000) {
            samples[i] = 2_500
        }

        val eval = SilenceGuard.evaluate(samples)
        assertTrue(eval.hasSpeech)
        assertTrue(eval.speechDurationMs >= 480)
        assertTrue(eval.trimmedSamples.size < samples.size)

        val result = DictationPipeline().processPcm(samples, testSettings())
        assertTrue(result is PipelineResult.Success)
        assertEquals("Hello world", (result as PipelineResult.Success).finalText)
        assertEquals(1, server.requestCount)
    }
}

package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.network.SttRequestBuilder
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SttRequestBuilderTest {

    @Test
    fun buildEndpointUrl_appendsPathAndTrimsTrailingSlashes() {
        assertEquals(
            "http://192.168.1.50:8000/v1/audio/transcriptions",
            SttRequestBuilder.buildEndpointUrl("http://192.168.1.50:8000/")
        )
        assertEquals(
            "https://stt.example.test/v1/audio/transcriptions",
            SttRequestBuilder.buildEndpointUrl("https://stt.example.test/v1/audio/transcriptions/")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun buildEndpointUrl_rejectsBlankUrl() {
        SttRequestBuilder.buildEndpointUrl("   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun buildEndpointUrl_rejectsMissingScheme() {
        SttRequestBuilder.buildEndpointUrl("192.168.1.50:8000")
    }

    @Test
    fun buildTranscriptionRequest_includesRequiredMultipartFieldsAndAuthHeader() {
        val wav = WavEncoder.createSilenceWav(durationMs = 100)
        val request = SttRequestBuilder.buildTranscriptionRequest(
            baseUrl = "http://127.0.0.1:8000",
            audioWavBytes = wav,
            model = "whisper-large-v3-turbo",
            language = "fa",
            prompt = "Speaches, Tailscale",
            apiKey = "test-secret-key"
        )

        assertEquals("POST", request.method)
        assertEquals("http://127.0.0.1:8000/v1/audio/transcriptions", request.url.toString())
        assertEquals("Bearer test-secret-key", request.header("Authorization"))

        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        val bodyText = buffer.readUtf8()

        assertTrue(bodyText.contains("name=\"file\"; filename=\"audio.wav\""))
        assertTrue(bodyText.contains("Content-Type: audio/wav"))
        assertTrue(bodyText.contains("name=\"model\""))
        assertTrue(bodyText.contains("whisper-large-v3-turbo"))
        assertTrue(bodyText.contains("name=\"language\""))
        assertTrue(bodyText.contains("fa"))
        assertTrue(bodyText.contains("name=\"prompt\""))
        assertTrue(bodyText.contains("Speaches, Tailscale"))
    }

    @Test
    fun buildTranscriptionRequest_omitsOptionalFieldsWhenAutoOrBlank() {
        val wav = WavEncoder.createSilenceWav(durationMs = 50)
        val request = SttRequestBuilder.buildTranscriptionRequest(
            baseUrl = "http://127.0.0.1:8000",
            audioWavBytes = wav,
            model = "whisper-large-v3-turbo",
            language = "auto",
            prompt = "   ",
            apiKey = ""
        )

        assertNull(request.header("Authorization"))

        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        val bodyText = buffer.readUtf8()

        assertFalse(bodyText.contains("name=\"language\""))
        assertFalse(bodyText.contains("name=\"prompt\""))
    }

    @Test
    fun buildTranscriptionRequest_includesVerboseJsonWhenRequested() {
        val wav = WavEncoder.createSilenceWav(durationMs = 50)
        val request = SttRequestBuilder.buildTranscriptionRequest(
            baseUrl = "http://127.0.0.1:8000",
            audioWavBytes = wav,
            model = "whisper-large-v3-turbo",
            responseFormat = "verbose_json"
        )
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        val bodyText = buffer.readUtf8()
        assertTrue(bodyText.contains("name=\"response_format\""))
        assertTrue(bodyText.contains("verbose_json"))
    }
}

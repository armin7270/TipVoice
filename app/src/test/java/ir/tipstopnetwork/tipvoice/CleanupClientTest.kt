package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.network.CleanupClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class CleanupClientTest {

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

    @Test
    fun cleanup_returnsCleanedTextOnSuccessAndIncludesDictionaryHint() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"Hello, world."}}]}""")
        )

        val client = CleanupClient(timeoutMs = 2_000L)
        val result = client.cleanup(
            rawText = "um hello world",
            llmBaseUrl = server.url("/").toString(),
            model = "qwen2.5:7b",
            systemPrompt = "Clean up text.",
            dictionaryTerms = listOf("Speaches", "Handy"),
            apiKey = "llm-key"
        )

        assertFalse(result.usedFallback)
        assertEquals("Hello, world.", result.text)

        val recorded = server.takeRequest()
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer llm-key", recorded.getHeader("Authorization"))
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("Speaches, Handy"))
        assertTrue(body.contains("um hello world"))
    }

    @Test
    fun cleanup_fallsBackToRawTextOnHttpError() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Server Error"))

        val client = CleanupClient(timeoutMs = 2_000L)
        val raw = "um this is raw stt text"
        val result = client.cleanup(
            rawText = raw,
            llmBaseUrl = server.url("/").toString(),
            model = "qwen2.5:7b",
            systemPrompt = "Clean up text."
        )

        assertTrue(result.usedFallback)
        assertEquals(raw, result.text)
    }

    @Test
    fun cleanup_fallsBackToRawTextOnTimeout() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeadersDelay(600, TimeUnit.MILLISECONDS)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"Too late"}}]}""")
        )

        val client = CleanupClient(timeoutMs = 150L)
        val raw = "raw text preserved on timeout"
        val result = client.cleanup(
            rawText = raw,
            llmBaseUrl = server.url("/").toString(),
            model = "qwen2.5:7b",
            systemPrompt = "Clean up text."
        )

        assertTrue(result.usedFallback)
        assertEquals(raw, result.text)
    }

    @Test
    fun cleanup_fallsBackWhenUrlOrModelMissing() = runTest {
        val client = CleanupClient()
        val raw = "keep this raw"
        val result = client.cleanup(
            rawText = raw,
            llmBaseUrl = "",
            model = "",
            systemPrompt = "Clean up text."
        )

        assertTrue(result.usedFallback)
        assertEquals(raw, result.text)
    }
}

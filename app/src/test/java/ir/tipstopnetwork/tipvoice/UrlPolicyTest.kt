package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.network.HttpClientFactory
import ir.tipstopnetwork.tipvoice.network.UrlPolicy
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class UrlPolicyTest {

    @Test
    fun validateUrl_allowsHttpForPrivateTargets() {
        val allowed = listOf(
            "http://192.168.1.5:8010",
            "http://10.0.0.2:8010",
            "http://172.16.0.9:8010",
            "http://172.31.255.254:8010",
            "http://100.64.0.1:8010",
            "http://100.80.10.20:8010",
            "http://100.127.255.254:8010",
            "http://homelab.tail1234.ts.net:8010",
            "http://speaches.local:8010",
            "http://localhost:8010",
            "http://127.0.0.1:8010",
            "http://[::1]:8010"
        )
        for (url in allowed) {
            assertEquals(url, UrlPolicy.validateUrl(url))
        }
    }

    @Test
    fun validateUrl_refusesHttpForPublicAndOutOfRangeHosts() {
        val refused = listOf(
            "http://8.8.8.8",
            "http://8.8.8.8:8010",
            "http://example.com",
            "http://stt.example.com",
            "http://1.1.1.1:8010",
            "http://93.184.216.34:8010",
            "http://100.63.255.254:8010",
            "http://100.128.0.1:8010",
            "http://172.15.0.1:8010",
            "http://172.32.0.1:8010",
            "http://ts.net",
            "http://local"
        )
        for (url in refused) {
            try {
                UrlPolicy.validateUrl(url)
                fail("Expected IllegalArgumentException for $url")
            } catch (e: IllegalArgumentException) {
                assertTrue(
                    "Expected HTTPS-required message for $url but got: ${e.message}",
                    e.message?.contains("HTTPS", ignoreCase = true) == true
                )
            }
        }
    }

    @Test
    fun validateUrl_allowsHttpsForPublicDomains() {
        assertEquals("https://stt.example.com", UrlPolicy.validateUrl("https://stt.example.com/"))
        assertEquals("https://example.com", UrlPolicy.validateUrl("https://example.com"))
    }

    @Test
    fun isPrivateHttpHost_checksBoundariesAccurately() {
        assertTrue(UrlPolicy.isPrivateHttpHost("192.168.1.5"))
        assertTrue(UrlPolicy.isPrivateHttpHost("10.0.0.2"))
        assertTrue(UrlPolicy.isPrivateHttpHost("172.16.0.9"))
        assertTrue(UrlPolicy.isPrivateHttpHost("100.80.10.20"))
        assertTrue(UrlPolicy.isPrivateHttpHost("mybox.tailnet.ts.net"))
        assertTrue(UrlPolicy.isPrivateHttpHost("localhost"))
        assertFalse(UrlPolicy.isPrivateHttpHost("8.8.8.8"))
        assertFalse(UrlPolicy.isPrivateHttpHost("1.1.1.1"))
        assertFalse(UrlPolicy.isPrivateHttpHost("100.63.255.255"))
        assertFalse(UrlPolicy.isPrivateHttpHost("100.128.0.0"))
        assertFalse(UrlPolicy.isPrivateHttpHost("example.com"))
    }

    @Test
    fun redirectToPublicHttpHost_isRefusedBeforeConnecting() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "http://example.com/v1/audio/transcriptions")
            )
            val client = HttpClientFactory.createSttClient()
            val request = Request.Builder().url(server.url("/v1/audio/transcriptions")).build()
            try {
                client.newCall(request).execute().use { }
                fail("Expected redirect to http://example.com to be refused")
            } catch (e: IOException) {
                assertTrue(
                    "Expected HTTPS-required error but got: ${e.message}",
                    e.message?.contains("HTTPS", ignoreCase = true) == true
                )
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun redirectFromHttpsToHttp_isRefusedByPolicyInterceptor() {
        val client = OkHttpClient.Builder()
            .followSslRedirects(false)
            .addInterceptor(HttpClientFactory.urlPolicyInterceptor)
            .addInterceptor { chain ->
                // Simulate an HTTPS server responding with a 302 downgrade to HTTP
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://example.com/v1/audio/transcriptions")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val request = Request.Builder().url("https://example.com/v1/audio/transcriptions").build()
        try {
            client.newCall(request).execute().use { }
            fail("Expected HTTPS -> HTTP redirect to be refused")
        } catch (e: IOException) {
            assertTrue(
                "Expected HTTPS-required error but got: ${e.message}",
                e.message?.contains("HTTPS", ignoreCase = true) == true
            )
        }
    }

    @Test
    fun redirectFromHttpsToPrivateHttp_isAlsoRefusedAsDowngrade() {
        val client = OkHttpClient.Builder()
            .followSslRedirects(false)
            .addInterceptor(HttpClientFactory.urlPolicyInterceptor)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://192.168.1.5:8010/v1/audio/transcriptions")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val request = Request.Builder().url("https://example.com/v1/audio/transcriptions").build()
        try {
            client.newCall(request).execute().use { }
            fail("Expected HTTPS -> HTTP downgrade redirect to be refused")
        } catch (e: IOException) {
            assertTrue(
                "Expected insecure redirect error but got: ${e.message}",
                e.message?.contains("HTTPS to HTTP", ignoreCase = true) == true
            )
        }
    }
}

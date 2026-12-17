package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.network.SttClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConnectionTestDiagnosticsTest {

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
    fun testConnection_reportsSuccessWithLatencyAndHttpStatus() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"text":""}"""))
        val profile = ServerProfile(
            name = "Local",
            baseUrl = server.url("/").toString(),
            authType = AuthType.BEARER
        )
        val res = SttClient().testConnection(profile, ProfileSecrets(bearerToken = "good-key"))
        assertTrue(res.success)
        assertEquals(200, res.httpStatus)
        assertEquals("Connected", res.reason)
    }

    @Test
    fun testConnection_diagnosesWrongKey() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
        val profile = ServerProfile(
            name = "Local",
            baseUrl = server.url("/").toString(),
            authType = AuthType.BEARER
        )
        val res = SttClient().testConnection(profile, ProfileSecrets(bearerToken = "bad-key"))
        assertFalse(res.success)
        assertEquals(401, res.httpStatus)
        assertTrue(res.reason.contains("Wrong API key", ignoreCase = true))
    }

    @Test
    fun testConnection_diagnosesWrongModel() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"model 'bad-model' not found"}"""))
        val profile = ServerProfile(
            name = "Local",
            baseUrl = server.url("/").toString(),
            authType = AuthType.NONE,
            sttModel = "bad-model"
        )
        val res = SttClient().testConnection(profile, ProfileSecrets())
        assertFalse(res.success)
        assertEquals(404, res.httpStatus)
        assertTrue(res.reason.contains("Wrong model", ignoreCase = true))
    }

    @Test
    fun testConnection_refusesPublicHttpUrlBeforeNetwork() = runTest {
        val profile = ServerProfile(
            name = "Public",
            baseUrl = "http://stt.example.com",
            authType = AuthType.NONE
        )
        val res = SttClient().testConnection(profile, ProfileSecrets())
        assertFalse(res.success)
        assertNull(res.httpStatus)
        assertTrue(res.reason.contains("HTTPS", ignoreCase = true))
    }
}

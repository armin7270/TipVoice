package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.network.AuthHeaderProvider
import ir.tipstopnetwork.tipvoice.network.SttRequestBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class AuthHeaderProviderTest {

    @Test
    fun buildAuthHeader_noneReturnsNull() {
        assertNull(AuthHeaderProvider.buildAuthHeader(AuthType.NONE, bearerToken = "ignored"))
    }

    @Test
    fun buildAuthHeader_bearerFormatsAuthorizationHeader() {
        val header = AuthHeaderProvider.buildAuthHeader(AuthType.BEARER, bearerToken = "  tok_123  ")
        assertEquals("Authorization", header?.name)
        assertEquals("Bearer tok_123", header?.value)
        assertNull(AuthHeaderProvider.buildAuthHeader(AuthType.BEARER, bearerToken = "   "))
    }

    @Test
    fun buildAuthHeader_basicEncodesUsernameAndPassword() {
        val header = AuthHeaderProvider.buildAuthHeader(
            authType = AuthType.BASIC,
            basicUsername = "alice",
            basicPassword = "s3cr3t:value"
        )
        val expected = "Basic " + Base64.getEncoder().encodeToString("alice:s3cr3t:value".toByteArray(Charsets.UTF_8))
        assertEquals("Authorization", header?.name)
        assertEquals(expected, header?.value)
    }

    @Test
    fun buildAuthHeader_customHeaderAppliesToSttRequest() {
        val profile = ServerProfile(
            name = "Public",
            baseUrl = "https://stt.example.com",
            authType = AuthType.CUSTOM_HEADER,
            customHeaderName = "X-Proxy-Token"
        )
        val secrets = ProfileSecrets(customHeaderValue = "abc-999")
        val header = AuthHeaderProvider.buildAuthHeader(profile, secrets)
        assertEquals("X-Proxy-Token", header?.name)
        assertEquals("abc-999", header?.value)

        val request = SttRequestBuilder.buildTranscriptionRequest(
            baseUrl = profile.baseUrl,
            audioWavBytes = WavEncoder.createSilenceWav(50),
            model = profile.sttModel,
            authHeader = header
        )
        assertEquals("abc-999", request.header("X-Proxy-Token"))
        assertNull(request.header("Authorization"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun buildAuthHeader_rejectsInvalidCustomHeaderName() {
        AuthHeaderProvider.buildAuthHeader(
            authType = AuthType.CUSTOM_HEADER,
            customHeaderName = "Bad Header:",
            customHeaderValue = "val"
        )
    }
}

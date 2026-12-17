package ir.tipstopnetwork.tipvoice.network

import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import java.util.Base64

data class HttpHeader(val name: String, val value: String)

object AuthHeaderProvider {

    fun buildAuthHeader(profile: ServerProfile, secrets: ProfileSecrets): HttpHeader? {
        return buildAuthHeader(
            authType = profile.authType,
            bearerToken = secrets.bearerToken,
            basicUsername = secrets.basicUsername,
            basicPassword = secrets.basicPassword,
            customHeaderName = profile.customHeaderName,
            customHeaderValue = secrets.customHeaderValue
        )
    }

    fun buildAuthHeader(
        authType: AuthType,
        bearerToken: String? = null,
        basicUsername: String? = null,
        basicPassword: String? = null,
        customHeaderName: String? = null,
        customHeaderValue: String? = null
    ): HttpHeader? {
        return when (authType) {
            AuthType.NONE -> null

            AuthType.BEARER -> {
                val token = bearerToken?.trim().orEmpty()
                if (token.isEmpty()) null else HttpHeader("Authorization", "Bearer $token")
            }

            AuthType.BASIC -> {
                val user = basicUsername?.trim().orEmpty()
                val pass = basicPassword.orEmpty()
                if (user.isEmpty() && pass.isEmpty()) {
                    null
                } else {
                    val encoded = Base64.getEncoder()
                        .encodeToString("$user:$pass".toByteArray(Charsets.UTF_8))
                    HttpHeader("Authorization", "Basic $encoded")
                }
            }

            AuthType.CUSTOM_HEADER -> {
                val name = customHeaderName?.trim().orEmpty()
                val value = customHeaderValue?.trim().orEmpty()
                if (name.isEmpty() || value.isEmpty()) {
                    null
                } else {
                    require(!name.any { it.isWhitespace() || it == ':' }) {
                        "Custom header name '$name' contains invalid characters."
                    }
                    HttpHeader(name, value)
                }
            }
        }
    }
}

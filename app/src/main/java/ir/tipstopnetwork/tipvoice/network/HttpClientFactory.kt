package ir.tipstopnetwork.tipvoice.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Builds OkHttpClient instances with:
 * - Single-gate UrlPolicy enforcement on every initial request, network hop, and redirect target.
 * - Refusal of HTTPS -> HTTP downgrades and redirects to non-private HTTP hosts before connecting.
 * - Opt-in user-installed CA trust (off by default; enabled only when profile.trustUserCa = true).
 */
object HttpClientFactory {

    internal val urlPolicyInterceptor = Interceptor { chain ->
        val request = chain.request()
        UrlPolicy.validateUrl(request.url.toString())
        val response = chain.proceed(request)
        if (response.isRedirect) {
            val location = response.header("Location")
            if (!location.isNullOrBlank()) {
                val targetUrl = validateRedirectTarget(request.url, location)
                if (request.url.isHttps && !targetUrl.isHttps) {
                    response.close()
                    throw IOException(
                        "Refused insecure redirect from HTTPS to HTTP (${targetUrl.host})."
                    )
                }
            }
        }
        response
    }

    internal fun validateRedirectTarget(currentUrl: HttpUrl, location: String): HttpUrl {
        val resolved = currentUrl.resolve(location)
            ?: throw IOException("Invalid redirect Location: $location")
        try {
            UrlPolicy.validateUrl(resolved.toString())
        } catch (e: IllegalArgumentException) {
            throw IOException(e.message ?: "Redirect target blocked by URL policy", e)
        }
        return resolved
    }

    fun createSttClient(trustUserCa: Boolean = false): OkHttpClient {
        return buildClient(
            connectTimeoutMs = 10_000L,
            readTimeoutMs = 45_000L,
            writeTimeoutMs = 30_000L,
            callTimeoutMs = 0L,
            trustUserCa = trustUserCa
        )
    }

    fun createCleanupClient(
        timeoutMs: Long = CleanupClient.DEFAULT_TIMEOUT_MS,
        trustUserCa: Boolean = false
    ): OkHttpClient {
        return buildClient(
            connectTimeoutMs = timeoutMs,
            readTimeoutMs = timeoutMs,
            writeTimeoutMs = timeoutMs,
            callTimeoutMs = timeoutMs,
            trustUserCa = trustUserCa
        )
    }

    private fun buildClient(
        connectTimeoutMs: Long,
        readTimeoutMs: Long,
        writeTimeoutMs: Long,
        callTimeoutMs: Long,
        trustUserCa: Boolean
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .followSslRedirects(false)
            .addInterceptor(urlPolicyInterceptor)
            .addNetworkInterceptor(urlPolicyInterceptor)
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(writeTimeoutMs, TimeUnit.MILLISECONDS)

        if (callTimeoutMs > 0L) {
            builder.callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        }

        if (trustUserCa) {
            createUserCaTrustManager()?.let { trustManager ->
                val sslContext = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf(trustManager), SecureRandom())
                }
                builder.sslSocketFactory(sslContext.socketFactory, trustManager)
            }
        }

        return builder.build()
    }

    private fun createUserCaTrustManager(): X509TrustManager? {
        return runCatching {
            val androidStore = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val merged = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            val aliases = androidStore.aliases()
            var index = 0
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                val cert = androidStore.getCertificate(alias)
                if (cert is X509Certificate) {
                    merged.setCertificateEntry("ca_${index++}", cert)
                }
            }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(merged)
            }
            tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        }.getOrNull()
    }
}

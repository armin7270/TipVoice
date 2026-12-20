package ir.tipstopnetwork.tipvoice.network

import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.data.LanguageOption
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.ConnectException
import ir.tipstopnetwork.tipvoice.audio.SessionLimit
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import javax.net.ssl.SSLException

sealed class SttResult {
    data class Success(
        val text: String,
        val latencyMs: Long,
        val httpCode: Int = 200,
        val detectedLanguage: String? = null,
        /** On-device decode score (0.1.15 auto fa/az): summed token log-probability; null from servers. */
        val logpSum: Double? = null,
        val tokenCount: Int = 0,
        val wordCount: Int = 0,
        /** Milliseconds of audio decoded, for score normalisation. */
        val audioMs: Long = 0,
    ) : SttResult()
    data class Error(val message: String, val httpCode: Int? = null, val latencyMs: Long = 0L) : SttResult()
}

data class SttTranscribeRequest(
    val baseUrl: String,
    val audioWavBytes: ByteArray,
    val model: String,
    val language: String? = null,
    val prompt: String? = null,
    val apiKey: String? = null,
    val authHeader: HttpHeader? = null,
    val trustUserCa: Boolean = false,
    val responseFormat: String? = null
)

fun interface SttTranscriber {
    suspend fun transcribe(request: SttTranscribeRequest): SttResult
}

data class ConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val httpStatus: Int?,
    val reason: String
)

class SttClient(
    private val clientProvider: (Boolean) -> OkHttpClient = { trustUserCa ->
        HttpClientFactory.createSttClient(trustUserCa = trustUserCa)
    }
) : SttTranscriber {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class TranscriptionResponse(val text: String = "", val language: String? = null)

    suspend fun transcribe(
        baseUrl: String,
        audioWavBytes: ByteArray,
        model: String,
        language: String? = null,
        prompt: String? = null,
        apiKey: String? = null,
        authHeader: HttpHeader? = null,
        trustUserCa: Boolean = false,
        responseFormat: String? = null
    ): SttResult = transcribe(
        SttTranscribeRequest(
            baseUrl = baseUrl,
            audioWavBytes = audioWavBytes,
            model = model,
            language = language,
            prompt = prompt,
            apiKey = apiKey,
            authHeader = authHeader,
            trustUserCa = trustUserCa,
            responseFormat = responseFormat
        )
    )

    override suspend fun transcribe(request: SttTranscribeRequest): SttResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val audioWavBytes = request.audioWavBytes
        val requestHttp = try {
            SttRequestBuilder.buildTranscriptionRequest(
                baseUrl = request.baseUrl,
                audioWavBytes = audioWavBytes,
                model = request.model,
                language = request.language,
                prompt = request.prompt,
                apiKey = request.apiKey,
                authHeader = request.authHeader,
                responseFormat = request.responseFormat
            )
        } catch (e: IllegalArgumentException) {
            return@withContext SttResult.Error(e.message ?: "Invalid STT configuration")
        }

        // Long recordings need a longer read timeout than a short one.
        val httpClient = clientProvider(request.trustUserCa).newBuilder()
            .readTimeout(SessionLimit.readTimeoutMs(audioWavBytes.size), java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
        try {
            httpClient.newCall(requestHttp).execute().use { response ->
                val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val reason = diagnoseHttpError(response.code, bodyStr, response.message)
                    return@withContext SttResult.Error(
                        message = reason,
                        httpCode = response.code,
                        latencyMs = latencyMs
                    )
                }

                val parsed = runCatching {
                    json.decodeFromString<TranscriptionResponse>(bodyStr)
                }.getOrNull()
                val parsedText = parsed?.text ?: bodyStr.trim()
                val detected = parsed?.language?.trim()?.takeIf { it.isNotEmpty() }

                SttResult.Success(
                    text = parsedText.trim(),
                    latencyMs = latencyMs,
                    httpCode = response.code,
                    detectedLanguage = detected
                )
            }
        } catch (e: Exception) {
            val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
            SttResult.Error(
                message = diagnoseException(e),
                latencyMs = latencyMs
            )
        }
    }

    /** Sends 1 second of 16 kHz mono silence to verify connectivity, latency, HTTP status, and plain-language diagnostics. */
    suspend fun testConnection(
        profile: ServerProfile,
        secrets: ProfileSecrets,
        language: LanguageOption = LanguageOption.UNSPECIFIED
    ): ConnectionTestResult {
        val authHeader = try {
            AuthHeaderProvider.buildAuthHeader(profile, secrets)
        } catch (e: IllegalArgumentException) {
            return ConnectionTestResult(
                success = false,
                latencyMs = 0L,
                httpStatus = null,
                reason = e.message ?: "Invalid authentication header"
            )
        }

        val silenceWav = WavEncoder.createSilenceWav(durationMs = 1_000)
        return when (
            val res = transcribe(
                baseUrl = profile.baseUrl,
                audioWavBytes = silenceWav,
                model = profile.sttModel,
                language = language.code.ifEmpty { null },
                prompt = null,
                authHeader = authHeader,
                trustUserCa = profile.trustUserCa
            )
        ) {
            is SttResult.Success -> ConnectionTestResult(
                success = true,
                latencyMs = res.latencyMs,
                httpStatus = res.httpCode,
                reason = "Connected"
            )
            is SttResult.Error -> ConnectionTestResult(
                success = false,
                latencyMs = res.latencyMs,
                httpStatus = res.httpCode,
                reason = res.message
            )
        }
    }

    companion object {
        fun diagnoseHttpError(code: Int, body: String, fallbackMessage: String): String {
            val lower = body.lowercase()
            return when {
                code == 401 || code == 403 ->
                    "Wrong API key or credentials (HTTP $code)"
                (code == 400 || code == 404 || code == 422) && lower.contains("model") ->
                    "Wrong model name (HTTP $code)"
                code == 404 ->
                    "Endpoint or model not found (HTTP 404) — check base URL and model name"
                code in 500..599 ->
                    "Server error (HTTP $code): ${body.take(120).ifBlank { fallbackMessage }}"
                else ->
                    "Request failed (HTTP $code): ${body.take(120).ifBlank { fallbackMessage }}"
            }
        }

        fun diagnoseException(e: Exception): String {
            return when (e) {
                is SSLException ->
                    "TLS error: ${e.message ?: "certificate rejected"} — check HTTPS cert or enable 'Trust my own CA'"
                is UnknownHostException ->
                    "Unreachable host — check server URL and network/Tailscale connection"
                is ConnectException ->
                    "Server unreachable — connection refused (check host and port)"
                is SocketTimeoutException ->
                    if (e.message?.contains("read", ignoreCase = true) == true) {
                        "The server took too long to transcribe. Try a shorter session or a faster model."
                    } else {
                        "Server unreachable — connection timed out"
                    }
                is UnknownServiceException ->
                    "Cleartext HTTP blocked by Android for literal IP — use *.ts.net, *.local, or HTTPS"
                is IOException ->
                    "Network error: ${e.message ?: e.javaClass.simpleName}"
                else ->
                    "Unexpected error: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }
}

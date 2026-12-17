package ir.tipstopnetwork.tipvoice.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object SttRequestBuilder {

    private val WAV_MEDIA_TYPE = "audio/wav".toMediaType()
    private const val TRANSCRIPTIONS_PATH = "/v1/audio/transcriptions"

    fun buildEndpointUrl(rawBaseUrl: String): String {
        val validated = UrlPolicy.validateUrl(rawBaseUrl)
        return if (validated.endsWith(TRANSCRIPTIONS_PATH)) {
            validated
        } else {
            "$validated$TRANSCRIPTIONS_PATH"
        }
    }

    fun buildTranscriptionRequest(
        baseUrl: String,
        audioWavBytes: ByteArray,
        model: String,
        language: String? = null,
        prompt: String? = null,
        apiKey: String? = null,
        authHeader: HttpHeader? = null,
        fileName: String = "audio.wav",
        responseFormat: String? = null
    ): Request {
        require(audioWavBytes.isNotEmpty()) { "Audio payload is empty." }
        val cleanModel = model.trim()
        require(cleanModel.isNotEmpty()) { "STT model name is empty." }

        val endpoint = buildEndpointUrl(baseUrl)
        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                fileName,
                audioWavBytes.toRequestBody(WAV_MEDIA_TYPE)
            )
            .addFormDataPart("model", cleanModel)

        val cleanLang = language?.trim()
        if (!cleanLang.isNullOrEmpty() && !cleanLang.equals("auto", ignoreCase = true)) {
            multipartBuilder.addFormDataPart("language", cleanLang)
        }

        val cleanPrompt = prompt?.trim()
        if (!cleanPrompt.isNullOrEmpty()) {
            multipartBuilder.addFormDataPart("prompt", cleanPrompt)
        }

        val cleanFormat = responseFormat?.trim()
        if (!cleanFormat.isNullOrEmpty()) {
            multipartBuilder.addFormDataPart("response_format", cleanFormat)
        }

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(multipartBuilder.build())

        if (authHeader != null) {
            requestBuilder.header(authHeader.name, authHeader.value)
        } else {
            val cleanApiKey = apiKey?.trim()
            if (!cleanApiKey.isNullOrEmpty()) {
                requestBuilder.header("Authorization", "Bearer $cleanApiKey")
            }
        }

        return requestBuilder.build()
    }
}

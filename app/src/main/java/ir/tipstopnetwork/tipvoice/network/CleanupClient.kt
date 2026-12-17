package ir.tipstopnetwork.tipvoice.network

import ir.tipstopnetwork.tipvoice.text.DictionarySnippetProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class CleanupResult(
    val text: String,
    val usedFallback: Boolean,
    val errorReason: String? = null
)

class CleanupClient(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val clientProvider: (Long, Boolean) -> OkHttpClient = { timeout, trustUserCa ->
        HttpClientFactory.createCleanupClient(timeoutMs = timeout, trustUserCa = trustUserCa)
    }
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class ChatMessage(val role: String, val content: String)

    @Serializable
    private data class ChatCompletionRequest(
        val model: String,
        val messages: List<ChatMessage>,
        val temperature: Double = 0.1
    )

    @Serializable
    private data class ChatChoice(val message: ChatMessage? = null)

    @Serializable
    private data class ChatCompletionResponse(val choices: List<ChatChoice> = emptyList())

    fun buildEndpointUrl(rawBaseUrl: String): String {
        val validated = UrlPolicy.validateUrl(rawBaseUrl)
        return if (validated.endsWith(CHAT_COMPLETIONS_PATH)) {
            validated
        } else {
            "$validated$CHAT_COMPLETIONS_PATH"
        }
    }

    suspend fun cleanup(
        rawText: String,
        llmBaseUrl: String,
        model: String,
        systemPrompt: String,
        dictionaryTerms: List<String> = emptyList(),
        apiKey: String? = null,
        trustUserCa: Boolean = false,
        selectedTextForCommand: String? = null
    ): CleanupResult = withContext(Dispatchers.IO) {
        if (rawText.isBlank()) {
            return@withContext CleanupResult(text = rawText, usedFallback = false)
        }
        val cleanModel = model.trim()
        if (llmBaseUrl.isBlank() || cleanModel.isEmpty()) {
            return@withContext CleanupResult(
                text = rawText,
                usedFallback = true,
                errorReason = "LLM URL or model not configured"
            )
        }

        val endpoint = try {
            buildEndpointUrl(llmBaseUrl)
        } catch (e: IllegalArgumentException) {
            return@withContext CleanupResult(
                text = rawText,
                usedFallback = true,
                errorReason = e.message
            )
        }

        val fullSystemPrompt = if (!selectedTextForCommand.isNullOrBlank()) {
            DictionarySnippetProcessor.buildLlmSystemPrompt(
                "You are an editing assistant. Apply the user's spoken instruction to the provided selected text. " +
                    "Output ONLY the rewritten text with no explanations.",
                dictionaryTerms
            )
        } else {
            DictionarySnippetProcessor.buildLlmSystemPrompt(systemPrompt, dictionaryTerms)
        }

        val userContent = if (!selectedTextForCommand.isNullOrBlank()) {
            "Selected text:\n$selectedTextForCommand\n\nInstruction:\n$rawText"
        } else {
            rawText
        }

        val payload = ChatCompletionRequest(
            model = cleanModel,
            messages = listOf(
                ChatMessage(role = "system", content = fullSystemPrompt),
                ChatMessage(role = "user", content = userContent)
            )
        )

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))

        val cleanKey = apiKey?.trim()
        if (!cleanKey.isNullOrEmpty()) {
            requestBuilder.header("Authorization", "Bearer $cleanKey")
        }

        val httpClient = clientProvider(timeoutMs, trustUserCa)
        try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext CleanupResult(
                        text = rawText,
                        usedFallback = true,
                        errorReason = "HTTP ${response.code}"
                    )
                }
                val body = response.body?.string().orEmpty()
                val parsed = json.decodeFromString<ChatCompletionResponse>(body)
                val cleaned = parsed.choices.firstOrNull()?.message?.content?.trim()
                if (cleaned.isNullOrEmpty()) {
                    CleanupResult(
                        text = rawText,
                        usedFallback = true,
                        errorReason = "Empty LLM response"
                    )
                } else {
                    CleanupResult(text = cleaned, usedFallback = false)
                }
            }
        } catch (e: Exception) {
            CleanupResult(
                text = rawText,
                usedFallback = true,
                errorReason = e.message ?: e.javaClass.simpleName
            )
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 3_000L
        private const val CHAT_COMPLETIONS_PATH = "/v1/chat/completions"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

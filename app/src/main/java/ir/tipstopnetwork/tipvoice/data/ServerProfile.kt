package ir.tipstopnetwork.tipvoice.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ProfilePreset(val label: String, val urlPlaceholder: String) {
    TAILSCALE_HTTP("Tailscale / private (HTTP)", "http://100.x.y.z:8010"),
    LOCAL_NETWORK_HTTP("Local network (HTTP)", "http://192.168.x.x:8010"),
    PUBLIC_HTTPS("Public domain (HTTPS)", "https://stt.example.com")
}

/** Where a profile's speech-to-text runs. */
@Serializable
enum class SpeechEngine(val label: String) {
    /** tinyasr with a downloaded language pack. The default for new profiles. */
    ON_DEVICE("On this phone"),
    /** An OpenAI-compatible server the user runs. Profiles saved before 0.5.0 have no engine field and load as this. */
    SERVER("Own server")
}

@Serializable
enum class AuthType(val label: String) {
    NONE("None"),
    BEARER("Bearer API key"),
    BASIC("HTTP Basic"),
    CUSTOM_HEADER("Custom header")
}

/**
 * Non-secret server profile metadata stored in DataStore and safe to export.
 * Secrets (API keys, Basic password, custom header value) are stored only in
 * EncryptedSharedPreferences keyed by [id].
 */
@Serializable
data class ServerProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val preset: ProfilePreset = ProfilePreset.TAILSCALE_HTTP,
    val baseUrl: String = "",
    val authType: AuthType = AuthType.BEARER,
    val customHeaderName: String = "",
    val sttModel: String = AppSettings.DEFAULT_STT_MODEL,
    val cleanupEnabled: Boolean = false,
    val llmUrl: String = "",
    val llmModel: String = "",
    val llmPrompt: String = AppSettings.DEFAULT_CLEANUP_PROMPT,
    val trustUserCa: Boolean = false,
    /** ISO 639-1 codes this profile is used for. Empty means auto-detect for this profile. */
    val languages: List<String> = emptyList(),
    /** Disabled profiles are skipped by auto-detect and by the profile switcher. */
    val enabled: Boolean = true,
    /** Missing in profiles saved before 0.5.0, which were all server profiles, so the default keeps them working. */
    val engine: SpeechEngine = SpeechEngine.SERVER,
    /** For [SpeechEngine.ON_DEVICE]: the tinyasr pack id (see ModelPacks). */
    val packId: String = "",
) {
    val isOnDevice: Boolean get() = engine == SpeechEngine.ON_DEVICE
    val languageCodes: Set<String> get() = Languages.sanitize(languages)
    /** Language sent to the speech server, or null to auto-detect. */
    val languageHint: String? get() = Languages.sttCode(languageCodes)

    companion object {
        /** A profile that transcribes on the phone with [packId], for [languages] (empty: all of the pack's). */
        fun onDevice(packId: String, languages: List<String> = emptyList(), name: String = "On this phone") = ServerProfile(
            name = name,
            engine = SpeechEngine.ON_DEVICE,
            packId = packId,
            languages = languages,
            authType = AuthType.NONE,
        )

        fun fromPreset(preset: ProfilePreset, name: String? = null): ServerProfile {
            // 0.1.35 opt-in: a fresh own-server profile starts disabled with no URL;
            // it can only take over dictation after the user enters a URL and saves.
            return when (preset) {
                ProfilePreset.TAILSCALE_HTTP -> ServerProfile(
                    name = name ?: "Tailscale",
                    preset = preset,
                    baseUrl = "",
                    authType = AuthType.BEARER,
                    enabled = false
                )
                ProfilePreset.LOCAL_NETWORK_HTTP -> ServerProfile(
                    name = name ?: "Local Network",
                    preset = preset,
                    baseUrl = "",
                    authType = AuthType.BEARER,
                    enabled = false
                )
                ProfilePreset.PUBLIC_HTTPS -> ServerProfile(
                    name = name ?: "Public HTTPS",
                    preset = preset,
                    baseUrl = "",
                    authType = AuthType.BEARER,
                    enabled = false
                )
            }
        }
    }
}

/**
 * Sensitive credentials for a [ServerProfile], stored strictly in EncryptedSharedPreferences.
 */
data class ProfileSecrets(
    val bearerToken: String = "",
    val basicUsername: String = "",
    val basicPassword: String = "",
    val customHeaderValue: String = "",
    val llmApiKey: String = ""
)

data class ResolvedProfile(
    val profile: ServerProfile,
    val secrets: ProfileSecrets
)

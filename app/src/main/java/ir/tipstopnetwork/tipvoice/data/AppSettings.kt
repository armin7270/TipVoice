package ir.tipstopnetwork.tipvoice.data

import ir.tipstopnetwork.tipvoice.audio.AudioTuning
import ir.tipstopnetwork.tipvoice.audio.SessionLimit
import kotlinx.serialization.Serializable

enum class LanguageOption(val code: String, val label: String) {
    UNSPECIFIED("", "Unspecified"),
    ENGLISH("en", "English"),
    PERSIAN("fa", "Persian (فارسی)"),
    /** Azerbaijani Turkish, always written in Perso-Arabic script for the user. */
    AZERBAIJANI("az", "Azerbaijani (ترکی آذربایجانی)");

    companion object {
        fun fromCode(code: String?): LanguageOption =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: PERSIAN
    }
}

/**
 * Manual dictation language: Persian (default) or Azerbaijani. The old automatic mode
 * removed in 0.1.25 still migrates to Persian; the new opt-in tinylid detection (0.1.38)
 * is a separate toggle ([AppSettings.autoDetectLanguage]), off by default.
 */
enum class DictationLanguageMode(val stored: String) {
    PERSIAN("fa"), AZERBAIJANI("az");
    companion object {
        fun fromStored(value: String?): DictationLanguageMode? = when (value) {
            "auto" -> PERSIAN // 0.1.25 migration: automatic mode removed
            else -> entries.firstOrNull { it.stored == value }
        }
    }
}

@Serializable
data class Snippet(
    val trigger: String,
    val expansion: String
)

data class AppSettings(
    val profiles: List<ServerProfile> = emptyList(),
    val activeProfileId: String? = null,
    val activeSecrets: ProfileSecrets = ProfileSecrets(),
    val language: LanguageOption = LanguageOption.PERSIAN,
    val dictionaryTerms: List<String> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
    val autoHideBubble: Boolean = AutoHideBubblePreference.DEFAULT,
    /** Bubble service should run whenever permissions allow; user can turn it off in Settings. */
    val bubbleEnabled: Boolean = true,
    /** UI language code: fa (default) or en. */
    val uiLanguage: String = "fa",
    val vadAutoStopEnabled: Boolean = true,
    /** Manual language lock: Persian by default, Azerbaijani only when chosen. */
    val dictationLanguageMode: DictationLanguageMode = DictationLanguageMode.PERSIAN,
    /**
     * Opt-in automatic Persian/Azerbaijani detection with tinylid (0.1.38). Default OFF:
     * manual selection stays exactly as before. When ON, an on-device dictation may be
     * rerouted per-take (manual setting unchanged); server profiles are never rerouted.
     */
    val autoDetectLanguage: Boolean = false,
    /** Adaptive endpoint: tinyasr EOU may end a complete sentence before the maximum silence wait. */
    val adaptiveEndpointEnabled: Boolean = true,
    /** Trailing silence (ms) before auto-stop/insert; see EnergyVad.DEFAULT_TRAILING_SILENCE_MS. */
    val trailingSilenceMs: Int = ir.tipstopnetwork.tipvoice.audio.EnergyVad.DEFAULT_TRAILING_SILENCE_MS,
    /**
     * Start dictation automatically when the keyboard opens. Default OFF by Armin's explicit
     * decision (2026-12-17): dictation starts by tapping the bubble, because he sometimes
     * wants to type by hand.
     */
    val autoStartOnKeyboard: Boolean = false,
    val bubble: BubbleAppearance = BubbleAppearance(),
    val onboardingCompleted: Boolean = false,
    val tipShown: Boolean = false,
    val holdToTalk: Boolean = false,
    val protectSensitiveFields: Boolean = true,
    val sessionLimitSeconds: Int = SessionLimit.DEFAULT_SECONDS,
    val cleanup: CleanupOptions = CleanupOptions(),
    val styles: StyleSettings = StyleSettings(),
    val historyEnabled: Boolean = false,
    val audio: AudioTuning = AudioTuning(),
    /** Selected dictation languages (ISO codes); Persian by default. */
    val languages: Set<String> = setOf("fa"),
    val bubbleControls: Boolean = false,
    /** Collapse runaway repeats and drop words in scripts outside the selected languages. */
    val transcriptGuard: Boolean = true
) {
    val enabledProfiles: List<ServerProfile> get() = profiles.filter { it.enabled }

    /** Language hint of the manually active profile; never auto-detected. */
    val sttLanguageCode: String? get() =
        activeProfile?.languageHint ?: legacyLanguageHint()

    /** The manually active profile's languages; Persian is the fallback default. */
    val effectiveLanguages: Set<String> get() {
        val fromActive = activeProfile?.languageCodes.orEmpty()
        if (fromActive.isNotEmpty()) return fromActive
        return languages.ifEmpty { setOf("fa") }
    }

    private fun legacyLanguageHint(): String? =
        Languages.sttCode(languages) ?: language.code.ifEmpty { null }.takeIf { languages.isEmpty() }

    val activeProfile: ServerProfile?
        get() = enabledProfiles.firstOrNull { it.id == activeProfileId }
            ?: enabledProfiles.firstOrNull()
            ?: profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.firstOrNull()

    val resolvedActiveProfile: ResolvedProfile?
        get() = activeProfile?.let { ResolvedProfile(it, activeSecrets) }

    // Convenience accessors backed by activeProfile for callers & tests
    val serverUrl: String get() = activeProfile?.baseUrl ?: ""
    val sttModel: String get() = activeProfile?.sttModel ?: DEFAULT_STT_MODEL
    val cleanupEnabled: Boolean get() = activeProfile?.cleanupEnabled ?: false
    val llmUrl: String get() = activeProfile?.llmUrl ?: ""
    val llmModel: String get() = activeProfile?.llmModel ?: ""
    val llmPrompt: String get() = activeProfile?.llmPrompt ?: DEFAULT_CLEANUP_PROMPT
    val sttApiKey: String get() = activeSecrets.bearerToken
    val llmApiKey: String get() = activeSecrets.llmApiKey

    companion object {
        const val DEFAULT_STT_MODEL = "whisper-large-v3-turbo"

        // Prompt structure inspired by cjpais/Handy (MIT, see NOTICE).
        const val DEFAULT_CLEANUP_PROMPT =
            "You are a dictation post-processor. Clean up the spoken transcript:\n" +
                "- Remove filler words (um, uh, like, you know) and false starts.\n" +
                "- Fix punctuation, capitalization, and format spoken lists or paragraphs naturally.\n" +
                "- Preserve the original meaning and keep the exact same language (never translate unless asked).\n" +
                "- For Persian text, preserve right-to-left script, Persian characters (ی, ک), and half-spaces (ZWNJ).\n" +
                "- Output ONLY the cleaned text with no explanations or surrounding quotes."
    }
}

package ir.tipstopnetwork.tipvoice.data

import ir.tipstopnetwork.tipvoice.audio.AudioTuning
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BackupSecrets(
    val bearerToken: String = "",
    val basicUsername: String = "",
    val basicPassword: String = "",
    val customHeaderValue: String = "",
    val llmApiKey: String = "",
) {
    fun toProfileSecrets() = ProfileSecrets(bearerToken, basicUsername, basicPassword, customHeaderValue, llmApiKey)

    companion object {
        fun from(s: ProfileSecrets) = BackupSecrets(s.bearerToken, s.basicUsername, s.basicPassword, s.customHeaderValue, s.llmApiKey)
    }
}

/** Preferences that are safe to move between phones. No history, no onboarding state. */
@Serializable
data class BackupPreferences(
    val language: String = "",
    val languages: List<String> = emptyList(),
    val autoHideBubble: Boolean = AutoHideBubblePreference.DEFAULT,
    val vadAutoStop: Boolean = true,
    val bubbleSizePercent: Int = BubbleAppearance.DEFAULT_SIZE,
    val bubbleOpacityPercent: Int = BubbleAppearance.MAX_OPACITY,
    val bubbleShrinkWhenIdle: Boolean = false,
    val holdToTalk: Boolean = false,
    val protectSensitiveFields: Boolean = true,
    val sessionLimitSeconds: Int = 300,
    val cleanupLanguages: List<String> = listOf("en"),
    val cleanupSelfCorrection: Boolean = true,
    val cleanupSpokenPunctuation: Boolean = true,
    val cleanupNumberedLists: Boolean = true,
    val styles: StyleSettings = StyleSettings(),
    val inputGainPercent: Int = AudioTuning.DEFAULT_GAIN,
    val speechSensitivityPercent: Int = AudioTuning.DEFAULT_SENSITIVITY,
    val historyEnabled: Boolean = false,
)

@Serializable
data class BackupFile(
    val app: String = BackupCodec.APP_ID,
    val formatVersion: Int = BackupCodec.FORMAT_VERSION,
    val dictionary: List<String> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
    val profiles: List<ServerProfile> = emptyList(),
    val preferences: BackupPreferences? = null,
    /** Present only when the user chose to include secrets, keyed by profile id. */
    val secrets: Map<String, BackupSecrets>? = null,
)

sealed class ImportParse {
    data class Ok(val file: BackupFile) : ImportParse()
    data class Rejected(val reason: String) : ImportParse()
}

data class ImportSummary(val words: Int, val snippets: Int, val profiles: Int, val secretsRestored: Boolean, val preferences: Boolean) {
    fun describe(): String = buildList {
        add("$words words")
        add("$snippets snippets")
        add("$profiles profiles")
        if (preferences) add("settings")
        if (secretsRestored) add("keys and passwords")
    }.joinToString(", ").let { "Imported $it." }
}

object BackupCodec {
    const val APP_ID = "tipvoice"
    const val FORMAT_VERSION = 1
    private const val MAX_BYTES = 2_000_000

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    fun encode(file: BackupFile): String = json.encodeToString(file)

    fun parse(text: String): ImportParse {
        if (text.length > MAX_BYTES) return ImportParse.Rejected("This file is too large to be a TipVoice backup.")
        val file = runCatching { json.decodeFromString<BackupFile>(text) }.getOrNull()
            ?: return ImportParse.Rejected("This is not a TipVoice backup file.")
        if (file.app != APP_ID) return ImportParse.Rejected("This file was not made by TipVoice.")
        if (file.formatVersion > FORMAT_VERSION) return ImportParse.Rejected("This backup is from a newer version of TipVoice. Update the app and try again.")
        return ImportParse.Ok(file)
    }

    /** Dictionary: union. Snippets: a trigger from the file replaces the same trigger. */
    fun mergeDictionary(current: List<String>, incoming: List<String>): List<String> =
        (current + incoming).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    fun mergeSnippets(current: List<Snippet>, incoming: List<Snippet>): List<Snippet> {
        val byTrigger = LinkedHashMap<String, Snippet>()
        (current + incoming).forEach { if (it.trigger.isNotBlank() && it.expansion.isNotBlank()) byTrigger[it.trigger.trim().lowercase()] = it }
        return byTrigger.values.toList()
    }

    fun build(settings: AppSettings, secretsFor: (String) -> ProfileSecrets, includeSecrets: Boolean): BackupFile = BackupFile(
        dictionary = settings.dictionaryTerms,
        snippets = settings.snippets,
        profiles = settings.profiles,
        preferences = BackupPreferences(
            language = settings.language.code,
            languages = Languages.all.map { it.code }.filter { it in settings.languages },
            autoHideBubble = settings.autoHideBubble,
            vadAutoStop = settings.vadAutoStopEnabled,
            bubbleSizePercent = settings.bubble.sizePercent,
            bubbleOpacityPercent = settings.bubble.opacityPercent,
            bubbleShrinkWhenIdle = settings.bubble.shrinkWhenIdle,
            holdToTalk = settings.holdToTalk,
            protectSensitiveFields = settings.protectSensitiveFields,
            sessionLimitSeconds = settings.sessionLimitSeconds,
            cleanupLanguages = settings.cleanup.languages.sorted(),
            cleanupSelfCorrection = settings.cleanup.selfCorrection,
            cleanupSpokenPunctuation = settings.cleanup.spokenPunctuation,
            cleanupNumberedLists = settings.cleanup.numberedLists,
            styles = settings.styles,
            inputGainPercent = settings.audio.gainPercent,
            speechSensitivityPercent = settings.audio.sensitivityPercent,
            historyEnabled = settings.historyEnabled,
        ),
        secrets = if (includeSecrets) settings.profiles.associate { it.id to BackupSecrets.from(secretsFor(it.id)) } else null,
    )
}

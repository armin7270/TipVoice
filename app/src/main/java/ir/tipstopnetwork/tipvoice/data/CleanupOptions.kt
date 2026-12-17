package ir.tipstopnetwork.tipvoice.data

/**
 * Extra rules for AI cleanup. They only apply when a profile has AI cleanup on, and only for
 * languages listed in [languages]: small local models can change the meaning of Persian text,
 * so Persian is off until the user turns it on.
 */
data class CleanupOptions(
    val languages: Set<String> = setOf("en"),
    val selfCorrection: Boolean = true,
    val spokenPunctuation: Boolean = true,
    val numberedLists: Boolean = true,
) {
    fun allows(language: String): Boolean = language in languages

    fun withLanguage(language: String, enabled: Boolean): CleanupOptions =
        copy(languages = if (enabled) languages + language else languages - language)

    fun encodeLanguages(): String = languages.sorted().joinToString(",")

    companion object {
        fun decodeLanguages(raw: String?): Set<String> =
            if (raw == null) setOf("en") else raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
}

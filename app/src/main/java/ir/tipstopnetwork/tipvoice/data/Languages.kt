package ir.tipstopnetwork.tipvoice.data

/** Languages offered for dictation. Codes are the ISO 639-1 codes speech servers expect.
 *  Istanbul Turkish ("tr") is deliberately NOT offered (Armin, 0.1.21): the only
 *  Turkish in TipVoice is Azerbaijani/Tabrizi ("az", Perso-Arabic script). The
 *  tr-az pack file still contains a tr model internally — tinyasr publishes no
 *  pure-az pack — but no path here selects it. */
data class DictationLanguage(val code: String, val name: String, val native: String)

object Languages {
    val all: List<DictationLanguage> = listOf(
        DictationLanguage("en", "English", "English"),
        DictationLanguage("fa", "Persian", "فارسی"),
        DictationLanguage("ar", "Arabic", "العربية"),
        DictationLanguage("de", "German", "Deutsch"),
        DictationLanguage("fr", "French", "Français"),
        DictationLanguage("es", "Spanish", "Español"),
        DictationLanguage("it", "Italian", "Italiano"),
        DictationLanguage("pt", "Portuguese", "Português"),
        DictationLanguage("ru", "Russian", "Русский"),
        DictationLanguage("hi", "Hindi", "हिन्दी"),
        DictationLanguage("zh", "Chinese", "中文"),
        DictationLanguage("ja", "Japanese", "日本語"),
        DictationLanguage("ko", "Korean", "한국어"),
        DictationLanguage("uk", "Ukrainian", "Українська"),
        DictationLanguage("pl", "Polish", "Polski"),
        DictationLanguage("cs", "Czech", "Čeština"),
        DictationLanguage("sk", "Slovak", "Slovenčina"),
        DictationLanguage("az", "Azerbaijani", "ترکی آذربایجانی"),
        DictationLanguage("uz", "Uzbek", "Oʻzbekcha"),
        DictationLanguage("id", "Indonesian", "Bahasa Indonesia"),
        DictationLanguage("ms", "Malay", "Bahasa Melayu"),
        DictationLanguage("mr", "Marathi", "मराठी"),
        DictationLanguage("ur", "Urdu", "اردو"),
        DictationLanguage("km", "Khmer", "ខ្មែរ"),
    )

    private val codes = all.map { it.code }.toSet()

    fun sanitize(selected: Collection<String>): Set<String> = selected.map { it.trim().lowercase() }.filter { it in codes }.toSet()

    fun encode(selected: Set<String>): String = all.map { it.code }.filter { it in selected }.joinToString(",")

    fun decode(raw: String?): Set<String> = sanitize(raw.orEmpty().split(','))

    /** The server language hint: one language is passed through, none or several mean auto-detect. */
    fun sttCode(selected: Set<String>): String? = selected.singleOrNull()

    /** The coarse option used by text normalisation and cleanup: English, Persian and Azerbaijani have special handling. */
    fun optionFor(selected: Set<String>): LanguageOption = when (selected.singleOrNull()) {
        "en" -> LanguageOption.ENGLISH
        "fa" -> LanguageOption.PERSIAN
        "az" -> LanguageOption.AZERBAIJANI
        else -> LanguageOption.AUTO
    }

    fun summary(selected: Set<String>): String = when {
        selected.isEmpty() -> "Auto-detect"
        selected.size <= 2 -> all.filter { it.code in selected }.joinToString(", ") { it.name }
        else -> "${selected.size} languages"
    }

    fun filter(query: String, options: List<DictationLanguage> = all): List<DictationLanguage> {
        val q = query.trim()
        if (q.isEmpty()) return options
        return options.filter { it.name.contains(q, true) || it.native.contains(q, true) || it.code.equals(q, true) }
    }

    fun find(code: String): DictationLanguage? = all.firstOrNull { it.code == code }

    /** Label for a compact chip: native name for Persian, English name otherwise. */
    fun chipLabel(code: String): String {
        val lang = find(code) ?: return code
        return if (lang.code == "fa" || lang.code == "az") lang.native else lang.name
    }

    fun shortCode(code: String): String = code.uppercase()

    fun shortCodes(selected: Set<String>): String = when {
        selected.isEmpty() -> "Auto"
        else -> selected.map { shortCode(it) }.sorted().joinToString(" · ")
    }

    /**
     * Turns a speech-server language field into an ISO 639-1 code we know,
     * accepting codes ("fa", "en-US") and English names ("persian", "english").
     */
    fun normalizeCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim().lowercase().replace('_', '-')
        val iso = t.substringBefore('-').trim()
        if (iso in codes) return iso
        return ENGLISH_NAMES[t] ?: ENGLISH_NAMES[iso]
    }

    private val ENGLISH_NAMES: Map<String, String> = mapOf(
        "english" to "en",
        "persian" to "fa",
        "farsi" to "fa",
        "dari" to "fa",
        "arabic" to "ar",
        "german" to "de",
        "french" to "fr",
        "spanish" to "es",
        "italian" to "it",
        "portuguese" to "pt",
        "russian" to "ru",
        "hindi" to "hi",
        "chinese" to "zh",
        "japanese" to "ja",
        "korean" to "ko",
        "czech" to "cs",
        "slovak" to "sk",
        "polish" to "pl",
        "dutch" to "nl",
        "ukrainian" to "uk",
        "greek" to "el",
        "hebrew" to "he",
        "urdu" to "ur",
        "azerbaijani" to "az",
        "uzbek" to "uz",
        "indonesian" to "id",
        "malay" to "ms",
        "marathi" to "mr",
        "khmer" to "km",
    )
}

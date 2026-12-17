package ir.tipstopnetwork.tipvoice.text

/**
 * The single Persian text step for FINAL dictation text.
 *
 * Callers run this after TranscriptGuard and before insertion
 * (DictationPipeline.finish, FileJobRunner segments) — never on live
 * partials. Persian text (or [forcePersian] from a Persian profile /
 * detected language) goes through [PersianTextCleaner]: spoken
 * punctuation («نقطه», «علامت سوال»), ZWNJ (می‌/نمی‌, ها/های),
 * Persian digits and ي/ك normalization. Text with no Persian/Arabic
 * script is returned untouched, so English dictation is never
 * rewritten — even under [forcePersian], Latin-script text only gets
 * the harmless ي/ك character mapping (a no-op there); a forced
 * digits-only final still becomes Persian digits.
 */
object PersianTextNormalizer {
    private const val ARABIC_YEH = '\u064A'
    private const val ARABIC_ALEF_MAKSURA = '\u0649'
    private const val PERSIAN_YEH = '\u06CC'
    private const val ARABIC_KAF = '\u0643'
    private const val PERSIAN_KAF = '\u06A9'

    fun containsPersianOrArabicScript(text: String): Boolean {
        for (ch in text) {
            if (ch in '\u0600'..'\u06FF' || ch in '\uFB50'..'\uFDFF' || ch in '\uFE70'..'\uFEFF') {
                return true
            }
        }
        return false
    }

    fun normalize(text: String, forcePersian: Boolean = false): String {
        if (text.isEmpty()) return text
        val hasPersianScript = containsPersianOrArabicScript(text)
        if (!forcePersian && !hasPersianScript) return text

        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                ARABIC_YEH, ARABIC_ALEF_MAKSURA -> sb.append(PERSIAN_YEH)
                ARABIC_KAF -> sb.append(PERSIAN_KAF)
                else -> sb.append(ch)
            }
        }
        val charNormalized = sb.toString()

        // The cleaner is Persian-only: pure Latin-script text (English
        // dictated into a Persian profile) must not be rewritten.
        val hasLatinLetters = text.any { it in 'a'..'z' || it in 'A'..'Z' }
        if (!hasPersianScript && hasLatinLetters) return charNormalized

        // Clean line by line so paragraphs / lists / snippet line
        // breaks survive; the cleaner itself collapses whitespace
        // inside a line and trims its edges.
        return charNormalized.split('\n').joinToString("\n") { line ->
            val crlf = line.endsWith('\r')
            val core = if (crlf) line.dropLast(1) else line
            val cleaned = if (core.isBlank()) core else PersianTextCleaner.clean(core)
            if (crlf) cleaned + '\r' else cleaned
        }
    }
}

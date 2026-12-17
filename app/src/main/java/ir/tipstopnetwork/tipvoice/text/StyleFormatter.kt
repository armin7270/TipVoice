package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.data.WritingStyle

/**
 * Deterministic final shaping of dictated text: capitalisation and punctuation only. Runs with or
 * without AI cleanup and never changes words, so it is safe for Persian (no casing there).
 */
object StyleFormatter {
    private val terminal = setOf('.', '!', '?', '؟', '…', '。')

    fun apply(text: String, style: WritingStyle): String {
        val t = text.trim()
        if (t.isEmpty() || style == WritingStyle.AS_SPOKEN) return text
        return when (style) {
            WritingStyle.AS_SPOKEN -> text
            WritingStyle.FORMAL -> ensureEnd(capitalizeFirst(t), ".")
            WritingStyle.CASUAL -> capitalizeFirst(stripFinalPeriod(t))
            WritingStyle.VERY_CASUAL -> lowercaseFirst(stripFinalPeriod(t)).replace(",", "").replace("،", "")
            WritingStyle.EXCITED -> ensureEnd(capitalizeFirst(stripFinalPeriod(t)), "!")
        }
    }

    private fun stripFinalPeriod(t: String): String =
        if (t.endsWith("...") || t.endsWith("…")) t else t.trimEnd('.')

    private fun ensureEnd(t: String, mark: String): String {
        val last = t.last()
        return when {
            mark == "!" && last == '!' -> t
            mark == "!" && last in terminal && last != '?' && last != '؟' -> t.dropLast(1) + "!"
            mark == "!" -> t + "!"
            last in terminal -> t
            else -> t + mark
        }
    }

    private fun capitalizeFirst(t: String): String {
        val i = t.indexOfFirst { it.isLetter() }
        if (i < 0 || !t[i].isLowerCase()) return t
        return t.substring(0, i) + t[i].uppercaseChar() + t.substring(i + 1)
    }

    private fun lowercaseFirst(t: String): String {
        val i = t.indexOfFirst { it.isLetter() }
        if (i < 0 || !t[i].isUpperCase()) return t
        val word = t.substring(i).takeWhile { it.isLetter() || it == '\'' || it == '’' }
        // Keep "I", "I'm", "I'll" and acronyms like "NASA".
        if (word == "I" || word.startsWith("I'") || word.startsWith("I’") || word.length > 1 && word.all { it.isUpperCase() }) return t
        return t.substring(0, i) + t[i].lowercaseChar() + t.substring(i + 1)
    }

    /** Extra instruction for the cleanup LLM so wording follows the style, not only the casing. */
    fun promptHint(style: WritingStyle, language: String): String = when (style) {
        WritingStyle.AS_SPOKEN -> ""
        WritingStyle.FORMAL -> "Style: formal. Use complete sentences and polite, professional wording without changing the meaning."
        WritingStyle.CASUAL -> "Style: casual. Keep a friendly, relaxed tone and contractions, without changing the meaning."
        WritingStyle.VERY_CASUAL -> "Style: very casual. Keep it short and informal, like a quick text message, without changing the meaning."
        WritingStyle.EXCITED -> "Style: excited. Keep an enthusiastic tone without changing the meaning."
    }.let { if (it.isEmpty()) "" else if (language == "fa") "$it Keep Persian wording natural and never translate." else it }
}

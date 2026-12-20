package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.data.CleanupOptions
import ir.tipstopnetwork.tipvoice.data.LanguageOption

/** Builds the extra cleanup instructions and decides whether cleanup should run for a transcript. */
object CleanupRules {

    /** "fa" for Persian script, otherwise "en". An explicit language choice wins over detection. */
    fun detectLanguage(text: String, selected: LanguageOption): String = when (selected) {
        LanguageOption.PERSIAN -> "fa"
        LanguageOption.AZERBAIJANI -> "az"
        LanguageOption.ENGLISH -> "en"
        LanguageOption.UNSPECIFIED -> {
            val letters = text.filter { it.isLetter() }
            val arabicScript = letters.count { it.code in 0x0600..0x06FF || it.code in 0xFB50..0xFEFF }
            if (letters.isNotEmpty() && arabicScript * 2 > letters.length) "fa" else "en"
        }
    }

    fun shouldClean(options: CleanupOptions, text: String, selected: LanguageOption): Boolean =
        options.allows(detectLanguage(text, selected))

    fun addendum(options: CleanupOptions, language: String): String {
        val fa = language == "fa"
        val rules = buildList {
            if (options.selfCorrection) add(
                if (fa) {
                    "Self-correction: when the speaker corrects themselves (for example «نه ببخشید», «منظورم این بود», «فراموشش کن»), keep only the corrected words and drop the retracted part and the correction phrase."
                } else {
                    "Self-correction: when the speaker corrects themselves (\"scratch that\", \"actually\", \"I mean\", \"never mind\", \"no wait\"), keep only the corrected words and drop the retracted part and the correction phrase."
                }
            )
            if (options.spokenPunctuation) add(
                if (fa) {
                    "Spoken punctuation: turn spoken marks into symbols («ویرگول» → «،», «نقطه» → «.», «علامت سوال» → «؟», «خط بعد» → a line break, «پرانتز باز/بسته» → parentheses). Only when they are clearly dictated as punctuation."
                } else {
                    "Spoken punctuation: turn spoken marks into symbols (\"comma\" → \",\", \"period\" or \"full stop\" → \".\", \"question mark\" → \"?\", \"new line\" → a line break, \"new paragraph\" → a blank line, \"open parenthesis\" and \"close parenthesis\" → ( and )). Only when they are clearly dictated as punctuation, not when they are part of a sentence."
                }
            )
            if (options.numberedLists) add(
                if (fa) {
                    "Lists: when the speaker dictates numbered items («یک ... دو ... سه ...»), format them as a numbered list, one item per line."
                } else {
                    "Lists: when the speaker dictates numbered items (\"number one ... number two ...\", \"first ... second ...\"), format them as a numbered list, one item per line."
                }
            )
        }
        if (rules.isEmpty()) return ""
        return "\n\nAdditional rules:\n" + rules.joinToString("\n") { "- $it" }
    }
}

package ir.tipstopnetwork.tipvoice.text

import ir.tipstopnetwork.tipvoice.data.Snippet

object DictionarySnippetProcessor {

    fun buildSttPrompt(dictionaryTerms: List<String>): String? {
        val cleaned = dictionaryTerms.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return null
        return cleaned.joinToString(", ")
    }

    fun buildLlmSystemPrompt(basePrompt: String, dictionaryTerms: List<String>): String {
        val cleaned = dictionaryTerms.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return basePrompt
        return buildString {
            append(basePrompt.trimEnd())
            append("\n\nCustom dictionary (use these exact spellings when relevant): ")
            append(cleaned.joinToString(", "))
        }
    }

    fun applySnippets(text: String, snippets: List<Snippet>): String {
        if (text.isEmpty() || snippets.isEmpty()) return text

        val validSnippets = snippets
            .map { Snippet(it.trigger.trim(), it.expansion) }
            .filter { it.trigger.isNotEmpty() }
            .sortedByDescending { it.trigger.length }

        if (validSnippets.isEmpty()) return text

        var result = text
        for (snippet in validSnippets) {
            val escaped = Regex.escape(snippet.trigger)
            val pattern = Regex("(?<![\\p{L}\\p{N}])$escaped(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
            result = pattern.replace(result) { snippet.expansion }
        }
        return result
    }
}

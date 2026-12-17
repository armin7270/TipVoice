package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.Snippet
import ir.tipstopnetwork.tipvoice.text.DictionarySnippetProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionarySnippetProcessorTest {

    @Test
    fun buildSttPrompt_trimsDeduplicatesAndReturnsNullWhenEmpty() {
        assertNull(DictionarySnippetProcessor.buildSttPrompt(emptyList()))
        assertNull(DictionarySnippetProcessor.buildSttPrompt(listOf("  ", "")))
        assertEquals(
            "Speaches, Tailscale, Ollama",
            DictionarySnippetProcessor.buildSttPrompt(listOf(" Speaches ", "Tailscale", "Speaches", "Ollama"))
        )
    }

    @Test
    fun buildLlmSystemPrompt_appendsCustomDictionaryWhenPresent() {
        val base = "Clean up the transcript."
        assertEquals(base, DictionarySnippetProcessor.buildLlmSystemPrompt(base, emptyList()))

        val withDict = DictionarySnippetProcessor.buildLlmSystemPrompt(base, listOf("Handy", "ZWNJ"))
        assertTrue(withDict.startsWith(base))
        assertTrue(withDict.contains("Handy, ZWNJ"))
    }

    @Test
    fun applySnippets_expandsCaseInsensitivelyWithWordBoundaries() {
        val snippets = listOf(
            Snippet("my email", "user@example.test"),
            Snippet("sig", "Best regards,\nAlex")
        )
        val input = "Send it to My Email and check signal before sig."
        val output = DictionarySnippetProcessor.applySnippets(input, snippets)

        assertEquals("Send it to user@example.test and check signal before Best regards,\nAlex.", output)
    }

    @Test
    fun applySnippets_matchesLongestTriggerFirstAndSupportsPersian() {
        val snippets = listOf(
            Snippet("آدرس", "تهران"),
            Snippet("آدرس کامل", "تهران، خیابان ولیعصر")
        )
        val output = DictionarySnippetProcessor.applySnippets("لطفاً به آدرس کامل بفرستید.", snippets)
        assertEquals("لطفاً به تهران، خیابان ولیعصر بفرستید.", output)
    }
}

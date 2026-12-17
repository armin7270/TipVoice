package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.EditResult
import ir.tipstopnetwork.tipvoice.data.ListEditing
import ir.tipstopnetwork.tipvoice.data.Snippet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListEditingTest {
    private val terms = listOf("Kubernetes", "Tailscale", "Whisper")

    @Test fun blankQueryReturnsEverything() {
        assertEquals(terms, ListEditing.filterTerms(terms, "  "))
    }

    @Test fun searchIsCaseInsensitiveSubstring() {
        assertEquals(listOf("Kubernetes", "Tailscale", "Whisper"), ListEditing.filterTerms(terms, "S"))
        assertEquals(listOf("Kubernetes"), ListEditing.filterTerms(terms, "KUBER"))
        assertEquals(listOf("Whisper"), ListEditing.filterTerms(terms, "WHIS"))
        assertEquals(emptyList<String>(), ListEditing.filterTerms(terms, "zzz"))
    }

    @Test fun addTermTrimsAndAppends() {
        val r = ListEditing.addTerm(terms, "  TipVoice ") as EditResult.Ok
        assertEquals(terms + "TipVoice", r.list)
    }

    @Test fun addTermRejectsBlankAndDuplicatesIgnoringCase() {
        assertTrue(ListEditing.addTerm(terms, "   ") is EditResult.Rejected)
        assertTrue(ListEditing.addTerm(terms, "tailscale") is EditResult.Rejected)
    }

    @Test fun removeTermOnlyRemovesThatTerm() {
        assertEquals(listOf("Kubernetes", "Whisper"), ListEditing.removeTerm(terms, "Tailscale"))
    }

    private val snippets = listOf(Snippet("my email", "me@example.com"), Snippet("sign off", "Best regards"))

    @Test fun snippetSearchMatchesTriggerAndExpansion() {
        assertEquals(listOf(snippets[0]), ListEditing.filterSnippets(snippets, "EMAIL"))
        assertEquals(listOf(snippets[1]), ListEditing.filterSnippets(snippets, "regards"))
    }

    @Test fun addSnippetValidatesBothFieldsAndUniqueTrigger() {
        assertTrue(ListEditing.saveSnippet(snippets, "", "x") is EditResult.Rejected)
        assertTrue(ListEditing.saveSnippet(snippets, "x", " ") is EditResult.Rejected)
        assertTrue(ListEditing.saveSnippet(snippets, "MY EMAIL", "other") is EditResult.Rejected)
        val ok = ListEditing.saveSnippet(snippets, " addr ", " 1 Main St ") as EditResult.Ok
        assertEquals(snippets + Snippet("addr", "1 Main St"), ok.list)
    }

    @Test fun editingASnippetReplacesItInPlaceAndMayKeepItsOwnTrigger() {
        val ok = ListEditing.saveSnippet(snippets, "my email", "new@example.com", editing = snippets[0]) as EditResult.Ok
        assertEquals(listOf(Snippet("my email", "new@example.com"), snippets[1]), ok.list)
    }

    @Test fun removeSnippet() {
        assertEquals(listOf(snippets[1]), ListEditing.removeSnippet(snippets, snippets[0]))
    }
}

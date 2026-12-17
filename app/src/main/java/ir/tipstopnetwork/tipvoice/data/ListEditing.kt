package ir.tipstopnetwork.tipvoice.data

/** Result of trying to add an entry to the dictionary or snippets. */
sealed interface EditResult<out T> {
    data class Ok<T>(val list: List<T>) : EditResult<T>
    data class Rejected(val reason: String) : EditResult<Nothing>
}

/** Pure list logic behind the Dictionary and Snippets screens (search, add, edit, remove). */
object ListEditing {

    fun filterTerms(terms: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return terms
        return terms.filter { it.contains(q, ignoreCase = true) }
    }

    fun filterSnippets(snippets: List<Snippet>, query: String): List<Snippet> {
        val q = query.trim()
        if (q.isEmpty()) return snippets
        return snippets.filter { it.trigger.contains(q, ignoreCase = true) || it.expansion.contains(q, ignoreCase = true) }
    }

    fun addTerm(terms: List<String>, raw: String): EditResult<String> {
        val term = raw.trim()
        if (term.isEmpty()) return EditResult.Rejected("Enter a word or name.")
        if (terms.any { it.equals(term, ignoreCase = true) }) return EditResult.Rejected("\"$term\" is already in your dictionary.")
        return EditResult.Ok(terms + term)
    }

    fun removeTerm(terms: List<String>, term: String): List<String> = terms.filterNot { it == term }

    /** Adds a snippet, or replaces [editing] when it is not null. Triggers are unique (ignoring case). */
    fun saveSnippet(
        snippets: List<Snippet>,
        rawTrigger: String,
        rawExpansion: String,
        editing: Snippet? = null
    ): EditResult<Snippet> {
        val trigger = rawTrigger.trim()
        val expansion = rawExpansion.trim()
        if (trigger.isEmpty()) return EditResult.Rejected("Enter a trigger phrase.")
        if (expansion.isEmpty()) return EditResult.Rejected("Enter the text to insert.")
        val others = snippets.filterNot { it == editing }
        if (others.any { it.trigger.equals(trigger, ignoreCase = true) }) {
            return EditResult.Rejected("A snippet with the trigger \"$trigger\" already exists.")
        }
        val updated = Snippet(trigger, expansion)
        val list = if (editing == null) others + updated else snippets.map { if (it == editing) updated else it }
        return EditResult.Ok(list)
    }

    fun removeSnippet(snippets: List<Snippet>, snippet: Snippet): List<Snippet> = snippets.filterNot { it == snippet }
}

package ir.tipstopnetwork.tipvoice.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class HistoryEntry(val timeMillis: Long, val text: String) {
    val words: Int get() = HistoryStore.countWords(text)
}

/**
 * Optional local dictation history. One JSON file in app-private storage, never synced, and only
 * written while the user has turned history on. Newest entries first, capped at [MAX_ENTRIES].
 */
class HistoryStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    fun add(text: String, timeMillis: Long = System.currentTimeMillis()) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        synchronized(lock) {
            val updated = (listOf(HistoryEntry(timeMillis, clean)) + _entries.value).take(MAX_ENTRIES)
            save(updated)
        }
    }

    fun remove(entry: HistoryEntry) = synchronized(lock) { save(_entries.value - entry) }

    fun clear() = synchronized(lock) {
        runCatching { file.delete() }
        _entries.value = emptyList()
    }

    fun totalWords(): Int = _entries.value.sumOf { it.words }

    private fun save(list: List<HistoryEntry>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(list))
        }
        _entries.value = list
    }

    private fun load(): List<HistoryEntry> = runCatching {
        if (file.exists()) json.decodeFromString<List<HistoryEntry>>(file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    companion object {
        const val MAX_ENTRIES = 200

        /** Whitespace-separated words, so it also works for Persian. */
        fun countWords(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
    }
}

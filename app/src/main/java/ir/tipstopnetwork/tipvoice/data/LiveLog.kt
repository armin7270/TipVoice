package ir.tipstopnetwork.tipvoice.data

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory live log for diagnostics, safe to show on screen and copy/share for support.
 *
 * Privacy contract: entries are events and counts only. Callers must never pass dictated
 * text, field/hint text, clipboard content, server URLs, or secrets in [add]'s message.
 * Log character counts instead of content, e.g. `add("insert", "path=paste chars=42 ok=true")`.
 *
 * Nothing is persisted: lines live only in this process and are capped at [MAX_LINES].
 */
object LiveLog {

    const val MAX_LINES = 300

    private const val MAX_CATEGORY_CHARS = 24
    // 0.1.33: 340 still cut the ~355-char VAD line after threshold=350
    // (thresholdPeak lost); that line is split in VadLog and this cap is
    // the safety margin. Callers log counts/flags only, never user text.
    const val MAX_MESSAGE_CHARS = 512
    private const val DEFAULT_CATEGORY = "app"

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

    private val _lines = MutableStateFlow<List<String>>(emptyList())

    /** Log lines, oldest first, each formatted as `HH:mm:ss [category] message`. */
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    /**
     * Appends one event line stamped with the current local time (`HH:mm:ss`).
     * Newlines/tabs are collapsed so one call is always exactly one line; over-long
     * categories/messages are truncated. Blank messages are ignored, and a blank
     * category falls back to "app". When the cap is exceeded the oldest lines drop.
     */
    fun add(category: String, message: String) {
        val cleanMessage = message.singleLine().take(MAX_MESSAGE_CHARS).trimEnd()
        if (cleanMessage.isEmpty()) return
        val cleanCategory = category.singleLine()
            .take(MAX_CATEGORY_CHARS).trimEnd()
            .ifEmpty { DEFAULT_CATEGORY }
        val line = "${LocalTime.now().format(timeFormatter)} [$cleanCategory] $cleanMessage"
        _lines.update { current -> (current + line).takeLast(MAX_LINES) }
    }

    fun clear() {
        _lines.value = emptyList()
    }

    /**
     * Plain-text snapshot for the clipboard: [header] followed by the current lines,
     * or `(no log lines)` when empty. A blank header is omitted.
     */
    fun snapshotText(header: String): String {
        val current = _lines.value
        return buildString {
            val cleanHeader = header.trim()
            if (cleanHeader.isNotEmpty()) appendLine(cleanHeader)
            if (current.isEmpty()) {
                append("(no log lines)")
            } else {
                append(current.joinToString(separator = "\n"))
            }
        }
    }

    private fun String.singleLine(): String =
        replace(Regex("\\s+"), " ").trim()
}

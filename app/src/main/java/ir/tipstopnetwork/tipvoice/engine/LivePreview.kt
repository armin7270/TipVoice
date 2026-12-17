// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One tinyasr live-session event (see native/tinyasr/include/tinyasr.h). Unknown fields are ignored. */
@Serializable
internal data class LiveEvent(
    val type: String = "",
    val words: List<AsrWord> = emptyList(),
    val open: List<AsrWord> = emptyList(),
    val tail: List<AsrWord> = emptyList(),
)

/**
 * Accumulates tinyasr live-session events into the preview text shown while recording:
 * committed words (final, appended once) followed by the latest partial (`open` re-decode + `tail` streaming
 * words, replaced wholesale by every new partial). A `replace` event (paragraph formatting at finish) swaps all
 * committed words and drops the stale partial. `language` / `eou` events carry no text and are ignored.
 *
 * Preview only: this text is never inserted into the target field; the final transcript still comes from the
 * whole-recording pass. Not thread-safe; drive it from the ASR thread.
 */
class LivePreview {
    private val committed = ArrayList<AsrWord>()
    private var partialOpen: List<AsrWord> = emptyList()
    private var partialTail: List<AsrWord> = emptyList()

    /** Committed + partial text so far, joined like the final transcript. */
    val text: String
        get() = AsrText.joinWords(committed + partialOpen + partialTail)

    /**
     * Applies one JSON array of events as returned by a session push/finish and returns the new [text].
     * Null, blank or malformed input leaves the preview untouched.
     */
    fun apply(eventsJson: String?): String {
        if (!eventsJson.isNullOrBlank()) {
            val events = runCatching { json.decodeFromString<List<LiveEvent>>(eventsJson) }.getOrNull()
            if (events != null) {
                for (event in events) {
                    when (event.type) {
                        "commit" -> committed.addAll(event.words)
                        "partial" -> {
                            partialOpen = event.open
                            partialTail = event.tail
                        }
                        "replace" -> {
                            committed.clear()
                            committed.addAll(event.words)
                            partialOpen = emptyList()
                            partialTail = emptyList()
                        }
                        // "language" / "eou" / anything unknown: no preview text.
                        else -> Unit
                    }
                }
            }
        }
        return text
    }

    fun reset() {
        committed.clear()
        partialOpen = emptyList()
        partialTail = emptyList()
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

package ir.tipstopnetwork.tipvoice.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FocusedNodeDebugInfo(
    val packageName: String? = null,
    val className: String? = null,
    val isEditable: Boolean? = null,
    val text: String? = null,
    val hintText: String? = null,
    val isShowingHintText: Boolean? = null,
    val textSelectionStart: Int? = null,
    val textSelectionEnd: Int? = null,
    val insertionPath: String = "failed",
    val setTextResult: Boolean? = null,
    val textAfterSetText: String? = null,
    val pasteResult: Boolean? = null,
    val textAfterPaste: String? = null,
    val failureReason: String? = null
)

data class LastDictationDebug(
    val rawServerText: String = "",
    val textAfterCleanup: String = "",
    val textInserted: String = "",
    val nodeInfo: FocusedNodeDebugInfo? = null
) {
    fun formatForClipboard(): String = buildString {
        appendLine("=== TipVoice Last Dictation Debug ===")
        appendLine("rawServerText: $rawServerText")
        appendLine("textAfterCleanup: $textAfterCleanup")
        appendLine("textInserted: $textInserted")
        val n = nodeInfo
        if (n == null) {
            appendLine("path: failed")
            appendLine("nodeInfo: <none>")
        } else {
            appendLine("path: ${n.insertionPath}")
            appendLine("package: ${n.packageName}")
            appendLine("className: ${n.className}")
            appendLine("isEditable: ${n.isEditable}")
            appendLine("text: ${n.text}")
            appendLine("hintText: ${n.hintText}")
            appendLine("isShowingHintText: ${n.isShowingHintText}")
            appendLine("textSelectionStart: ${n.textSelectionStart}")
            appendLine("textSelectionEnd: ${n.textSelectionEnd}")
            appendLine("ACTION_SET_TEXT result: ${n.setTextResult}")
            appendLine("textAfterSetText (150ms): ${n.textAfterSetText}")
            appendLine("ACTION_PASTE result: ${n.pasteResult}")
            if (n.textAfterPaste != null) {
                appendLine("textAfterPaste (150ms): ${n.textAfterPaste}")
            }
            if (!n.failureReason.isNullOrBlank()) {
                appendLine("failureReason: ${n.failureReason}")
            }
        }
    }
}

/**
 * Strictly in-memory store for the most recent dictation attempt.
 * Cleared automatically on process restart; never persisted or logged to disk.
 */
object LastDictationDebugStore {
    private val _lastDebug = MutableStateFlow<LastDictationDebug?>(null)
    val lastDebug: StateFlow<LastDictationDebug?> = _lastDebug.asStateFlow()

    fun update(debug: LastDictationDebug) {
        _lastDebug.value = debug
    }

    fun clear() {
        _lastDebug.value = null
    }
}

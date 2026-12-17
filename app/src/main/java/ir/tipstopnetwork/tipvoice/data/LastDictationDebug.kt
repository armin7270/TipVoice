package ir.tipstopnetwork.tipvoice.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Text-free insertion diagnostics. Counts and paths only: never the dictated text,
 * never the field text, never hint text. Safe to copy and share for support.
 */
data class FocusedNodeDebugInfo(
    val packageName: String? = null,
    val className: String? = null,
    val isEditable: Boolean? = null,
    val textChars: Int? = null,
    val hintChars: Int? = null,
    val isShowingHintText: Boolean? = null,
    val textSelectionStart: Int? = null,
    val textSelectionEnd: Int? = null,
    val insertionPath: String = "failed",
    val setTextResult: Boolean? = null,
    val textAfterSetTextChars: Int? = null,
    val pasteResult: Boolean? = null,
    val textAfterPasteChars: Int? = null,
    val failureReason: String? = null
)

data class LastDictationDebug(
    val rawChars: Int = 0,
    val cleanedChars: Int = 0,
    val insertedChars: Int = 0,
    val nodeInfo: FocusedNodeDebugInfo? = null
) {
    fun formatForClipboard(): String = buildString {
        appendLine("=== TipVoice diagnostics (no user text) ===")
        appendLine("rawChars: $rawChars")
        appendLine("cleanedChars: $cleanedChars")
        appendLine("insertedChars: $insertedChars")
        val n = nodeInfo
        if (n == null) {
            appendLine("path: failed")
        } else {
            appendLine("path: ${n.insertionPath}")
            appendLine("package: ${n.packageName}")
            appendLine("className: ${n.className}")
            appendLine("isEditable: ${n.isEditable}")
            appendLine("fieldChars: ${n.textChars}")
            appendLine("hintChars: ${n.hintChars}")
            appendLine("isShowingHintText: ${n.isShowingHintText}")
            appendLine("selection: ${n.textSelectionStart}..${n.textSelectionEnd}")
            appendLine("setTextResult: ${n.setTextResult}")
            appendLine("charsAfterSetText: ${n.textAfterSetTextChars}")
            appendLine("pasteResult: ${n.pasteResult}")
            appendLine("charsAfterPaste: ${n.textAfterPasteChars}")
            if (!n.failureReason.isNullOrBlank()) appendLine("failureReason: ${n.failureReason}")
        }
    }
}

object LastDictationDebugStore {
    private val _lastDebug = MutableStateFlow<LastDictationDebug?>(null)
    val lastDebug: StateFlow<LastDictationDebug?> = _lastDebug.asStateFlow()
    fun update(debug: LastDictationDebug) { _lastDebug.value = debug }
    fun clear() { _lastDebug.value = null }
}

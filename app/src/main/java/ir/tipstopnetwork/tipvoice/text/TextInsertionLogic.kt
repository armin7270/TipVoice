package ir.tipstopnetwork.tipvoice.text

import kotlin.math.max
import kotlin.math.min

enum class InsertionStrategy {
    SET_TEXT,
    PASTE
}

data class InsertionPlan(
    val newText: String,
    val newCursorPos: Int,
    val treatedFieldAsEmpty: Boolean
)

object TextInsertionLogic {

    /**
     * When an editable node reports non-empty text with no caret (selection -1/-1),
     * the text is untrustworthy — some apps (e.g. Telegram) expose their placeholder
     * ("Message") as ordinary text with hintText=null and isShowingHintText=false.
     * In this case, never call ACTION_SET_TEXT with old + new text; use ACTION_PASTE instead.
     */
    fun isNodeTextUntrustworthy(
        text: String?,
        selectionStart: Int,
        selectionEnd: Int
    ): Boolean {
        return !text.isNullOrEmpty() && selectionStart < 0 && selectionEnd < 0
    }

    /**
     * 0.1.31: paste first whenever the caret is known (or the node text is
     * untrustworthy). Paste inserts at the caret and preserves existing text
     * and selection semantics in the target app; SET_TEXT rewrites the whole
     * field (Armin's 0.1.30 log inserted via set_text) and can disturb apps
     * that track composing/undo state. SET_TEXT stays as the verified
     * fallback when paste is unavailable or does not land. Only a field with
     * no caret information at all and trustworthy text uses SET_TEXT first,
     * because paste without a caret may land nowhere.
     */
    fun chooseStrategy(
        text: String?,
        selectionStart: Int,
        selectionEnd: Int
    ): InsertionStrategy {
        if (isNodeTextUntrustworthy(text, selectionStart, selectionEnd)) {
            return InsertionStrategy.PASTE
        }
        if (selectionStart >= 0 && selectionEnd >= 0) return InsertionStrategy.PASTE
        if (text.isNullOrEmpty()) return InsertionStrategy.PASTE
        return InsertionStrategy.SET_TEXT
    }

    /** Paste payload: dictated text plus the separator the caret context needs. */
    fun pastePayload(
        text: String?,
        hintText: String?,
        isShowingHintText: Boolean,
        contentDescription: String?,
        selectionStart: Int,
        selectionEnd: Int,
        textToInsert: String
    ): String {
        if (isFieldEffectivelyEmpty(text, hintText, isShowingHintText, contentDescription, selectionStart, selectionEnd)) {
            return textToInsert
        }
        val current = text.orEmpty()
        val caret = minOf(selectionStart, selectionEnd)
        val before = if (caret in 0..current.length) current.substring(0, caret) else current
        return needsLeadingSpace(before, textToInsert) + textToInsert
    }

    fun isFieldEffectivelyEmpty(
        text: String?,
        hintText: String?,
        isShowingHintText: Boolean,
        contentDescription: String?,
        selectionStart: Int,
        selectionEnd: Int
    ): Boolean {
        if (text.isNullOrEmpty()) return true
        if (isShowingHintText) return true
        if (!hintText.isNullOrEmpty() && text == hintText) return true
        if (!contentDescription.isNullOrEmpty() &&
            text == contentDescription &&
            selectionStart in -1..0 &&
            selectionEnd in -1..0
        ) {
            return true
        }
        return false
    }

    fun extractSelectedText(
        text: String?,
        hintText: String?,
        isShowingHintText: Boolean,
        contentDescription: String?,
        selectionStart: Int,
        selectionEnd: Int
    ): String? {
        if (isNodeTextUntrustworthy(text, selectionStart, selectionEnd)) return null
        if (isFieldEffectivelyEmpty(
                text = text,
                hintText = hintText,
                isShowingHintText = isShowingHintText,
                contentDescription = contentDescription,
                selectionStart = selectionStart,
                selectionEnd = selectionEnd
            )
        ) {
            return null
        }
        val nonNullText = text ?: return null
        if (selectionStart < 0 || selectionEnd < 0 || selectionStart == selectionEnd) return null
        val safeStart = min(selectionStart, selectionEnd).coerceIn(0, nonNullText.length)
        val safeEnd = max(selectionStart, selectionEnd).coerceIn(0, nonNullText.length)
        if (safeStart >= safeEnd) return null
        return nonNullText.substring(safeStart, safeEnd)
    }

    fun computeInsertion(
        currentRawText: String?,
        hintText: String?,
        isShowingHintText: Boolean,
        contentDescription: String?,
        selectionStart: Int,
        selectionEnd: Int,
        textToInsert: String
    ): InsertionPlan {
        val emptyField = isFieldEffectivelyEmpty(
            text = currentRawText,
            hintText = hintText,
            isShowingHintText = isShowingHintText,
            contentDescription = contentDescription,
            selectionStart = selectionStart,
            selectionEnd = selectionEnd
        )
        if (emptyField) {
            return InsertionPlan(
                newText = textToInsert,
                newCursorPos = textToInsert.length,
                treatedFieldAsEmpty = true
            )
        }

        val currentText = currentRawText.orEmpty()
        if (selectionStart in 0..currentText.length && selectionEnd in 0..currentText.length) {
            val selStart = min(selectionStart, selectionEnd)
            val selEnd = max(selectionStart, selectionEnd)
            val before = currentText.substring(0, selStart)
            val after = currentText.substring(selEnd)
            val separator = needsLeadingSpace(before, textToInsert)
            val newText = before + separator + textToInsert + after
            val newCursor = before.length + separator.length + textToInsert.length
            return InsertionPlan(
                newText = newText,
                newCursorPos = newCursor,
                treatedFieldAsEmpty = false
            )
        }

        val separator = needsLeadingSpace(currentText, textToInsert)
        val newText = currentText + separator + textToInsert
        return InsertionPlan(
            newText = newText,
            newCursorPos = newText.length,
            treatedFieldAsEmpty = false
        )
    }

    fun didTextChangeAfterSetText(
        beforeRawText: String?,
        treatedFieldAsEmpty: Boolean,
        afterRawText: String?,
        expectedNewText: String
    ): Boolean {
        val after = afterRawText.orEmpty()
        if (after.isEmpty() && expectedNewText.isNotEmpty()) return false
        if (treatedFieldAsEmpty) {
            return after == expectedNewText || (after != beforeRawText.orEmpty() && after.contains(expectedNewText))
        }
        return after != beforeRawText.orEmpty()
    }

    fun didPasteSucceed(
        pasteActionResult: Boolean,
        afterRawText: String?,
        insertedText: String
    ): Boolean {
        if (!pasteActionResult) return false
        if (insertedText.isEmpty()) return true
        val after = afterRawText.orEmpty()
        return after.contains(insertedText)
    }

    /** What currently sits on the user's clipboard, as far as we may safely replace it. */
    enum class ClipboardState { EMPTY, SAVED_TEXT, UNSAVED_CONTENT }

    /**
     * The clipboard may only be taken over when it is empty or its text was saved for
     * restore. The 0.1.7 log overwrote the user's clip with previousClipSaved=false
     * (a non-text or unreadable clip cannot be snapshotted) — that must never happen.
     */
    fun mayTakeOverClipboard(state: ClipboardState): Boolean =
        state == ClipboardState.EMPTY || state == ClipboardState.SAVED_TEXT

    fun shouldRestoreClipboard(
        currentClipText: String?,
        pastedText: String
    ): Boolean {
        return currentClipText == pastedText
    }

    private fun needsLeadingSpace(before: String, textToInsert: String): String {
        if (before.isEmpty() || textToInsert.isEmpty()) return ""
        val last = before.last()
        val first = textToInsert.first()
        if (last.isWhitespace() || first.isWhitespace()) return ""
        if (last == '\u200C' || last == '\u200E' || last == '\u200F') return ""
        if (first == '\u200C' || first == '\u200E' || first == '\u200F') return ""
        return " "
    }
}

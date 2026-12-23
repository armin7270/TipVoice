package ir.tipstopnetwork.tipvoice.text

/**
 * Order of attempts when inserting dictated text into the focused field.
 *
 * Web inputs often have a focused node that is not marked `isEditable`.
 * Those nodes are still tried with [SET_TEXT] (when the action is available)
 * and [PASTE] before falling back to the clipboard plus a "paste it" toast.
 */
enum class InsertionStep {
    SET_TEXT,
    PASTE,
    CLIPBOARD,
}

object InsertionFallback {

    const val COPIED_TOAST = "Copied. Paste it into the field."
    const val SENSITIVE_REASON =
        "Sensitive field (password, card or code): TipVoice does not insert here."

    /**
     * @param hasFocusedNode true when [android.view.accessibility.AccessibilityNodeInfo]
     *        focus (FOCUS_INPUT) found a node, even if it is not marked editable
     * @param canSetText true when the node advertises ACTION_SET_TEXT or is editable
     * @param preferPaste true when existing node text is untrustworthy (e.g. Telegram placeholder)
     */
    fun steps(
        hasFocusedNode: Boolean,
        isSensitive: Boolean,
        canSetText: Boolean,
        preferPaste: Boolean,
        /** 0.1.33: false when paste cannot land (no caret in an empty field,
         *  or ACTION_PASTE not advertised) — do not waste an attempt on it. */
        allowPaste: Boolean = true,
    ): List<InsertionStep> {
        if (isSensitive) return emptyList()
        if (!hasFocusedNode) return listOf(InsertionStep.CLIPBOARD)
        val steps = ArrayList<InsertionStep>(3)
        if (preferPaste && allowPaste) {
            // Paste first (0.1.31), verified SET_TEXT fallback after it.
            steps.add(InsertionStep.PASTE)
            if (canSetText) steps.add(InsertionStep.SET_TEXT)
        } else {
            if (canSetText) steps.add(InsertionStep.SET_TEXT)
            if (allowPaste) steps.add(InsertionStep.PASTE)
        }
        steps.add(InsertionStep.CLIPBOARD)
        return steps
    }
}

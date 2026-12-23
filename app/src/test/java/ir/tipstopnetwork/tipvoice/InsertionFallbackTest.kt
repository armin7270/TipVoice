package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.InsertionFallback
import ir.tipstopnetwork.tipvoice.text.InsertionStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsertionFallbackTest {

    @Test
    fun ordinaryEditableField_triesPasteThenSetTextThenClipboard() {
        assertEquals(
            listOf(InsertionStep.SET_TEXT, InsertionStep.PASTE, InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = false,
                canSetText = true,
                preferPaste = false,
            )
        )
        // preferPaste (known caret, 0.1.31): paste first, set_text fallback.
        assertEquals(
            listOf(InsertionStep.PASTE, InsertionStep.SET_TEXT, InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = false,
                canSetText = true,
                preferPaste = true,
            )
        )
    }

    @Test
    fun webFieldNotMarkedEditable_butSetTextAvailable_stillTriesSetTextThenPaste() {
        assertEquals(
            listOf(InsertionStep.SET_TEXT, InsertionStep.PASTE, InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = false,
                canSetText = true,
                preferPaste = false,
            )
        )
    }

    @Test
    fun webFieldWithFocusButNoSetText_skipsSetTextAndTriesPasteThenClipboard() {
        assertEquals(
            listOf(InsertionStep.PASTE, InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = false,
                canSetText = false,
                preferPaste = false,
            )
        )
    }

    @Test
    fun untrustworthyNodeText_startsAtPasteWithSetTextFallback() {
        assertEquals(
            listOf(InsertionStep.PASTE, InsertionStep.SET_TEXT, InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = false,
                canSetText = true,
                preferPaste = true,
            )
        )
    }

    @Test
    fun noFocusedNode_copiesToClipboardOnly() {
        assertEquals(
            listOf(InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = false,
                isSensitive = false,
                canSetText = false,
                preferPaste = false,
            )
        )
    }

    @Test
    fun sensitiveField_attemptsNothing() {
        assertTrue(
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = true,
                canSetText = true,
                preferPaste = false,
            ).isEmpty()
        )
    }

    @Test
    fun pasteNotPlausible_neverAttemptsPaste() {
        // 0.1.33: no caret in an empty field — SET_TEXT then clipboard only.
        assertEquals(
            listOf(InsertionStep.SET_TEXT, InsertionStep.CLIPBOARD),
            InsertionFallback.steps(
                hasFocusedNode = true,
                isSensitive = false,
                canSetText = true,
                preferPaste = false,
                allowPaste = false,
            )
        )
    }
}

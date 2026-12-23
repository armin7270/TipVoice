package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.InsertionStrategy
import ir.tipstopnetwork.tipvoice.text.PersianTextNormalizer
import ir.tipstopnetwork.tipvoice.text.TextInsertionLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextInsertionLogicTest {

    @Test
    fun telegramEmptyField_noCaretWithMessageText_usesPasteNotSetText() {
        // Observed on Telegram (org.telegram.messenger, EditText):
        // text="Message", hintText=null, isShowingHintText=false, selection=-1/-1
        assertTrue(
            TextInsertionLogic.isNodeTextUntrustworthy(
                text = "Message",
                selectionStart = -1,
                selectionEnd = -1
            )
        )
        assertEquals(
            InsertionStrategy.PASTE,
            TextInsertionLogic.chooseStrategy(
                text = "Message",
                selectionStart = -1,
                selectionEnd = -1
            )
        )
        assertNull(
            TextInsertionLogic.extractSelectedText(
                text = "Message",
                hintText = null,
                isShowingHintText = false,
                contentDescription = null,
                selectionStart = -1,
                selectionEnd = -1
            )
        )
    }

    @Test
    fun realContentWithCaretAt48_usesPasteStrategy() {
        val existing = "This is a real note with forty-eight characters."
        assertFalse(
            TextInsertionLogic.isNodeTextUntrustworthy(
                text = existing,
                selectionStart = 48,
                selectionEnd = 48
            )
        )
        // Known caret: paste first (0.1.31), preserves existing text/selection.
        assertEquals(
            InsertionStrategy.PASTE,
            TextInsertionLogic.chooseStrategy(
                text = existing,
                selectionStart = 48,
                selectionEnd = 48
            )
        )
        assertEquals(
            " More text",
            TextInsertionLogic.pastePayload(existing, null, false, null, 48, 48, "More text")
        )
        val plan = TextInsertionLogic.computeInsertion(
            currentRawText = existing,
            hintText = null,
            isShowingHintText = false,
            contentDescription = null,
            selectionStart = 48,
            selectionEnd = 48,
            textToInsert = "More text"
        )
        assertFalse(plan.treatedFieldAsEmpty)
        assertEquals("$existing More text", plan.newText)
    }

    @Test
    fun isFieldEffectivelyEmpty_treatsHintTextMatchAsEmpty() {
        assertTrue(
            TextInsertionLogic.isFieldEffectivelyEmpty(
                text = "Message",
                hintText = "Message",
                isShowingHintText = false,
                contentDescription = null,
                selectionStart = 0,
                selectionEnd = 0
            )
        )
    }

    @Test
    fun isFieldEffectivelyEmpty_treatsContentDescriptionWithMinusOneOrZeroSelectionAsEmpty() {
        assertTrue(
            TextInsertionLogic.isFieldEffectivelyEmpty(
                text = "Message",
                hintText = null,
                isShowingHintText = false,
                contentDescription = "Message",
                selectionStart = -1,
                selectionEnd = -1
            )
        )
        assertTrue(
            TextInsertionLogic.isFieldEffectivelyEmpty(
                text = "Message",
                hintText = null,
                isShowingHintText = false,
                contentDescription = "Message",
                selectionStart = 0,
                selectionEnd = 0
            )
        )
        assertFalse(
            TextInsertionLogic.isFieldEffectivelyEmpty(
                text = "Message",
                hintText = null,
                isShowingHintText = false,
                contentDescription = "Message",
                selectionStart = 7,
                selectionEnd = 7
            )
        )
    }

    @Test
    fun extractSelectedText_returnsNullOnPlaceholderAndReturnsSelectionOnRealText() {
        assertNull(
            TextInsertionLogic.extractSelectedText(
                text = "Message",
                hintText = "Message",
                isShowingHintText = false,
                contentDescription = null,
                selectionStart = 0,
                selectionEnd = 7
            )
        )
        assertEquals(
            "world",
            TextInsertionLogic.extractSelectedText(
                text = "Hello world",
                hintText = "Message",
                isShowingHintText = false,
                contentDescription = null,
                selectionStart = 6,
                selectionEnd = 11
            )
        )
    }

    @Test
    fun computeInsertion_farsiWithPlaceholderDoesNotPrependMessage() {
        val rawFarsi = "سلام، من مي\u200Cخواهم كتاب بخوانم"
        val normalizedFarsi = PersianTextNormalizer.normalize(rawFarsi, forcePersian = true)
        assertEquals("سلام، من می\u200Cخواهم کتاب بخوانم", normalizedFarsi)

        val plan = TextInsertionLogic.computeInsertion(
            currentRawText = "Message",
            hintText = "Message",
            isShowingHintText = false,
            contentDescription = "Message",
            selectionStart = 0,
            selectionEnd = 0,
            textToInsert = normalizedFarsi
        )

        assertTrue(plan.treatedFieldAsEmpty)
        assertEquals(normalizedFarsi, plan.newText)
        assertFalse(plan.newText.startsWith("Message"))
    }

    @Test
    fun computeInsertion_preservesExistingTextAndDoesNotAddSpaceAfterZwnj() {
        val plan = TextInsertionLogic.computeInsertion(
            currentRawText = "می\u200C",
            hintText = "Message",
            isShowingHintText = false,
            contentDescription = null,
            selectionStart = 3,
            selectionEnd = 3,
            textToInsert = "خواهم"
        )
        assertFalse(plan.treatedFieldAsEmpty)
        assertEquals("می\u200Cخواهم", plan.newText)
    }

    @Test
    fun didTextChangeAfterSetText_detectsSilentSetTextFailure() {
        assertFalse(
            TextInsertionLogic.didTextChangeAfterSetText(
                beforeRawText = "",
                treatedFieldAsEmpty = true,
                afterRawText = "",
                expectedNewText = "Hello notes"
            )
        )
        assertFalse(
            TextInsertionLogic.didTextChangeAfterSetText(
                beforeRawText = "Existing",
                treatedFieldAsEmpty = false,
                afterRawText = "Existing",
                expectedNewText = "Existing Hello"
            )
        )
        assertTrue(
            TextInsertionLogic.didTextChangeAfterSetText(
                beforeRawText = "Message",
                treatedFieldAsEmpty = true,
                afterRawText = "سلام",
                expectedNewText = "سلام"
            )
        )
    }

    @Test
    fun didPasteSucceed_checksActionResultAndReReadText() {
        assertTrue(TextInsertionLogic.didPasteSucceed(true, "سلام، تست", "سلام، تست"))
        assertFalse(TextInsertionLogic.didPasteSucceed(true, "Message", "سلام، تست"))
        assertFalse(TextInsertionLogic.didPasteSucceed(false, "سلام، تست", "سلام، تست"))
    }

    @Test
    fun mayTakeOverClipboard_neverOverwritesUnsavedClip() {
        // 0.1.7 log: previousClipSaved=false yet the user's clip was overwritten.
        assertTrue(TextInsertionLogic.mayTakeOverClipboard(TextInsertionLogic.ClipboardState.EMPTY))
        assertTrue(TextInsertionLogic.mayTakeOverClipboard(TextInsertionLogic.ClipboardState.SAVED_TEXT))
        assertFalse(TextInsertionLogic.mayTakeOverClipboard(TextInsertionLogic.ClipboardState.UNSAVED_CONTENT))
    }

    @Test
    fun shouldRestoreClipboard_restoresOnlyWhenUnchanged() {
        assertTrue(TextInsertionLogic.shouldRestoreClipboard("dictated text", "dictated text"))
        assertFalse(TextInsertionLogic.shouldRestoreClipboard("user copied something else", "dictated text"))
        assertFalse(TextInsertionLogic.shouldRestoreClipboard(null, "dictated text"))
    }

    @Test
    fun decide_noCaretEmptyField_skipsPasteEntirely() {
        // 0.1.32 phone log (com.facebook.aura): sel=-1..-1, both paste
        // attempts failed, SET_TEXT inserted 224 chars, insertMs=573.
        val d = TextInsertionLogic.decide(
            text = "", hintText = "پیام", isShowingHintText = true, contentDescription = null,
            selectionStart = -1, selectionEnd = -1,
            pasteSupported = true, setTextSupported = true, isEditable = true,
        )
        assertEquals(InsertionStrategy.SET_TEXT, d.strategy)
        assertEquals("no-caret-empty-field", d.reason)
        assertFalse(d.pastePlausible)
        // Hint shown as text, still no caret: same fast path.
        val hint = TextInsertionLogic.decide(
            text = "پیام", hintText = "پیام", isShowingHintText = true, contentDescription = null,
            selectionStart = -1, selectionEnd = -1,
            pasteSupported = true, setTextSupported = true, isEditable = true,
        )
        assertEquals(InsertionStrategy.SET_TEXT, hint.strategy)
        assertFalse(hint.pastePlausible)
    }

    @Test
    fun decide_knownCaretAndPasteAdvertised_usesPaste() {
        val d = TextInsertionLogic.decide(
            text = "سلام", hintText = null, isShowingHintText = false, contentDescription = null,
            selectionStart = 4, selectionEnd = 4,
            pasteSupported = true, setTextSupported = true, isEditable = true,
        )
        assertEquals(InsertionStrategy.PASTE, d.strategy)
        assertTrue(d.pastePlausible)
    }

    @Test
    fun decide_pasteNotAdvertised_goesStraightToSetText() {
        val d = TextInsertionLogic.decide(
            text = "سلام", hintText = null, isShowingHintText = false, contentDescription = null,
            selectionStart = 4, selectionEnd = 4,
            pasteSupported = false, setTextSupported = true, isEditable = true,
        )
        assertEquals(InsertionStrategy.SET_TEXT, d.strategy)
        assertEquals("paste-action-not-advertised", d.reason)
        assertFalse(d.pastePlausible)
    }

    @Test
    fun decide_telegramPlaceholder_stillPastesWhenSupported() {
        val d = TextInsertionLogic.decide(
            text = "Message", hintText = null, isShowingHintText = false, contentDescription = null,
            selectionStart = -1, selectionEnd = -1,
            pasteSupported = true, setTextSupported = true, isEditable = true,
        )
        assertEquals(InsertionStrategy.PASTE, d.strategy)
        assertTrue(d.pastePlausible)
        // Same placeholder but paste not advertised: SET_TEXT is the only route.
        val noPaste = TextInsertionLogic.decide(
            text = "Message", hintText = null, isShowingHintText = false, contentDescription = null,
            selectionStart = -1, selectionEnd = -1,
            pasteSupported = false, setTextSupported = true, isEditable = true,
        )
        assertEquals(InsertionStrategy.SET_TEXT, noPaste.strategy)
        assertFalse(noPaste.pastePlausible)
    }
}

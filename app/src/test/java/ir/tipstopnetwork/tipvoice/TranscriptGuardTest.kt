package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.TranscriptGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptGuardTest {
    private val enFa = setOf("en", "fa")

    @Test fun collapsesEnglishPhraseLoop() {
        val s = "this is a test to see if this works to see if this works to see if this works"
        assertEquals("this is a test to see if this works", TranscriptGuard.clean(s, enFa))
    }

    @Test fun collapsesPersianWordLoop() {
        val s = "بذار ببینم چی میگه " + "میگه ".repeat(40) + "می خوام بدونم"
        assertEquals("بذار ببینم چی میگه می خوام بدونم", TranscriptGuard.clean(s, enFa))
    }

    @Test fun collapsesShortWordFillerLoop() {
        val s = "که ".repeat(60).trim()
        assertEquals("که", TranscriptGuard.clean(s, enFa))
    }

    @Test fun collapsesCharacterLoopAndPartialTail() {
        val s = "امیدوارم رو" + "ویدوید".repeat(1) + "وید".repeat(30) + "وی"
        val out = TranscriptGuard.clean(s, enFa)
        assertTrue(out, out.length < 25)
    }

    @Test fun keepsLegitimateShortRepeats() {
        assertEquals("it is very very good", TranscriptGuard.clean("it is very very good", enFa))
        assertEquals("no no no way", TranscriptGuard.clean("no no no way", enFa))
        assertEquals("ha ha ha", TranscriptGuard.clean("ha ha ha", enFa))
        assertEquals("نه نه نه نمیشه", TranscriptGuard.clean("نه نه نه نمیشه", enFa))
    }

    @Test fun dropsStrayLatinDiacriticWordsWhenOnlyEnglishAndPersian() {
        val out = TranscriptGuard.clean("سلام دنیا Čero hamaš tekiroari", enFa)
        assertEquals("سلام دنیا tekiroari", out)
    }

    @Test fun keepsDiacriticsWhenALatinDiacriticLanguageIsSelected() {
        assertEquals("Çok güzel", TranscriptGuard.clean("Çok güzel", setOf("tr", "en")))
    }

    @Test fun dropsOtherScripts() {
        assertEquals("hello world", TranscriptGuard.clean("hello привет world", setOf("en")))
    }

    @Test fun noLanguageSelectedKeepsAllScripts() {
        assertEquals("hello привет", TranscriptGuard.clean("hello привет", emptySet()))
    }

    @Test fun disabledLeavesTextUntouched() {
        val s = "که ".repeat(10)
        assertEquals(s, TranscriptGuard.clean(s, enFa, enabled = false))
    }

    @Test fun preservesLineBreaks() {
        assertEquals("one two\n\nthree", TranscriptGuard.clean("one two\n\nthree", enFa))
    }

    @Test fun inspectFlagsLoopsAndForeignScript() {
        val loop = TranscriptGuard.inspect("که " + "که ".repeat(20), enFa)
        assertTrue(loop.isSuspicious)
        assertTrue(loop.hadRepeatLoop)
        val foreign = TranscriptGuard.inspect("سلام Čero", enFa)
        assertTrue(foreign.droppedForeignScript)
        assertTrue(foreign.isSuspicious)
        val clean = TranscriptGuard.inspect("it is very very good", enFa)
        assertTrue(!clean.isSuspicious)
        assertTrue(clean.damage < loop.damage)
    }
}

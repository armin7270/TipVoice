// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.AutoLanguageChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLanguageChoiceTest {
    private fun fa(text: String, meanLp: Double, tokens: Int, words: Int, damage: Int = 0) =
        AutoLanguageChoice.Attempt("fa", text, meanLp * tokens, tokens, words, damage)

    private fun az(text: String, meanLp: Double, tokens: Int, words: Int, damage: Int = 0) =
        AutoLanguageChoice.Attempt("az", text, meanLp * tokens, tokens, words, damage)

    @Test fun clearPersianWins() {
        val d = AutoLanguageChoice.choose(
            fa("من امروز به خانه می‌روم و خیلی خوب است", -0.25, 18, 8),
            az("mən bu gün evə gedirəm", -1.6, 12, 5),
            speechMs = 3000, prior = "az",
        )
        assertEquals("fa", d.winner.attempt.code)
    }

    @Test fun clearAzerbaijaniWins() {
        val d = AutoLanguageChoice.choose(
            fa("من امروز خانه", -1.8, 8, 3),
            az("mən indi evə gedirəm və çox yaxşıdır", -0.3, 16, 7),
            speechMs = 3000, prior = "fa",
        )
        assertEquals("az", d.winner.attempt.code)
    }

    @Test fun shortConfidentFragmentDoesNotBeatFullCoverage() {
        // fa decode dropped most of the sentence but is very confident about 2 words.
        val d = AutoLanguageChoice.choose(
            fa("سلام دنیا", -0.05, 4, 2),
            az("mən indi evə gedirəm və çox yaxşıdır sabah işə gedəcəyəm", -0.55, 24, 10),
            speechMs = 5000, prior = "fa",
        )
        assertEquals("az", d.winner.attempt.code)
    }

    @Test fun nearTieKeepsPrior() {
        val d = AutoLanguageChoice.choose(
            fa("سلام", -0.4, 3, 1),
            az("salam", -0.38, 3, 1),
            speechMs = 900, prior = "fa",
        )
        assertEquals("fa", d.winner.attempt.code)
        assertTrue(d.usedPrior || d.margin >= 0)
    }

    @Test fun damagePenalisesRepeatLoop() {
        val d = AutoLanguageChoice.choose(
            fa("خانه خانه خانه خانه", -0.3, 12, 4, damage = 1200),
            az("mən evə gedirəm indi", -0.5, 10, 4),
            speechMs = 2500, prior = "fa",
        )
        assertEquals("az", d.winner.attempt.code)
    }

    @Test fun englishLookingLatinPenalisesAzerbaijani() {
        val s = AutoLanguageChoice.linguisticSigns(
            az("thank you very much please", -0.4, 10, 5)
        )
        assertTrue(s < 0)
    }

    @Test fun missingNativeScoreStillDecidesBySigns() {
        val d = AutoLanguageChoice.choose(
            AutoLanguageChoice.Attempt("fa", "من به خانه می‌روم", null, 0, 4, 0),
            AutoLanguageChoice.Attempt("az", "thank you", null, 0, 2, 0),
            speechMs = 2000, prior = "az",
        )
        assertEquals("fa", d.winner.attempt.code)
    }

    @Test fun logLineHasNumbersOnlyNoUserText() {
        val d = AutoLanguageChoice.choose(
            fa("متن محرمانه کاربر", -0.3, 9, 3),
            az("gizli mətn", -0.9, 6, 2),
            speechMs = 2000, prior = "fa",
        )
        val line = AutoLanguageChoice.logLine(d, 2000, "fa")
        assertTrue(!line.contains("محرمانه"))
        assertTrue(!line.contains("gizli"))
        assertTrue(line.contains("winner="))
    }
}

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

    @Test fun longTakeWitnessShortIncompleteDecodeLoses() {
        // 2026-12-19 14:26 device witness numbers: 16.06 s speech, prior=az,
        // fa 146 chars/30 words logpSum=-15.75 tokens=59 (score 0.957) vs
        // az 47 chars/7 words logpSum=-9.28 tokens=24 (score 0.182).
        val d = AutoLanguageChoice.choose(
            AutoLanguageChoice.Attempt("fa", "من امروز به خانه می‌روم و خیلی خوب است و بعد به کار می‌روم", -15.75, 59, 30, 0),
            AutoLanguageChoice.Attempt("az", "mən indi evə gedirəm və çox yaxşıdır", -9.28, 24, 7, 0),
            speechMs = 16_060, prior = "az",
        )
        assertEquals("fa", d.winner.attempt.code)
        // The short side paid the relative-coverage penalty.
        assertTrue(d.loser.relativeCoverage < -0.5)
        assertTrue(d.margin > 0.35)
    }

    @Test fun priorWitnessesUnchangedByRelativeCoverage() {
        // Pure Azerbaijani witness: az 1.073 vs fa -2.350 (6 vs 4 words).
        val pure = AutoLanguageChoice.choose(
            AutoLanguageChoice.Attempt("fa", "نه وار نه یوخ", -12.91, 14, 4, 0),
            AutoLanguageChoice.Attempt("az", "nə var nə yox necəsən hardasan", -4.61, 17, 6, 0),
            speechMs = 2_460, prior = "fa",
        )
        assertEquals("az", pure.winner.attempt.code)
        assertEquals(0.0, pure.winner.relativeCoverage, 0.001)
        // Mixed witness: az -0.193 vs fa -0.428 (9 vs 12 words); the gap is
        // inside the conservative margin, so the fa prior was kept on device.
        val mixed = AutoLanguageChoice.choose(
            AutoLanguageChoice.Attempt("fa", "من امروز به خانه می‌روم و خیلی خوب است چه خبر", -16.29, 31, 12, 0),
            AutoLanguageChoice.Attempt("az", "nə var nə yox necəsən hardasan nə xəbər", -19.38, 37, 9, 0),
            speechMs = 7_680, prior = "fa",
        )
        assertEquals("fa", mixed.winner.attempt.code)
        assertEquals(0.0, mixed.winner.relativeCoverage, 0.001)
        assertEquals(0.0, mixed.loser.relativeCoverage, 0.001)
    }

    @Test fun longHallucinatedDecodeDoesNotWinOnLength() {
        // 4 s of speech cannot hold 30 words; the plausible decode must win
        // even though the hallucination is confident and much longer.
        val d = AutoLanguageChoice.choose(
            fa("من امروز به خانه می‌روم و خیلی خوب است و بعد فردا صبح به کار می‌روم و شب برمی‌گردم خانه", -0.2, 60, 30),
            az("mən indi evə gedirəm və çox yaxşıdır sabah", -0.5, 16, 8),
            speechMs = 4_000, prior = "fa",
        )
        assertEquals("az", d.winner.attempt.code)
    }

    @Test fun mixedScriptPersianAttemptLosesToCleanAzerbaijani() {
        // 0.1.18 witness class: fa decode leaked Azerbaijani Latin letters.
        val d = AutoLanguageChoice.choose(
            fa("من evə gedirəm خیلی yaxşıdır", -0.35, 14, 6),
            az("mən indi evə gedirəm və çox yaxşıdır", -0.40, 16, 7),
            speechMs = 3000, prior = "fa",
        )
        assertEquals("az", d.winner.attempt.code)
    }

    @Test fun mixedScriptAzerbaijaniAttemptLosesToCleanPersian() {
        // az decode leaked Persian-script words with پ چ گ ژ.
        val d = AutoLanguageChoice.choose(
            fa("من امروز به خانه می‌روم و خیلی خوب است", -0.40, 18, 8),
            az("mən evə gedirəm چطور گفتی پنجره", -0.35, 14, 6),
            speechMs = 3000, prior = "az",
        )
        assertEquals("fa", d.winner.attempt.code)
    }

    @Test fun lowMarginKeepsPriorAndLogsMargin() {
        // Whole-vs-whole scores nearly equal: prior decides, margin is logged.
        val d = AutoLanguageChoice.choose(
            fa("سلام دنیا امروز", -0.40, 8, 3),
            az("salam dünya bu gün", -0.38, 8, 4),
            speechMs = 1800, prior = "az",
        )
        assertEquals("az", d.winner.attempt.code)
        val line = AutoLanguageChoice.logLine(d, 1800, "az")
        assertTrue(line.contains("margin="))
        assertTrue(line.contains("usedPrior="))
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

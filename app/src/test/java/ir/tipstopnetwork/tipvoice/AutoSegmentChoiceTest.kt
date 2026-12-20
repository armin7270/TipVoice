package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.text.AutoLanguageChoice
import ir.tipstopnetwork.tipvoice.text.AutoSegmentChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSegmentChoiceTest {

    private fun attempt(code: String, text: String, logp: Double, tokens: Int, words: Int) =
        AutoLanguageChoice.Attempt(code, text, logp, tokens, words, damage = 0)

    private fun faSegment() = AutoSegmentChoice.SegmentInput(
        fa = attempt("fa", "خب آنا با نسخه جدید دارم باهات صحبت می‌کنم", -6.0, 20, 9),
        az = attempt("az", "yeni versiya ilə danışıram", -12.0, 12, 4),
        speechMs = 4_000,
    )

    private fun azSegment() = AutoSegmentChoice.SegmentInput(
        fa = attempt("fa", "سن هال ن جده هارداسان", -8.0, 14, 6),
        az = attempt("az", "sən halın necədir hardasan", -1.6, 12, 4),
        speechMs = 2_200,
    )

    @Test fun mixedFaThenAzPicksEachSegmentWinner() {
        // 0.1.18 witness: whole-take fa won and mangled the Azerbaijani tail.
        val decisions = AutoSegmentChoice.chooseAll(listOf(faSegment(), azSegment()), prior = "fa")
        assertEquals(listOf("fa", "az"), decisions.map { it.winnerCode })
    }

    @Test fun mixedAzThenFaPicksEachSegmentWinner() {
        val decisions = AutoSegmentChoice.chooseAll(listOf(azSegment(), faSegment()), prior = "az")
        assertEquals(listOf("az", "fa"), decisions.map { it.winnerCode })
    }

    @Test fun pureSegmentsKeepOneLanguage() {
        val decisions = AutoSegmentChoice.chooseAll(listOf(azSegment(), azSegment()), prior = "fa")
        assertEquals(listOf("az", "az"), decisions.map { it.winnerCode })
    }

    @Test fun shortUncertainSegmentFollowsNeighbours() {
        // Two-word segment with a small az edge between Persian segments must
        // not flip the language on its own.
        val short = AutoSegmentChoice.SegmentInput(
            fa = attempt("fa", "خوب است", -1.4, 5, 2),
            az = attempt("az", "yaxşıdır", -1.6, 4, 1),
            speechMs = 900,
        )
        val decisions = AutoSegmentChoice.chooseAll(
            listOf(faSegment(), short, faSegment()), prior = "fa",
        )
        assertEquals(listOf("fa", "fa", "fa"), decisions.map { it.winnerCode })
    }

    @Test fun singleSegmentFallsBackToWholeChoice() {
        val decisions = AutoSegmentChoice.chooseAll(listOf(azSegment()), prior = "fa")
        assertEquals(1, decisions.size)
        assertEquals("az", decisions[0].winnerCode)
    }

    @Test fun blankSideSegmentDecidesForOtherLanguage() {
        // 2026-12-20 19:59 witness: segment 1 az blank (forced-language
        // blank on mismatched speech) killed the whole segment path and fa
        // won the 17 s take. Blank is decisive per segment, and smoothing
        // must never flip a segment onto its blank side.
        val faOnly = AutoSegmentChoice.SegmentInput(
            fa = attempt("fa", "خب دارم صحبت می‌کنم", -3.29, 5, 2),
            az = attempt("az", "", 0.0, 0, 0),
            speechMs = 1_480,
        )
        val decisions = AutoSegmentChoice.chooseAll(
            listOf(faOnly, azSegment(), azSegment()), prior = "az",
        )
        assertEquals(listOf("fa", "az", "az"), decisions.map { it.winnerCode })
        assertTrue(decisions.none { it.winnerText.isBlank() })
    }

    @Test fun joinAddsStopOnlyOnLanguageSwitchAndDedupesOverlap() {
        val joined = AutoSegmentChoice.joinSegments(
            listOf(
                "fa" to "دارم باهات صحبت می‌کنم",
                "az" to "سن حالین نئجه‌دی هارداسان؟",
            )
        )
        assertEquals("دارم باهات صحبت می‌کنم. سن حالین نئجه‌دی هارداسان؟", joined)

        val sameLanguage = AutoSegmentChoice.joinSegments(
            listOf("fa" to "امروز به خانه", "fa" to "خانه می‌روم و کتاب می‌خوانم")
        )
        assertEquals("امروز به خانه می‌روم و کتاب می‌خوانم", sameLanguage)
        assertTrue(!sameLanguage.contains(". "))
    }
}

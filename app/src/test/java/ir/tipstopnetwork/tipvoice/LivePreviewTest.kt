package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LivePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePreviewTest {
    @Test fun partialShowsOpenThenTail() {
        val preview = LivePreview()
        val text = preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"}],"tail":[{"text":"امروز"}]}]"""
        )
        assertEquals("سلام دنیا امروز", text)
        assertEquals(text, preview.text)
    }

    @Test fun newPartialReplacesPreviousPartial() {
        val preview = LivePreview()
        preview.apply("""[{"type":"partial","open":[{"text":"سلام"}],"tail":[{"text":"دن"}]}]""")
        val text = preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"}],"tail":[]}]"""
        )
        assertEquals("سلام دنیا", text)
    }

    @Test fun commitAppendsAndPartialContinuesAfterIt() {
        val preview = LivePreview()
        preview.apply("""[{"type":"partial","open":[{"text":"سلام."}],"tail":[{"text":"چطوری"}]}]""")
        // One push can carry the commit and the fresh partial that follows it.
        val text = preview.apply(
            """[{"type":"commit","words":[{"text":"سلام."}]},
                {"type":"partial","open":[{"text":"چطوری؟"}],"tail":[{"text":"خوبم"}]}]"""
        )
        assertEquals("سلام. چطوری؟ خوبم", text)
        // A later commit keeps stacking on the earlier ones.
        assertEquals(
            "سلام. چطوری؟ خوبم ممنون",
            preview.apply(
                """[{"type":"commit","words":[{"text":"چطوری؟"}]},
                    {"type":"partial","open":[{"text":"خوبم"},{"text":"ممنون"}],"tail":[]}]"""
            )
        )
    }

    @Test fun replaceSwapsCommittedAndDropsPartial() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"یک."}]},{"type":"partial","open":[{"text":"دو"}],"tail":[]}]""")
        val text = preview.apply(
            """[{"type":"replace","words":[{"text":"یک."},{"text":"\n\n","join":true},{"text":"دو."}]}]"""
        )
        assertEquals("یک.\n\nدو.", text)
    }

    @Test fun languageAndEouEventsCarryNoText() {
        val preview = LivePreview()
        preview.apply("""[{"type":"partial","open":[{"text":"سلام"}],"tail":[]}]""")
        assertEquals(
            "سلام",
            preview.apply("""[{"type":"language","lang":"fa"},{"type":"eou","at":3.1,"p":0.93}]""")
        )
    }

    @Test fun joinedUnitsGetNoSpace() {
        val preview = LivePreview()
        assertEquals(
            "你好世界",
            preview.apply(
                """[{"type":"partial","open":[{"text":"你"},{"text":"好","join":true}],
                    "tail":[{"text":"世","join":true},{"text":"界","join":true}]}]"""
            )
        )
    }

    @Test fun malformedInputLeavesPreviewUntouched() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"}]}]""")
        assertEquals("سلام", preview.apply(null))
        assertEquals("سلام", preview.apply(""))
        assertEquals("سلام", preview.apply("not json"))
        assertEquals("سلام", preview.apply("""[{"type":"partial","open":"oops"}]"""))
        assertEquals("سلام", preview.apply("[]"))
    }

    @Test fun commitOverlapTailHeadIsNotDuplicated() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"}]}]""")
        // The next segment's re-decode re-emits the shared word; only the new words are appended.
        assertEquals(
            "سلام دنیا امروز هوا خوبه",
            preview.apply(
                """[{"type":"commit","words":[{"text":"امروز"},{"text":"هوا"},{"text":"خوبه"}]}]"""
            )
        )
        // Multi-word overlap, and punctuation differences do not defeat the match.
        assertEquals(
            "سلام دنیا امروز هوا خوبه فردا می‌بینمت",
            preview.apply(
                """[{"type":"commit","words":[{"text":"خوبه."},{"text":"فردا"},{"text":"می‌بینمت"}]}]"""
            )
        )
    }

    @Test fun fullyDuplicateCommitAddsNothing() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"}]}]""")
        assertEquals(
            "سلام دنیا",
            preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"}]}]""")
        )
        assertEquals(
            "سلام دنیا امروز",
            preview.apply("""[{"type":"partial","open":[{"text":"امروز"}],"tail":[]}]""")
        )
    }

    @Test fun partialRepeatingCommittedTailIsStripped() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"}]}]""")
        assertEquals(
            "سلام دنیا امروز",
            preview.apply(
                """[{"type":"partial","open":[{"text":"دنیا"},{"text":"امروز"}],"tail":[]}]"""
            )
        )
    }

    @Test fun commitAbsorbsStandingPartialWithoutDuplication() {
        val preview = LivePreview()
        preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"}],"tail":[]}]"""
        )
        // Commit arrives without a fresh partial in the same batch: the absorbed words must
        // not stay behind in the partial and show twice.
        assertEquals(
            "سلام دنیا امروز",
            preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"}]}]""")
        )
    }

    @Test fun severePartialRegressionWithoutCommitIsIgnored() {
        val preview = LivePreview()
        val full = preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"},
                {"text":"هوا"},{"text":"خوبه"}],"tail":[]}]"""
        )
        assertEquals("سلام دنیا امروز هوا خوبه", full)
        // A re-decode hiccup collapsing the partial to one word must not wreck the display.
        assertEquals(full, preview.apply("""[{"type":"partial","open":[{"text":"سلام"}],"tail":[]}]"""))
        assertEquals(full, preview.apply("""[{"type":"partial","open":[],"tail":[]}]"""))
        // A same-length correction is normal churn and is accepted.
        assertEquals(
            "سلام دنیا امروز هوا عالیه",
            preview.apply(
                """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"},
                    {"text":"هوا"},{"text":"عالیه"}],"tail":[]}]"""
            )
        )
    }

    @Test fun partialShrinkAfterFreshCommitIsAllowed() {
        val preview = LivePreview()
        preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"},
                {"text":"هوا"},{"text":"خوبه"}],"tail":[]}]"""
        )
        // The words moved into committed, so the tiny new partial is legitimate.
        assertEquals(
            "سلام دنیا امروز هوا خوبه. فردا",
            preview.apply(
                """[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"},
                    {"text":"هوا"},{"text":"خوبه."}]},
                    {"type":"partial","open":[{"text":"فردا"}],"tail":[]}]"""
            )
        )
    }

    @Test fun committedSurvivesPartialChurn() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"}]}]""")
        assertEquals("سلام دنیا", preview.apply("""[{"type":"partial","open":[],"tail":[]}]"""))
        assertEquals(
            "سلام دنیا خداحافظ",
            preview.apply("""[{"type":"partial","open":[{"text":"خداحافظ"}],"tail":[]}]""")
        )
        assertEquals(2, preview.committedWordCount)
        assertEquals(1, preview.partialWordCount)
    }

    @Test fun stablePrefixCommitsGraduallyBeforeNativeCommit() {
        val preview = LivePreview()
        // First partial: nothing agreed yet, tail unsettled.
        preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"},
                {"text":"هوا"},{"text":"خوبه"},{"text":"فردا"}],"tail":[]}]"""
        )
        assertEquals(0, preview.stableWordCount)
        // Second re-decode agrees on the head and revises only the tail: head goes stable,
        // last three words stay partial — no waiting for a native sentence-end commit.
        val text = preview.apply(
            """[{"type":"partial","open":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز"},
                {"text":"باد"},{"text":"عالیه"},{"text":"فردا"},{"text":"می‌بینمت"}],"tail":[]}]"""
        )
        assertEquals("سلام دنیا امروز باد عالیه فردا می‌بینمت", text)
        assertEquals(3, preview.stableWordCount)
        assertEquals(3, preview.committedWordCount)
        assertEquals(4, preview.partialWordCount)
        assertEquals("سلام دنیا امروز".length, preview.stableCharCount)
        // A native commit absorbing the stable words keeps the settled head (0.1.9 log:
        // stableWords fell 3 -> 1 across a commit and hit 0 with settledWords=8).
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"},{"text":"دنیا"},{"text":"امروز."}]}]""")
        assertEquals(3, preview.nativeCommittedWordCount)
        assertEquals(3, preview.stableWordCount)
        assertEquals(preview.stableWordCount, preview.shownSettledWordCount)
    }

    @Test fun stableHeadNeverRetreatsOrLeaps() {
        // 0.1.6 device log: stableWords went 8 -> 1 -> 13 across re-decodes.
        val preview = LivePreview()
        fun partial(vararg words: String): String {
            val json = words.joinToString(",") { """{"text":"$it"}""" }
            return preview.apply("""[{"type":"partial","open":[$json],"tail":[]}]""")
        }
        val head = arrayOf("یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده", "یازده", "دوازده")
        partial(*head)
        assertEquals(0, preview.stableWordCount)
        partial(*head, "سیزده")
        // Agreed head is long, but growth is rate-limited instead of leaping.
        assertEquals(4, preview.stableWordCount)
        partial(*head, "سیزده", "چهارده")
        assertEquals(8, preview.stableWordCount)
        // A re-decode revising an early word must not pull the stable head back to ~1.
        partial("یک", "دو", "سه", "تغییر", "پنج", "شش", "هفت", "هشت", "نه", "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده")
        assertEquals(8, preview.stableWordCount)
        // And it resumes gliding forward from there, a few words at a time.
        partial("یک", "دو", "سه", "تغییر", "پنج", "شش", "هفت", "هشت", "نه", "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده")
        assertEquals(12, preview.stableWordCount)
    }

    @Test fun stableHeadSurvivesNativeCommitsWithoutRetreating() {
        // 0.1.9 log shape: settled 3/stable 3, then a commit made stable fall to 1.
        val preview = LivePreview()
        fun partial(vararg words: String) {
            val json = words.joinToString(",") { """{"text":"$it"}""" }
            preview.apply("""[{"type":"partial","open":[$json],"tail":[]}]""")
        }
        partial("یک", "دو", "سه", "چهار", "پنج", "شش")
        partial("یک", "دو", "سه", "چهار", "پنج", "شش", "هفت")
        val before = preview.stableWordCount
        assertTrue(before > 0)
        preview.apply("""[{"type":"commit","words":[{"text":"یک"},{"text":"دو"},{"text":"سه"}]}]""")
        assertTrue(preview.stableWordCount >= before)
        partial("چهار", "پنج", "شش", "هفت", "هشت", "نه")
        partial("چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده")
        assertTrue(preview.stableWordCount >= before)
        assertEquals(preview.stableWordCount, preview.shownSettledWordCount)
    }

    @Test fun resetClearsEverything() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"}]},{"type":"partial","open":[{"text":"دنیا"}],"tail":[]}]""")
        preview.reset()
        assertEquals("", preview.text)
        assertEquals("تازه", preview.apply("""[{"type":"partial","open":[{"text":"تازه"}],"tail":[]}]"""))
    }
}

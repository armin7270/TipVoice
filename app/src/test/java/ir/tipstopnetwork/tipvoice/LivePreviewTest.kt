package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.LivePreview
import org.junit.Assert.assertEquals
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

    @Test fun resetClearsEverything() {
        val preview = LivePreview()
        preview.apply("""[{"type":"commit","words":[{"text":"سلام"}]},{"type":"partial","open":[{"text":"دنیا"}],"tail":[]}]""")
        preview.reset()
        assertEquals("", preview.text)
        assertEquals("تازه", preview.apply("""[{"type":"partial","open":[{"text":"تازه"}],"tail":[]}]"""))
    }
}

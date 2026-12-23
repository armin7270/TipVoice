package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.LiveLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveLogTest {

    @Before fun setUp() = LiveLog.clear()

    @After fun tearDown() = LiveLog.clear()

    @Test fun addFormatsTimestampCategoryAndMessage() {
        LiveLog.add("insert", "path=paste chars=42 ok=true")

        val lines = LiveLog.lines.value
        assertEquals(1, lines.size)
        assertTrue(
            lines.single(),
            Regex("""^\d{2}:\d{2}:\d{2} \[insert\] path=paste chars=42 ok=true$""")
                .matches(lines.single())
        )
    }

    @Test fun linesKeepInsertionOrderOldestFirst() {
        LiveLog.add("bubble", "shown")
        LiveLog.add("asr", "started chars=0")
        LiveLog.add("asr", "finished chars=17")

        val lines = LiveLog.lines.value
        assertEquals(3, lines.size)
        assertTrue(lines[0].endsWith("[bubble] shown"))
        assertTrue(lines[1].endsWith("[asr] started chars=0"))
        assertTrue(lines[2].endsWith("[asr] finished chars=17"))
    }

    @Test fun capDropsOldestLines() {
        repeat(LiveLog.MAX_LINES + 5) { i -> LiveLog.add("event", "n=$i") }

        val lines = LiveLog.lines.value
        assertEquals(LiveLog.MAX_LINES, lines.size)
        assertTrue(lines.first().endsWith("[event] n=5"))
        assertTrue(lines.last().endsWith("[event] n=${LiveLog.MAX_LINES + 4}"))
    }

    @Test fun clearEmptiesTheLog() {
        LiveLog.add("app", "started")
        LiveLog.clear()

        assertTrue(LiveLog.lines.value.isEmpty())
    }

    @Test fun snapshotTextPutsHeaderBeforeLines() {
        LiveLog.add("insert", "path=setText chars=9 ok=false")
        LiveLog.add("insert", "path=paste chars=9 ok=true")

        val snapshot = LiveLog.snapshotText("=== TipVoice live log (no user text) ===")
        val snapshotLines = snapshot.lines()
        assertEquals("=== TipVoice live log (no user text) ===", snapshotLines.first())
        assertEquals(3, snapshotLines.size)
        assertTrue(snapshotLines[1].endsWith("[insert] path=setText chars=9 ok=false"))
        assertTrue(snapshotLines[2].endsWith("[insert] path=paste chars=9 ok=true"))
    }

    @Test fun snapshotTextWhenEmptySaysSo() {
        assertEquals(
            "header\n(no log lines)",
            LiveLog.snapshotText("header")
        )
        assertEquals("(no log lines)", LiveLog.snapshotText("  "))
    }

    @Test fun newlinesAndTabsCollapseToOneLine() {
        LiveLog.add("asr\n", "started\tchars=3\r\nretry=1")

        val lines = LiveLog.lines.value
        assertEquals(1, lines.size)
        assertTrue(lines.single().endsWith("[asr] started chars=3 retry=1"))
    }

    @Test fun blankMessageIsIgnoredAndBlankCategoryFallsBack() {
        LiveLog.add("asr", "   ")
        LiveLog.add("", "started")

        val lines = LiveLog.lines.value
        assertEquals(1, lines.size)
        assertTrue(lines.single().endsWith("[app] started"))
    }

    @Test fun overLongMessageIsTruncated() {
        LiveLog.add("event", "x".repeat(500))

        val message = LiveLog.lines.value.single().substringAfter("[event] ")
        assertEquals(340, message.length) // 0.1.32: raised so VAD line is not cut
    }
}

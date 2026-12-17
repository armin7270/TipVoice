package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.HistoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HistoryStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store() = HistoryStore(java.io.File(tmp.root, "h/history.json"))

    @Test fun startsEmptyAndWritesNothingUntilUsed() {
        val s = store()
        assertEquals(0, s.entries.value.size)
        assertFalse(java.io.File(tmp.root, "h/history.json").exists())
    }

    @Test fun addsNewestFirstAndPersists() {
        val s = store()
        s.add("first note", 1)
        s.add("second note here", 2)
        assertEquals(listOf("second note here", "first note"), s.entries.value.map { it.text })
        assertEquals(listOf("second note here", "first note"), store().entries.value.map { it.text })
    }

    @Test fun ignoresBlankText() {
        val s = store(); s.add("   ")
        assertEquals(0, s.entries.value.size)
    }

    @Test fun countsWordsIncludingPersian() {
        assertEquals(3, HistoryStore.countWords("  one  two\nthree "))
        assertEquals(3, HistoryStore.countWords("سلام دنیا خوبی"))
        assertEquals(0, HistoryStore.countWords(""))
        val s = store(); s.add("a b c", 1); s.add("d e", 2)
        assertEquals(5, s.totalWords())
    }

    @Test fun removeAndClearDeleteTheFile() {
        val s = store()
        s.add("keep", 1); s.add("drop", 2)
        s.remove(s.entries.value.first { it.text == "drop" })
        assertEquals(listOf("keep"), store().entries.value.map { it.text })
        s.clear()
        assertEquals(0, store().entries.value.size)
        assertFalse(java.io.File(tmp.root, "h/history.json").exists())
    }

    @Test fun isCapped() {
        val s = store()
        repeat(HistoryStore.MAX_ENTRIES + 20) { s.add("entry $it", it.toLong()) }
        assertEquals(HistoryStore.MAX_ENTRIES, s.entries.value.size)
        assertEquals("entry ${HistoryStore.MAX_ENTRIES + 19}", s.entries.value.first().text)
    }

    @Test fun corruptFileIsIgnored() {
        java.io.File(tmp.root, "h").mkdirs()
        java.io.File(tmp.root, "h/history.json").writeText("{not json")
        assertEquals(0, store().entries.value.size)
    }
}

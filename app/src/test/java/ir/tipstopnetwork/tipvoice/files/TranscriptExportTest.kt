// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranscriptExportTest {
    @get:Rule val tmp = TemporaryFolder()

    private val utc = TimeZone.getTimeZone("UTC")
    // 2026-12-05 09:30 UTC
    private val created = 1796463000000L
    private val doc = TranscriptDoc(
        title = "Weekly sync",
        createdAt = created,
        sourceName = "Recording 12.m4a",
        paragraphs = listOf(
            Paragraph(0, "Good morning everyone, let's start with the roadmap."),
            Paragraph(65_400, "سلام به همه، امروز درباره‌ی برنامه صحبت می‌کنیم."),
            Paragraph(3_725_000, "# not a heading & <b>not markup</b>"),
        ),
        timeZone = utc,
    )
    private val rlm = "\u200F"

    @Test fun stamps() {
        assertEquals("00:00:00", TranscriptExport.stamp(999))
        assertEquals("00:01:05", TranscriptExport.stamp(65_400))
        assertEquals("01:02:05", TranscriptExport.stamp(3_725_000))
    }

    @Test fun rtlDetection() {
        assertTrue(TranscriptExport.isRtl("سلام"))
        assertTrue(TranscriptExport.isRtl("  «שלום» hello"))
        assertFalse(TranscriptExport.isRtl("hello سلام"))
        assertFalse(TranscriptExport.isRtl("123 ..."))
    }

    @Test fun txtGolden() {
        val expected = """
            |Weekly sync
            |Date: 2026-12-05 09:30
            |Source: Recording 12.m4a
            |
            |[00:00:00] Good morning everyone, let's start with the roadmap.
            |
            |[00:01:05] ${rlm}سلام به همه، امروز درباره‌ی برنامه صحبت می‌کنیم.
            |
            |[01:02:05] # not a heading & <b>not markup</b>
            |""".trimMargin()
        assertEquals(expected, TranscriptExport.txt(doc, timestamps = true))
        val plain = TranscriptExport.txt(doc, timestamps = false)
        assertFalse(plain.contains("[00:"))
        assertTrue(plain.contains("\n\n${rlm}سلام"))
    }

    @Test fun markdownHeadingsGolden() {
        val expected = """
            |# Weekly sync
            |
            |- **Date:** 2026-12-05 09:30
            |- **Source:** Recording 12.m4a
            |
            |### 00:00:00
            |
            |Good morning everyone, let's start with the roadmap.
            |
            |### 00:01:05
            |
            |${rlm}سلام به همه، امروز درباره‌ی برنامه صحبت می‌کنیم.
            |
            |### 01:02:05
            |
            |\# not a heading & <b>not markup</b>
            |""".trimMargin()
        assertEquals(expected, TranscriptExport.markdown(doc, timestamps = true, style = MdTimestamps.HEADINGS))
    }

    @Test fun markdownInlineGolden() {
        val md = TranscriptExport.markdown(doc, timestamps = true, style = MdTimestamps.INLINE)
        assertTrue(md.contains("\n**[00:00:00]** Good morning"))
        assertTrue(md.contains("\n${rlm}**[00:01:05]** سلام"))
        assertFalse(md.contains("###"))
        val none = TranscriptExport.markdown(doc, timestamps = false)
        assertFalse(none.contains("00:01:05"))
    }

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes().toString(Charsets.UTF_8) }
        }
        return out
    }

    private fun xml(s: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(ByteArrayInputStream(s.toByteArray(Charsets.UTF_8)))

    @Test fun docxStructureAndRtl() {
        val bytes = TranscriptExport.docx(doc, timestamps = true)
        val parts = unzip(bytes)
        assertEquals(
            setOf("[Content_Types].xml", "_rels/.rels", "docProps/core.xml", "docProps/app.xml", "word/_rels/document.xml.rels", "word/styles.xml", "word/document.xml"),
            parts.keys,
        )
        // Every part is well-formed XML.
        parts.values.forEach { xml(it) }
        assertTrue(parts["[Content_Types].xml"]!!.contains("wordprocessingml.document.main+xml"))

        val w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val dom = xml(parts["word/document.xml"]!!)
        val paras = dom.getElementsByTagNameNS(w, "p").let { nl -> (0 until nl.length).map { nl.item(it) as Element } }
        fun text(p: Element) = p.getElementsByTagNameNS(w, "t").let { nl -> (0 until nl.length).joinToString("") { nl.item(it).textContent } }
        fun style(p: Element) = (p.getElementsByTagNameNS(w, "pStyle").item(0) as Element?)?.getAttributeNS(w, "val")
        fun bidi(p: Element) = p.getElementsByTagNameNS(w, "bidi").length > 0
        fun rtlRun(p: Element) = p.getElementsByTagNameNS(w, "rtl").length > 0

        assertEquals(listOf("Weekly sync", "2026-12-05 09:30 · Recording 12.m4a", "00:00:00", "Good morning everyone, let's start with the roadmap.",
            "00:01:05", "سلام به همه، امروز درباره‌ی برنامه صحبت می‌کنیم.", "01:02:05", "# not a heading & <b>not markup</b>"), paras.map(::text))
        assertEquals(listOf("Title", "Subtitle", "Heading2", null, "Heading2", null, "Heading2", null), paras.map(::style))
        val persian = paras[5]
        assertTrue(bidi(persian)); assertTrue(rtlRun(persian))
        assertTrue(bidi(paras[4])) // its timestamp heading is right-aligned with it
        assertFalse(bidi(paras[3])); assertFalse(rtlRun(paras[3]))
        // Markup in the text is escaped, not interpreted.
        assertTrue(parts["word/document.xml"]!!.contains("&lt;b&gt;not markup&lt;/b&gt;"))
    }

    @Test fun docxIsDeterministicAndWithoutTimestampsHasNoHeadings() {
        assertArrayEquals(TranscriptExport.docx(doc, true), TranscriptExport.docx(doc, true))
        val parts = unzip(TranscriptExport.docx(doc, timestamps = false))
        assertFalse(parts["word/document.xml"]!!.contains("Heading2\"/><w:bidi/><w:jc w:val=\"right\"/></w:pPr><w:r><w:rPr><w:rtl/></w:rPr><w:t xml:space=\"preserve\">00:"))
        assertFalse(parts["word/document.xml"]!!.contains(">00:01:05<"))
    }

    @Test fun docxReadsBackWithScrollbacksReader() {
        val f = tmp.newFile("t.docx").apply { writeBytes(TranscriptExport.docx(doc, timestamps = true)) }
        val paras = ScrollbackDocxReader.parse(f)
        assertEquals(1, paras[0].heading) // Title
        assertEquals("Weekly sync", paras[0].text)
        assertEquals(2, paras[2].heading) // timestamp heading
        assertEquals("00:00:00", paras[2].text)
        val persian = paras.first { it.text.startsWith("سلام") }
        assertTrue(persian.rtl)
        assertEquals(0, persian.heading)
        assertFalse(paras.first { it.text.startsWith("Good morning") }.rtl)
    }

    @Test fun xmlStripsInvalidControlCharacters() {
        assertEquals("a b&amp;c", TranscriptExport.xml("a\u0001\tb&c"))
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What gets exported: a title, the date, the source file and the paragraphs with their start times. */
data class TranscriptDoc(
    val title: String,
    val createdAt: Long,
    val sourceName: String,
    val paragraphs: List<Paragraph>,
    val timeZone: TimeZone = TimeZone.getDefault(),
) {
    companion object {
        fun of(job: FileJob) = TranscriptDoc(job.title, job.createdAt, job.sourceName, job.paragraphs)
    }
}

enum class ExportFormat(val extension: String, val mime: String, val label: String) {
    TXT("txt", "text/plain", "Text (.txt)"),
    MARKDOWN("md", "text/markdown", "Markdown (.md)"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word (.docx)"),
}

/** Markdown timestamps: a small heading above each paragraph, or a bold prefix on the same line. */
enum class MdTimestamps { HEADINGS, INLINE }

/**
 * Exports transcripts. Right-to-left paragraphs (Persian, Arabic, Hebrew, Urdu…) are detected by their first
 * strong character: TXT and Markdown get a right-to-left mark so plain viewers lay them out correctly, and DOCX
 * paragraphs get `w:bidi` with `w:rtl` runs.
 */
object TranscriptExport {
    private const val RLM = '\u200F'

    fun stamp(ms: Long): String {
        val s = ms / 1000
        return "%02d:%02d:%02d".format(Locale.ROOT, s / 3600, (s / 60) % 60, s % 60)
    }

    fun date(doc: TranscriptDoc): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = doc.timeZone }.format(Date(doc.createdAt))

    /** True when the first strong character is right-to-left. */
    fun isRtl(text: String): Boolean {
        for (ch in text) {
            when (Character.getDirectionality(ch)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            }
        }
        return false
    }

    private fun bidi(text: String) = if (isRtl(text)) "$RLM$text" else text

    /** The transcript as plain text, as copied or shared. */
    fun plainText(doc: TranscriptDoc, timestamps: Boolean): String =
        doc.paragraphs.joinToString("\n\n") { p -> if (timestamps) "[${stamp(p.startMs)}] ${p.text}" else p.text }

    fun txt(doc: TranscriptDoc, timestamps: Boolean): String = buildString {
        append(bidi(doc.title)).append('\n')
        append("Date: ").append(date(doc)).append('\n')
        append("Source: ").append(doc.sourceName).append("\n\n")
        doc.paragraphs.forEachIndexed { i, p ->
            if (i > 0) append("\n\n")
            if (timestamps) append('[').append(stamp(p.startMs)).append("] ")
            append(bidi(p.text))
        }
        append('\n')
    }

    fun markdown(doc: TranscriptDoc, timestamps: Boolean, style: MdTimestamps = MdTimestamps.HEADINGS): String = buildString {
        append("# ").append(bidi(mdEscapeLine(doc.title))).append("\n\n")
        append("- **Date:** ").append(date(doc)).append('\n')
        append("- **Source:** ").append(mdEscapeInline(doc.sourceName)).append("\n\n")
        doc.paragraphs.forEachIndexed { i, p ->
            if (i > 0) append("\n\n")
            val text = mdEscapeLine(p.text)
            if (timestamps && style == MdTimestamps.HEADINGS) append("### ").append(stamp(p.startMs)).append("\n\n")
            if (timestamps && style == MdTimestamps.INLINE) {
                append(if (isRtl(p.text)) "$RLM" else "").append("**[").append(stamp(p.startMs)).append("]** ").append(text)
            } else append(bidi(text))
        }
        append('\n')
    }

    /** Keeps a paragraph from turning into a heading, list or quote by accident. */
    private fun mdEscapeLine(s: String): String =
        s.lines().joinToString("  \n") { line -> line.replace(Regex("^(\\s*)([#>*+\\-]|\\d+[.)])(\\s)"), "$1\\\\$2$3") }

    private fun mdEscapeInline(s: String): String = s.replace(Regex("([\\\\`*_\\[\\]])"), "\\\\$1")

    // ---- DOCX: a minimal WordprocessingML package (no third-party libraries) ----

    fun docx(doc: TranscriptDoc, timestamps: Boolean): ByteArray {
        val body = StringBuilder()
        body.append(paragraphXml(doc.title, style = "Title"))
        body.append(paragraphXml("${date(doc)} · ${doc.sourceName}", style = "Subtitle"))
        for (p in doc.paragraphs) {
            if (timestamps) body.append(paragraphXml(stamp(p.startMs), style = "Heading2", rtl = isRtl(p.text)))
            p.text.split('\n').forEach { line -> body.append(paragraphXml(line)) }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="$W"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>"""
        val parts = linkedMapOf(
            "[Content_Types].xml" to CONTENT_TYPES,
            "_rels/.rels" to ROOT_RELS,
            "docProps/core.xml" to coreXml(doc),
            "docProps/app.xml" to APP_XML,
            "word/_rels/document.xml.rels" to DOC_RELS,
            "word/styles.xml" to STYLES,
            "word/document.xml" to documentXml,
        )
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, text) in parts) {
                val data = text.toByteArray(Charsets.UTF_8)
                val entry = ZipEntry(name).apply { time = FIXED_ZIP_TIME }
                // A fixed time keeps the output deterministic for the golden tests.
                entry.method = ZipEntry.DEFLATED
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun paragraphXml(text: String, style: String? = null, rtl: Boolean = isRtl(text)): String {
        val pPr = buildString {
            if (style != null || rtl) {
                append("<w:pPr>")
                if (style != null) append("<w:pStyle w:val=\"").append(style).append("\"/>")
                if (rtl) append("<w:bidi/><w:jc w:val=\"right\"/>")
                append("</w:pPr>")
            }
        }
        val rPr = if (rtl) "<w:rPr><w:rtl/></w:rPr>" else ""
        val run = if (text.isEmpty()) "" else "<w:r>$rPr<w:t xml:space=\"preserve\">${xml(text)}</w:t></w:r>"
        return "<w:p>$pPr$run</w:p>"
    }

    fun xml(s: String): String = buildString(s.length) {
        for (c in s) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '"' -> append("&quot;")
            c == '\t' || c == '\n' || c == '\r' -> append(' ')
            c < ' ' || c == '\uFFFE' || c == '\uFFFF' -> {} // not allowed in XML 1.0
            else -> append(c)
        }
    }

    private fun coreXml(doc: TranscriptDoc): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(doc.createdAt))
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><dc:title>${xml(doc.title)}</dc:title><dc:creator>TipVoice</dc:creator><dcterms:created xsi:type="dcterms:W3CDTF">$iso</dcterms:created></cp:coreProperties>"""
    }

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    /** 2026-01-01 00:00 local; any fixed value works. */
    private const val FIXED_ZIP_TIME = 1767225600000L

    private val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/><Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/></Types>"""

    private val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/></Relationships>"""

    private val DOC_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""

    private val APP_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"><Application>TipVoice</Application></Properties>"""

    private val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="$W"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Tahoma"/><w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style><w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:pPr><w:spacing w:after="80"/></w:pPr><w:rPr><w:sz w:val="48"/><w:szCs w:val="48"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="Subtitle"><w:name w:val="Subtitle"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:rPr><w:color w:val="666666"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="240" w:after="40"/><w:outlineLvl w:val="1"/></w:pPr><w:rPr><w:b/><w:color w:val="2F5496"/><w:sz w:val="24"/></w:rPr></w:style></w:styles>"""
}

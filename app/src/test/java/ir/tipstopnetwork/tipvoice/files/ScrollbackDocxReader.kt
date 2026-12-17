// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
// Trimmed port of the DOCX reader in Scrollback (github.com/PouryaFA81/Scrollback,
// app/src/main/java/app/scrollback/office/Office.kt, GPL-3.0-or-later): paragraphs, runs and heading levels only.
// Used by the export tests to read TipVoice's DOCX output back the way an independent reader would.
package ir.tipstopnetwork.tipvoice.files

import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

object ScrollbackDocxReader {
    data class Para(val text: String, val heading: Int, val rtl: Boolean)

    private fun parser(input: InputStream): XmlPullParser = android.util.Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(input, null)
    }

    private val XmlPullParser.local: String get() = name.substringAfter(':')
    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
        return null
    }

    fun headingLevel(style: String?): Int {
        if (style == null) return 0
        val s = style.lowercase().replace(" ", "")
        if (s == "title") return 1
        if (s.startsWith("heading")) return s.removePrefix("heading").toIntOrNull()?.takeIf { it in 1..6 } ?: 0
        return 0
    }

    fun parse(file: File): List<Para> = ZipFile(file).use { zip ->
        val main = zip.getEntry("word/document.xml") ?: throw IOException("Not a Word document (word/document.xml missing)")
        val styles = HashMap<String, Int>()
        zip.getEntry("word/styles.xml")?.let { e ->
            zip.getInputStream(e).use { s ->
                val p = parser(s); var id: String? = null
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType != XmlPullParser.START_TAG) continue
                    when (p.local) {
                        "style" -> id = p.attr("styleId")
                        "name" -> { val lvl = headingLevel(p.attr("val")); val key = id; if (key != null && lvl > 0) styles[key] = lvl }
                    }
                }
            }
        }
        val out = ArrayList<Para>()
        zip.getInputStream(main).use { s ->
            val p = parser(s)
            var heading = 0; var rtl = false; var inRun = false; var inParaProps = false
            val text = StringBuilder()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.local) {
                        "p" -> { heading = 0; rtl = false; text.clear() }
                        "pPr" -> inParaProps = true
                        "pStyle" -> if (inParaProps) heading = styles[p.attr("val")] ?: headingLevel(p.attr("val"))
                        "bidi" -> if (inParaProps) rtl = true
                        "r" -> inRun = true
                        "t" -> if (inRun) text.append(p.nextText())
                    }
                    XmlPullParser.END_TAG -> when (p.local) {
                        "pPr" -> inParaProps = false
                        "r" -> inRun = false
                        "p" -> out.add(Para(text.toString(), heading, rtl))
                    }
                }
            }
        }
        out
    }
}

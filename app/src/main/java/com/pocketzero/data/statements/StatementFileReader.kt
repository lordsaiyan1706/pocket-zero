package com.pocketzero.data.statements

import com.pocketzero.domain.statements.DelimitedText
import com.pocketzero.domain.statements.HtmlTable
import com.pocketzero.domain.statements.StatementTable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class StatementFileException(message: String) : Exception(message)

/**
 * Reads a bank statement file into a table: CSV or other delimited text, Excel .xlsx, or the HTML-as-.xls files some
 * banks produce. Everything happens on the phone. Old binary .xls and PDF files are recognised and explained.
 */
object StatementFileReader {
    const val MAX_BYTES = 15 * 1024 * 1024
    private const val MAX_UNZIPPED = 60L * 1024 * 1024

    fun read(bytes: ByteArray): StatementTable {
        if (bytes.isEmpty()) throw StatementFileException("This file is empty.")
        if (bytes.size > MAX_BYTES) throw StatementFileException("This file is too large (over 15 MB).")
        val table = when {
            startsWith(bytes, 0x50, 0x4B, 0x03, 0x04) -> Xlsx.read(bytes)
            startsWith(bytes, 0xD0, 0xCF, 0x11, 0xE0) -> throw StatementFileException(
                "This is an older Excel (.xls) file, which can't be read here. Open it in Excel or Google Sheets and save it as .xlsx or .csv, " +
                    "or download the statement as CSV from net banking.",
            )
            startsWith(bytes, 0x25, 0x50, 0x44, 0x46) -> throw StatementFileException(
                "PDF statements aren't supported. Download the statement as Excel (.xlsx) or CSV from net banking instead.",
            )
            else -> {
                val text = decode(bytes)
                if (HtmlTable.looksLikeHtml(text)) HtmlTable.read(text) else DelimitedText.read(text)
            }
        }
        if (table.rows.size < 2) throw StatementFileException("No table found in this file.")
        return table
    }

    private fun startsWith(b: ByteArray, vararg prefix: Int) = b.size >= prefix.size && prefix.indices.all { (b[it].toInt() and 0xFF) == prefix[it] }

    private fun decode(b: ByteArray): String = when {
        startsWith(b, 0xFF, 0xFE) -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        startsWith(b, 0xFE, 0xFF) -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        startsWith(b, 0xEF, 0xBB, 0xBF) -> String(b, 3, b.size - 3, Charsets.UTF_8)
        else -> {
            val utf8 = String(b, Charsets.UTF_8)
            // Not valid UTF-8 (replacement characters): fall back to Windows-1252, common for older exports.
            if (utf8.count { it == '�' } > 3) String(b, charset("windows-1252")) else utf8
        }
    }

    /** Minimal .xlsx reader: the first worksheet's cell values, using shared strings. No styles or formulas needed. */
    internal object Xlsx {
        fun read(bytes: ByteArray): StatementTable {
            val files = HashMap<String, ByteArray>()
            var total = 0L
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.trimStart('/')
                    if (name == "xl/workbook.xml" || name == "xl/_rels/workbook.xml.rels" || name == "xl/sharedStrings.xml" ||
                        (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
                    ) {
                        val data = zip.readBytes()
                        total += data.size
                        if (total > MAX_UNZIPPED) throw StatementFileException("This spreadsheet is too large.")
                        files[name] = data
                    }
                }
            }
            if (files.keys.none { it.startsWith("xl/worksheets/") }) throw StatementFileException("This file isn't an Excel spreadsheet.")
            val strings = files["xl/sharedStrings.xml"]?.let(::sharedStrings) ?: emptyList()
            val sheet = firstSheet(files) ?: throw StatementFileException("No worksheet found in this spreadsheet.")
            return StatementTable(cells(sheet, strings))
        }

        private fun parser(data: ByteArray): XmlPullParser = XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(ByteArrayInputStream(data), null)
        }

        private fun XmlPullParser.local(): String = name.substringAfter(':')

        private fun attr(p: XmlPullParser, name: String): String? =
            (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).substringAfter(':') == name }?.let { p.getAttributeValue(it) }

        /** The workbook's first sheet (by order in workbook.xml), falling back to the lowest-numbered sheet file. */
        private fun firstSheet(files: Map<String, ByteArray>): ByteArray? {
            val rid = files["xl/workbook.xml"]?.let { wb ->
                val p = parser(wb)
                var id: String? = null
                while (p.next() != XmlPullParser.END_DOCUMENT && id == null) {
                    if (p.eventType == XmlPullParser.START_TAG && p.local() == "sheet") id = attr(p, "id")
                }
                id
            }
            val target = if (rid != null) files["xl/_rels/workbook.xml.rels"]?.let { rels ->
                val p = parser(rels)
                var t: String? = null
                while (p.next() != XmlPullParser.END_DOCUMENT && t == null) {
                    if (p.eventType == XmlPullParser.START_TAG && p.local() == "Relationship" && attr(p, "Id") == rid) t = attr(p, "Target")
                }
                t
            } else null
            val path = target?.let { if (it.startsWith("/")) it.trimStart('/') else "xl/" + it.removePrefix("./") }
            return path?.let { files[it] }
                ?: files.keys.filter { it.startsWith("xl/worksheets/") }.minByOrNull { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: Int.MAX_VALUE }?.let { files[it] }
        }

        private fun sharedStrings(data: ByteArray): List<String> {
            val out = mutableListOf<String>()
            val p = parser(data)
            val current = StringBuilder()
            var inSi = false; var inT = false; var inPhonetic = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.local()) {
                        "si" -> { inSi = true; current.clear() }
                        "t" -> inT = true
                        "rPh" -> inPhonetic = true
                    }
                    XmlPullParser.TEXT -> if (inSi && inT && !inPhonetic) current.append(p.text)
                    XmlPullParser.END_TAG -> when (p.local()) {
                        "si" -> { out += current.toString(); inSi = false }
                        "t" -> inT = false
                        "rPh" -> inPhonetic = false
                    }
                }
            }
            return out
        }

        private fun columnIndex(ref: String?): Int? {
            val letters = ref?.takeWhile { it.isLetter() }?.uppercase() ?: return null
            if (letters.isEmpty()) return null
            return letters.fold(0) { acc, c -> acc * 26 + (c - 'A' + 1) } - 1
        }

        private fun cells(sheet: ByteArray, strings: List<String>): List<List<String>> {
            val rows = mutableListOf<List<String>>()
            val p = parser(sheet)
            var row: MutableMap<Int, String>? = null
            var col = 0; var type: String? = null
            var inValue = false; var inInline = false
            val value = StringBuilder()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.local()) {
                        "row" -> { row = HashMap(); col = 0 }
                        "c" -> { col = columnIndex(attr(p, "r")) ?: col; type = attr(p, "t"); value.clear() }
                        "v" -> inValue = true
                        "is" -> inInline = true
                        "t" -> if (inInline) inValue = true
                    }
                    XmlPullParser.TEXT -> if (inValue) value.append(p.text)
                    XmlPullParser.END_TAG -> when (p.local()) {
                        "v", "t" -> inValue = false
                        "is" -> inInline = false
                        "c" -> {
                            val raw = value.toString()
                            val text = when (type) {
                                "s" -> raw.trim().toIntOrNull()?.let { strings.getOrNull(it) }.orEmpty()
                                "b" -> if (raw == "1") "TRUE" else "FALSE"
                                else -> raw
                            }
                            row?.put(col, text.trim())
                            col++
                        }
                        "row" -> {
                            row?.let { r -> rows += if (r.isEmpty()) emptyList() else List(r.keys.max() + 1) { r[it].orEmpty() } }
                            row = null
                        }
                    }
                }
            }
            return rows
        }
    }
}

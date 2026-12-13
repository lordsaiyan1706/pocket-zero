package com.pocketzero.domain.statements

/** Reads delimited text (CSV, tab-separated, semicolon or pipe) into a table, detecting the delimiter. */
object DelimitedText {
    private val candidates = listOf(',', '\t', ';', '|')

    fun read(text: String): StatementTable {
        val clean = text.trimStart('\uFEFF')
        val sample = clean.lineSequence().take(300).joinToString("\n")
        val delimiter = candidates.maxByOrNull { score(records(sample, it)) } ?: ','
        return StatementTable(records(clean, delimiter).map { row -> row.map { it.trim() } })
    }

    /** How table-like the text is with this delimiter: rows sharing the most common width of 3+ columns. */
    private fun score(rows: List<List<String>>): Int {
        val widths = rows.map { it.size }.filter { it >= 3 }
        if (widths.isEmpty()) return 0
        val common = widths.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return 0
        return common.value * 10 + common.key
    }

    /** RFC 4180 style: quoted fields may contain the delimiter, doubled quotes and newlines. */
    fun records(text: String, delimiter: Char = ','): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                } else field.append(c)
            } else when (c) {
                '"' -> if (field.isBlank()) { field.clear(); quoted = true } else field.append(c)
                delimiter -> { row.add(field.toString()); field.clear() }
                '\r' -> Unit
                '\n' -> { row.add(field.toString()); field.clear(); out.add(row); row = mutableListOf() }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); out.add(row) }
        return out
    }
}

/**
 * Reads the rows of HTML tables. Several banks' "Excel" downloads are really an HTML page with a .xls name.
 */
object HtmlTable {
    fun looksLikeHtml(text: String): Boolean = Regex("(?is)<table[\\s>]").containsMatchIn(text.take(200_000))

    fun read(html: String): StatementTable {
        val rows = Regex("(?is)<tr[^>]*>(.*?)(?=<tr[\\s>]|</tr>|</table>)").findAll(html).map { tr ->
            Regex("(?is)<t[dh]([^>]*)>(.*?)(?=<t[dh][\\s>]|</t[dh]>|$)").findAll(tr.groupValues[1]).flatMap { td ->
                val span = Regex("(?i)colspan\\s*=\\s*\"?(\\d+)").find(td.groupValues[1])?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 20) ?: 1
                val value = text(td.groupValues[2])
                listOf(value) + List(span - 1) { "" }
            }.toList()
        }.filter { it.isNotEmpty() }.toList()
        return StatementTable(rows)
    }

    private fun text(cell: String): String {
        val noTags = cell.replace(Regex("(?i)<br\\s*/?>"), " ").replace(Regex("<[^>]+>"), "")
        return decode(noTags).replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()
    }

    private fun decode(s: String): String = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> when (e.lowercase()) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "; "rsquo", "lsquo" -> "'"
                else -> m.value
            }
        }
    }
}

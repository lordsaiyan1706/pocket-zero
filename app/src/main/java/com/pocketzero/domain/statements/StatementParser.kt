package com.pocketzero.domain.statements

import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.PaymentMethod
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** A statement as a grid of cell texts, as read from CSV, Excel or an HTML table. */
data class StatementTable(val rows: List<List<String>>) {
    fun cell(row: Int, col: Int?): String = if (col == null) "" else rows.getOrNull(row)?.getOrNull(col)?.trim().orEmpty()
    val columnCount: Int get() = rows.maxOfOrNull { it.size } ?: 0
}

/**
 * Which column holds what. Either [debit] and [credit] (money out / money in) or a single signed [amount]
 * (optionally with a [drCr] indicator column) is needed.
 */
data class ColumnMap(
    val headerRow: Int,
    val date: Int,
    val description: Int?,
    val debit: Int? = null,
    val credit: Int? = null,
    val amount: Int? = null,
    val drCr: Int? = null,
    val reference: Int? = null,
) {
    val usable: Boolean get() = (debit != null || credit != null) || amount != null
}

/** One transaction line from a statement. Amounts are positive; [direction] says which way the money went. */
data class StatementRow(
    /** Index of the row in the table (for stable ordering and ids). */
    val index: Int,
    val date: LocalDate,
    val time: LocalTime?,
    val direction: Direction,
    val amountMinor: Long,
    val narration: String,
    val reference: String?,
)

data class ParsedStatement(
    val rows: List<StatementRow>,
    /** Lines after the header that had a date or an amount but not both (opening balance, totals, footers). */
    val skipped: Int,
)

/** Finds the header row and the role of each column by their names, the way most Indian bank exports label them. */
object StatementLayout {
    private fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9/]+"), " ").replace(Regex("\\s+"), " ").trim()
    private fun tokens(s: String) = norm(s).split(' ', '/').filter { it.isNotEmpty() }.toSet()

    private fun isDrCr(h: String): Boolean {
        val t = tokens(h)
        val dr = "dr" in t || "debit" in t
        val cr = "cr" in t || "credit" in t
        return (dr && cr) || norm(h) in setOf("type", "txn type", "transaction type", "d/c", "c/d")
    }
    private fun isBalance(h: String) = "balance" in norm(h) || "bal" in tokens(h)
    private fun isDebit(h: String): Boolean {
        if (isDrCr(h) || isBalance(h)) return false
        val n = norm(h); val t = tokens(h)
        return "withdrawal" in n || "withdrawl" in n || "debit" in t || "dr" in t || "paid out" in n || "money out" in n || n == "out"
    }
    private fun isCredit(h: String): Boolean {
        if (isDrCr(h) || isBalance(h)) return false
        val n = norm(h); val t = tokens(h)
        return "deposit" in n || "credit" in t || "cr" in t || "paid in" in n || "money in" in n || n == "in"
    }
    private fun isAmount(h: String): Boolean {
        if (isDrCr(h) || isBalance(h) || isDebit(h) || isCredit(h)) return false
        val t = tokens(h)
        return "amount" in t || "amt" in t || "amount" in norm(h)
    }
    private fun dateScore(h: String): Int {
        val n = norm(h)
        if ("date" !in n && "dt" !in tokens(h)) return 0
        return when {
            "value" in n -> 1
            listOf("txn", "tran", "transaction", "posting", "post").any { it in n } -> 4
            n == "date" -> 3
            else -> 2
        }
    }
    private fun descriptionScore(h: String): Int {
        val n = norm(h)
        return when {
            listOf("narration", "naration", "description", "particulars", "particular").any { it in n } -> 3
            listOf("remark", "details", "detail", "transaction info").any { it in n } -> 2
            else -> 0
        }
    }
    private fun isReference(h: String): Boolean {
        val n = norm(h); val t = tokens(h)
        return !isDrCr(h) && ("ref" in t || "chq" in t || "cheque" in n || "reference" in n || "utr" in t || "ref no" in n || "refno" in n)
    }

    /** Detects the layout, or null when no row looks like a header with a date and an amount column. */
    fun detect(table: StatementTable, maxScan: Int = 80): ColumnMap? {
        for (r in 0 until minOf(table.rows.size, maxScan)) {
            val map = mapHeader(table, r) ?: continue
            if (map.usable) return map
        }
        return null
    }

    /** Assigns roles to the columns of a given header row. */
    fun mapHeader(table: StatementTable, headerRow: Int): ColumnMap? {
        val headers = table.rows.getOrNull(headerRow) ?: return null
        fun best(score: (String) -> Int): Int? = headers.indices.map { it to score(headers[it]) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        fun first(test: (String) -> Boolean): Int? = headers.indices.firstOrNull { test(headers[it]) }
        val date = best(::dateScore) ?: return null
        val debit = first(::isDebit)
        val credit = first(::isCredit)
        val amount = if (debit == null && credit == null) first(::isAmount) else null
        val map = ColumnMap(
            headerRow = headerRow,
            date = date,
            description = best(::descriptionScore),
            debit = debit,
            credit = credit,
            amount = amount,
            drCr = if (amount != null) first(::isDrCr) else null,
            reference = first(::isReference),
        )
        return map.takeIf { it.usable }
    }
}

/** Turns table rows into [StatementRow]s using a [ColumnMap]. */
object StatementParser {
    fun parse(table: StatementTable, map: ColumnMap): ParsedStatement {
        val dayFirst = StatementValues.dayFirst((map.headerRow + 1 until table.rows.size).map { table.cell(it, map.date) })
        val out = mutableListOf<StatementRow>()
        var skipped = 0
        // True while the previous line was a transaction (or a continuation of one).
        var attached = false
        for (r in map.headerRow + 1 until table.rows.size) {
            val dateText = table.cell(r, map.date)
            val narration = table.cell(r, map.description).replace(Regex("\\s+"), " ")
            val parsedDate = StatementValues.dateTime(dateText, dayFirst)
            val money = amountOf(table, r, map)
            attached = when {
                parsedDate != null && money != null -> {
                    out += StatementRow(
                        index = r, date = parsedDate.first, time = parsedDate.second, direction = money.first, amountMinor = money.second,
                        narration = narration, reference = StatementValues.reference(table.cell(r, map.reference)),
                    )
                    true
                }
                // A wrapped description: the narration continues on the next line with nothing else on it.
                attached && parsedDate == null && money == null && dateText.isEmpty() && narration.isNotEmpty() && onlyNarration(table, r, map) -> {
                    val last = out.removeAt(out.lastIndex)
                    out += last.copy(narration = (last.narration + " " + narration).trim())
                    true
                }
                else -> {
                    if (parsedDate != null || money != null || hasAmountText(table, r, map)) skipped++
                    false
                }
            }
        }
        return ParsedStatement(out, skipped)
    }

    private fun hasAmountText(table: StatementTable, r: Int, map: ColumnMap): Boolean =
        listOf(map.debit, map.credit, map.amount).any { StatementValues.amount(table.cell(r, it))?.let { v -> v != 0L } == true }

    private fun onlyNarration(table: StatementTable, r: Int, map: ColumnMap): Boolean =
        listOf(map.debit, map.credit, map.amount).all { table.cell(r, it).isEmpty() }

    /** Direction and positive amount in minor units, or null when the row has no usable amount. */
    internal fun amountOf(table: StatementTable, r: Int, map: ColumnMap): Pair<Direction, Long>? {
        if (map.debit != null || map.credit != null) {
            val d = StatementValues.amount(table.cell(r, map.debit))?.let { kotlin.math.abs(it) }?.takeIf { it > 0 }
            val c = StatementValues.amount(table.cell(r, map.credit))?.let { kotlin.math.abs(it) }?.takeIf { it > 0 }
            return when {
                d != null && c == null -> Direction.DEBIT to d
                c != null && d == null -> Direction.CREDIT to c
                else -> null // both or neither: not a transaction line
            }
        }
        val raw = table.cell(r, map.amount)
        val signed = StatementValues.amount(raw)?.takeIf { it != 0L } ?: return null
        val indicator = StatementValues.drCr(table.cell(r, map.drCr)) ?: StatementValues.drCr(raw)
        val direction = indicator ?: if (signed < 0) Direction.DEBIT else Direction.CREDIT
        return direction to kotlin.math.abs(signed)
    }
}

/** Reading dates, amounts and references the way bank statements write them. */
object StatementValues {
    private fun fmt(p: String): DateTimeFormatter = DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(p).toFormatter(Locale.ENGLISH)

    private val dayFirstNumeric = listOf("dd/MM/yyyy", "d/M/yyyy", "dd/MM/yy", "d/M/yy", "dd-MM-yyyy", "d-M-yyyy", "dd-MM-yy", "d-M-yy", "dd.MM.yyyy", "d.M.yyyy", "dd.MM.yy").map(::fmt)
    private val monthFirstNumeric = listOf("MM/dd/yyyy", "M/d/yyyy", "MM/dd/yy", "M/d/yy", "MM-dd-yyyy", "M-d-yyyy").map(::fmt)
    private val unambiguous = listOf(
        "yyyy-MM-dd", "yyyy/MM/dd", "yyyy-M-d", "dd-MMM-yyyy", "d-MMM-yyyy", "dd-MMM-yy", "d-MMM-yy", "dd MMM yyyy", "d MMM yyyy",
        "dd MMM yy", "d MMM yy", "dd/MMM/yyyy", "d/MMM/yyyy", "dd/MMM/yy", "MMM dd, yyyy", "MMM d, yyyy", "dd MMMM yyyy", "d MMMM yyyy",
        "dd-MMMM-yyyy", "dd MMM, yyyy", "d MMM, yyyy", "yyyyMMdd",
    ).map(::fmt)

    private val timeSuffix = Regex("""[ T,]+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?\s*([AaPp][Mm])?\s*$""")

    /** False when the dates are written month first (some value has a second number above 12). */
    fun dayFirst(values: List<String>): Boolean {
        val r = Regex("""^\s*(\d{1,2})[/\-.](\d{1,2})[/\-.]\d{2,4}""")
        var monthFirstEvidence = false
        for (v in values) {
            val m = r.find(v) ?: continue
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            if (a > 12) return true
            if (b > 12) monthFirstEvidence = true
        }
        return !monthFirstEvidence
    }

    /** The date and, when present, time of day. Handles Excel serial dates (e.g. 45678 or 45678.5). */
    fun dateTime(text: String, dayFirst: Boolean = true): Pair<LocalDate, LocalTime?>? {
        val s = text.trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        Regex("""^(\d{5})(?:\.(\d+))?$""").find(s)?.let { m ->
            val days = m.groupValues[1].toLong()
            if (days in 20_000..80_000) {
                val date = LocalDate.of(1899, 12, 30).plusDays(days)
                val fraction = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { ("0.$it").toDouble() }
                val time = fraction?.takeIf { it > 0 }?.let { LocalTime.ofSecondOfDay(((it * 86_400).toLong()).coerceIn(0, 86_399)) }
                return date to time
            }
            return null
        }
        var time: LocalTime? = null
        var datePart = s
        timeSuffix.find(s)?.let { m ->
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            val sec = m.groupValues[3].toIntOrNull() ?: 0
            val ampm = m.groupValues[4].lowercase()
            if (ampm == "pm" && h < 12) h += 12
            if (ampm == "am" && h == 12) h = 0
            if (h in 0..23 && min in 0..59 && sec in 0..59) {
                time = LocalTime.of(h, min, sec)
                datePart = s.substring(0, m.range.first).trim().trimEnd(',')
            }
        }
        val formats = unambiguous + if (dayFirst) dayFirstNumeric + monthFirstNumeric else monthFirstNumeric + dayFirstNumeric
        for (f in formats) {
            val d = runCatching { LocalDate.parse(datePart, f) }.getOrNull() ?: continue
            if (d.year in 1990..2100) return d to time
        }
        return null
    }

    /**
     * A signed amount in minor units: "1,23,456.78", "₹ 500", "(1,200.00)", "-250", "1,200.00 Dr", "450 CR".
     * Returns null for blanks and dashes.
     */
    fun amount(text: String): Long? {
        var s = text.trim()
        if (s.isEmpty() || s == "-" || s == "--") return null
        var negative = false
        val ind = Regex("""(?i)\b(dr|cr)\.?$""").find(s) ?: Regex("""(?i)^(dr|cr)\.?\b""").find(s)
        if (ind != null) {
            if (ind.groupValues[1].equals("dr", true)) negative = true
            s = s.removeRange(ind.range).trim()
        }
        if (s.startsWith("(") && s.endsWith(")")) { negative = true; s = s.substring(1, s.length - 1) }
        s = s.replace(Regex("""(?i)inr|rs\.?|₹|,|\s"""), "")
        if (s.endsWith("-")) { negative = true; s = s.dropLast(1) }
        if (s.startsWith("-")) { negative = !negative; s = s.drop(1) } else if (s.startsWith("+")) s = s.drop(1)
        if (s.isEmpty() || !Regex("""^\d*\.?\d+(?:[eE][+-]?\d+)?$""").matches(s)) return null
        val value = runCatching { BigDecimal(s).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact() }.getOrNull() ?: return null
        return if (negative) -value else value
    }

    fun drCr(text: String): Direction? {
        val t = text.trim().lowercase(Locale.ROOT)
        return when {
            t.isEmpty() -> null
            Regex("""(^|\b)(dr|debit|d|withdrawal)\.?$""").containsMatchIn(t) -> Direction.DEBIT
            Regex("""(^|\b)(cr|credit|c|deposit)\.?$""").containsMatchIn(t) -> Direction.CREDIT
            else -> null
        }
    }

    /** A reference from the reference column, ignoring placeholders like "0000000000000000". */
    fun reference(text: String): String? {
        val t = text.trim().trimStart('\'')
        if (t.isEmpty() || t.all { it == '0' || it == '-' || it == ' ' }) return null
        return t.take(40)
    }
}

/** What can be read from a bank's narration: counterparty, UPI ID, reference and payment method. */
data class NarrationDetails(val merchant: String?, val vpa: String?, val reference: String?, val method: PaymentMethod)

object Narration {
    // No hyphen in the name part: HDFC joins narration fields with hyphens ("UPI-SWIGGY-swiggy8@icici-...").
    private val vpa = Regex("""[A-Za-z0-9._]{2,}@[A-Za-z][A-Za-z0-9.]{1,}""")
    private val rrn = Regex("""(?<!\d)\d{12}(?!\d)""")
    private val ifsc = Regex("""^[A-Z]{4}0[A-Z0-9]{6}$""")
    private val masked = Regex("""[Xx*]{2,}\d+|\d+[Xx*]{2,}\d*""")
    private val bankCodes = setOf(
        "YESB", "ICIC", "HDFC", "SBIN", "UTIB", "PYTM", "AIRP", "KKBK", "BARB", "PUNB", "CNRB", "IDIB", "UBIN", "IOBA", "FDRL",
        "KARB", "INDB", "IDFB", "AUBL", "CIUB", "ESFB", "JAKA", "MAHB", "UCBA", "RATN", "SCBL", "CITI", "HSBC", "DBSS", "BKID",
    )
    private val stopWords = setOf(
        "upi", "dr", "cr", "p2a", "p2m", "neft", "imps", "rtgs", "pos", "ecom", "ach", "nach", "ecs", "to", "by", "transfer", "trf",
        "payment", "pay", "paid", "collect", "request", "mb", "ib", "inb", "ft", "mob", "mobile", "banking", "net", "netbanking",
        "from", "phone", "sent", "using", "via", "txn", "ref", "no", "and", "the", "of", "for", "bil", "billpay", "onl", "online",
        "vps", "vin", "atw", "nwd", "eaw", "ats", "ops", "inft", "self", "ntc", "pci", "na", "nil",
    )

    fun details(narration: String): NarrationDetails {
        val text = narration.trim()
        val upper = text.uppercase(Locale.ROOT)
        val method = when {
            Regex("""\bUPI\b""").containsMatchIn(upper) -> PaymentMethod.UPI
            Regex("""\b(ATM|ATW|NWD|EAW|CASH WDL|CASH WITHDRAWAL)\b""").containsMatchIn(upper) -> PaymentMethod.ATM
            Regex("""\b(NEFT|IMPS|RTGS|INFT|FT)\b""").containsMatchIn(upper) -> PaymentMethod.BANK_TRANSFER
            Regex("""\b(POS|ECOM|VPS|VIN|PCI|CARD)\b""").containsMatchIn(upper) -> PaymentMethod.DEBIT_CARD
            Regex("""\b(NACH|ACH|ECS|SI)\b""").containsMatchIn(upper) -> PaymentMethod.OTHER
            else -> PaymentMethod.UNKNOWN
        }
        val foundVpa = vpa.find(text)?.value?.lowercase(Locale.ROOT)
        val reference = rrn.find(text)?.value
        val merchant = if (method == PaymentMethod.ATM) null else counterparty(text)
        return NarrationDetails(merchant, foundVpa, reference, method)
    }

    /** The first segment that reads like a name: not a code, number, UPI ID, IFSC, masked card or channel word. */
    internal fun counterparty(text: String): String? {
        // Card spends: "POS 416021XXXXXX1234 AMAZON SELLER SERVICES" -> the words after the card number.
        Regex("""(?i)^(?:POS|ECOM|VPS|VIN|PCI)\s*(?:[/\-]\s*)?\S*\d\S*\s+(.+)$""").find(text)?.let { m ->
            return pretty(m.groupValues[1].split(Regex("""[/|]""")).first())
        }
        val segments = text.split(Regex("""[/|\\:]+|(?<=\S)-(?=\S)|\s-\s|\s{2,}""")).map { it.trim() }
        for (seg in segments) {
            if (seg.length < 3) continue
            if ('@' in seg) continue
            if (ifsc.matches(seg.uppercase())) continue
            if (masked.containsMatchIn(seg)) continue
            if (seg.count { it.isDigit() } >= 4) continue
            if (seg.uppercase() in bankCodes) continue
            val words = seg.lowercase(Locale.ROOT).split(Regex("""[^a-z0-9]+""")).filter { it.isNotEmpty() }
            if (words.isEmpty() || words.all { it in stopWords || it.all(Char::isDigit) }) continue
            if (words.none { w -> w.any(Char::isLetter) && w !in stopWords }) continue
            return pretty(seg)
        }
        return null
    }

    /** "SWIGGY LTD" -> "Swiggy Ltd"; mixed-case names are kept as written. Max 40 characters. */
    private fun pretty(s: String): String? {
        val t = s.trim().trim('-', '.', ',').replace(Regex("\\s+"), " ").take(40).trim()
        if (t.length < 2) return null
        if (t.any(Char::isLowerCase)) return t
        return t.split(' ').joinToString(" ") { w -> w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }
}

package com.pocketzero.domain.parsers

import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.PaymentMethod
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Reference / UTR / transaction id extraction. */
object ReferenceExtractor {
    private val patterns = listOf(
        Regex("UPI\\s*(?:Ref(?:erence)?|txn|transaction)?\\.?\\s*(?:No\\.?|ID|number|#)?\\s*[:#-]?\\s*(\\d{12})\\b", RegexOption.IGNORE_CASE),
        Regex("\\bUPI/(?:P2[AM]|CR|DR|MOB)?/?(\\d{12})\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:UTR|RRN)\\s*(?:No\\.?|number)?\\s*[:#-]?\\s*([A-Z0-9]{10,22})\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:Ref(?:erence)?|Txn|Trxn|Transaction|Trans|Order)\\.?\\s*(?:No\\.?|ID|Id|number|#)\\s*[:#.-]?\\s*([A-Z0-9-]{6,30})\\b", RegexOption.IGNORE_CASE),
        Regex("\\bRef(?:no)?\\s*[:#.-]?\\s*([A-Z0-9]{8,30})\\b", RegexOption.IGNORE_CASE),
    )

    fun extract(text: String): String? {
        for (p in patterns) {
            val match = p.find(text) ?: continue
            val normalized = normalize(match.groupValues[1])
            if (normalized.length >= 6 && normalized.any { it.isDigit() }) return normalized
        }
        return null
    }

    fun normalize(ref: String): String = ref.uppercase().filter { it.isLetterOrDigit() }
}

/** Masked account / card hint, normalised to the last 4 digits. */
object AccountExtractor {
    private val patterns = listOf(
        Regex("(?:a/?c|acct|account|card)(?:\\s*(?:no\\.?|number))?\\s*(?:ending(?:\\s*(?:with|in))?)?\\s*[:-]?\\s*(?:[xX*•.]+)\\s*(\\d{3,6})\\b", RegexOption.IGNORE_CASE),
        Regex("(?:card|a/?c|account)\\s+ending(?:\\s*(?:with|in))?\\s*[:-]?\\s*(\\d{3,6})\\b", RegexOption.IGNORE_CASE),
        Regex("(?<![A-Za-z0-9])[xX*•]{2,}(\\d{3,6})\\b"),
    )

    fun extract(text: String): String? {
        for (p in patterns) {
            val match = p.find(text) ?: continue
            val digits = match.groupValues[1]
            return digits.takeLast(4)
        }
        return null
    }
}

object VpaExtractor {
    private val vpa = Regex("\\b([a-zA-Z0-9][a-zA-Z0-9._-]{1,63}@[a-zA-Z][a-zA-Z0-9]{1,30})\\b")

    fun extract(text: String): String? =
        vpa.findAll(text).map { it.groupValues[1] }.firstOrNull { !it.contains("..") && '.' !in it.substringAfter('@') }?.lowercase()
}

object PaymentMethodDetector {
    fun detect(text: String): PaymentMethod {
        val t = text.lowercase()
        return when {
            Regex("\\bcredit card\\b|\\bcc\\s*(?:x|ending)").containsMatchIn(t) -> PaymentMethod.CREDIT_CARD
            Regex("\\bdebit card\\b").containsMatchIn(t) -> PaymentMethod.DEBIT_CARD
            Regex("\\b(?:atm|cash withdrawal|cash wdl)\\b").containsMatchIn(t) -> PaymentMethod.ATM
            Regex("\\bupi\\b|\\bvpa\\b|@(?:ok|ybl|ibl|axl|paytm|upi|apl|yapl|icici|hdfcbank|sbi|axisbank)").containsMatchIn(t) -> PaymentMethod.UPI
            Regex("\\b(?:neft|imps|rtgs)\\b").containsMatchIn(t) -> PaymentMethod.BANK_TRANSFER
            Regex("\\bnet ?banking\\b").containsMatchIn(t) -> PaymentMethod.NET_BANKING
            Regex("\\bwallet\\b").containsMatchIn(t) -> PaymentMethod.WALLET
            Regex("\\bcard\\b").containsMatchIn(t) -> PaymentMethod.CARD
            else -> PaymentMethod.UNKNOWN
        }
    }
}

/**
 * Money direction. Explicit phrases ("paid you", "received from") win; otherwise the earliest strong keyword
 * decides, which handles bank formats like "Acct XX12 debited for Rs 450; STARBUCKS credited".
 */
object DirectionDetector {
    private val explicitCredit = Regex(
        "\\b(?:paid you|sent you|you(?:'ve| have)? received|received (?:rs|inr|₹|from|a payment|money|payment)|credited (?:to|in|into) your|has been credited|is credited|refund(?:ed)?|reversed|reversal|cashback of|deposited|(?:has been|was|is) (?:successfully )?disbursed)",
        RegexOption.IGNORE_CASE,
    )
    private val explicitDebit = Regex(
        "\\b(?:you(?:'ve| have)? paid|you(?:'ve| have)? sent|paid (?:rs|inr|₹|to)|payment (?:of .{0,60}?)?(?:was |is |has been )?successful|has been debited|is debited|debited (?:from|by|for|with)|spent (?:on|at|using|rs|inr|₹)|withdrawn|money sent|sent (?:rs|inr|₹)|transferred to|purchase (?:of|at|on)|txn of)",
        RegexOption.IGNORE_CASE,
    )
    private val debitWords = Regex("\\b(debited|debit|spent|paid|sent|withdrawn|withdrawal|purchase|purchased|charged|deducted|dr)\\b", RegexOption.IGNORE_CASE)
    private val creditWords = Regex("\\b(credited|credit|received|deposited|refund|refunded|reversed|added|cr)\\b", RegexOption.IGNORE_CASE)

    fun detect(text: String): Direction {
        val credit = explicitCredit.find(text)
        val debit = explicitDebit.find(text)
        if (credit != null || debit != null) {
            return when {
                credit == null -> Direction.DEBIT
                debit == null -> Direction.CREDIT
                credit.range.first <= debit.range.first -> Direction.CREDIT
                else -> Direction.DEBIT
            }
        }
        val d = debitWords.find(text)
        val c = creditWords.findAll(text).firstOrNull { !it.value.equals("credit", true) || !isCardWord(text, it.range.last) }
        return when {
            d == null && c == null -> Direction.NONE
            c == null -> Direction.DEBIT
            d == null -> Direction.CREDIT
            d.range.first <= c.range.first -> Direction.DEBIT
            else -> Direction.CREDIT
        }
    }

    /** "credit card" is a product name, not a direction. */
    private fun isCardWord(text: String, endIndex: Int): Boolean =
        text.substring(endIndex + 1).trimStart().lowercase().startsWith("card")
}

/**
 * Extracts merchant / counterparty names. Only returns text that literally appears in the notification.
 */
object MerchantExtractor {
    private const val NAME = "([A-Za-z0-9@&][A-Za-z0-9 &@._'*/-]{1,60}?)"
    private const val END =
        "(?=\\s+(?:via|on|using|from|ref|refno|upi|for|with|avl|avbl|info|thru|through|has|is|was|in your|to your|at|ending|a/c|ac|txn|transaction|vpa|-)\\b|\\s*[,!(;:]|\\.\\s|\\.?\\s*\\u2022|\\.?\\s*$|\\s+\\d{1,2}[-/])"

    private val debitPatterns = listOf(
        Regex(";\\s*$NAME\\s+credited\\b", RegexOption.IGNORE_CASE),
        Regex("\\bUPI/P2[AM]/\\d+/([^/\\n]{2,40}?)(?:/|\\s|$)", RegexOption.IGNORE_CASE),
        Regex("\\b(?:paid|sent|transferred|trf|debited|payment)\\b[^.]{0,40}?\\bto\\s+(?:vpa\\s+|m/s\\.?\\s+)?$NAME$END", RegexOption.IGNORE_CASE),
        Regex("\\bto\\s+(?:vpa\\s+|m/s\\.?\\s+)?$NAME$END", RegexOption.IGNORE_CASE),
        Regex("\\b(?:at|@)\\s+(?!your\\b)$NAME$END", RegexOption.IGNORE_CASE),
        Regex("\\btowards\\s+$NAME$END", RegexOption.IGNORE_CASE),
    )
    private val creditPatterns = listOf(
        Regex("^\\s*$NAME\\s+(?:has\\s+)?(?:paid|sent) you\\b", RegexOption.IGNORE_CASE),
        Regex("\\bUPI/(?:P2[AM]|CR)/\\d+/([^/\\n]{2,40}?)(?:/|\\s|$)", RegexOption.IGNORE_CASE),
        Regex("\\bfrom\\s+(?:vpa\\s+|m/s\\.?\\s+)?$NAME$END", RegexOption.IGNORE_CASE),
        Regex("\\bby\\s+(?!neft|imps|rtgs|upi|cash|transfer)$NAME$END", RegexOption.IGNORE_CASE),
    )

    private val rejectWords = Regex(
        "^(?:your|you|your account|your a/c|a/c|ac|account|acct|bank|bank account|card|the|a|an|self|beneficiary|upi|neft|imps|rtgs|rs|inr|wallet|balance|xx\\w*|\\*+\\w*|on|in|at|to|from|by)$",
        RegexOption.IGNORE_CASE,
    )

    fun extract(text: String, direction: Direction): String? {
        val patterns = when (direction) {
            Direction.CREDIT -> creditPatterns
            Direction.DEBIT -> debitPatterns
            Direction.NONE -> debitPatterns + creditPatterns
        }
        for (p in patterns) {
            for (m in p.findAll(text)) {
                val cleaned = clean(m.groupValues[1]) ?: continue
                return cleaned
            }
        }
        return null
    }

    fun clean(raw: String): String? {
        var s = raw.trim().trim('.', ',', '-', ':', ';', '\'', '"', '*').trim()
        s = s.replace(Regex("^(?:vpa|m/s\\.?|mr\\.?|ms\\.?|mrs\\.?)\\s+", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+(?:a/c|ac|account|acct)\\s*[xX*]*\\d*$", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.length < 2 || s.length > 48) return null
        if (rejectWords.matches(s)) return null
        if (Regex("^(?:your|you|my|our)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)) return null
        if (s.count { it.isLetter() } < 2) return null
        if (Regex("^[xX*]+\\d+$").matches(s)) return null
        if (AmountExtractor.findAll(s).isNotEmpty()) return null
        return s
    }

    /** "STARBUCKS COFFEE" -> "Starbucks Coffee"; VPAs and mixed case are left alone. */
    fun prettify(name: String): String {
        if (name.contains('@')) return name.lowercase()
        val letters = name.filter { it.isLetter() }
        val allCaps = letters.isNotEmpty() && letters.all { it.isUpperCase() }
        val allLower = letters.isNotEmpty() && letters.all { it.isLowerCase() }
        if (!allCaps && !allLower) return name
        return name.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }
    }
}

/** Date / time parsing. Dates are only accepted when they are plausible relative to when the notification arrived. */
object DateTimeExtractor {
    data class Result(val epochMillis: Long, val hasTime: Boolean)

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val numeric = Regex("(?<!\\d)(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})(?!\\d)")
    private val iso = Regex("(?<!\\d)(\\d{4})-(\\d{2})-(\\d{2})(?!\\d)")
    private val textual = Regex("(?<!\\d)(\\d{1,2})(?:st|nd|rd|th)?[-\\s]?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[-\\s,']*(\\d{4}|\\d{2})?(?!\\d)", RegexOption.IGNORE_CASE)
    private val time = Regex("(?<![\\d.])([01]?\\d|2[0-3])[:.]([0-5]\\d)(?::([0-5]\\d))?\\s*(am|pm|AM|PM|hrs|IST)?(?![\\d])")

    fun extract(text: String, postedAt: Long, zone: ZoneId): Result? {
        val posted = Instant.ofEpochMilli(postedAt).atZone(zone)
        val date = parseDate(text, posted.toLocalDate()) ?: return null
        val earliest = posted.toLocalDate().minusDays(45)
        val latest = posted.toLocalDate().plusDays(1)
        if (date.isBefore(earliest) || date.isAfter(latest)) return null
        val t = parseTime(text)
        return if (t != null) {
            val dt = LocalDateTime.of(date, t)
            val millis = dt.atZone(zone).toInstant().toEpochMilli()
            // A parsed time in the future (beyond small clock skew) is not trusted.
            if (millis > postedAt + 10 * 60_000) Result(LocalDateTime.of(date, LocalTime.NOON).atZone(zone).toInstant().toEpochMilli(), false)
            else Result(millis, true)
        } else {
            Result(LocalDateTime.of(date, LocalTime.NOON).atZone(zone).toInstant().toEpochMilli(), false)
        }
    }

    private fun year(raw: String?, fallback: Int): Int = when {
        raw.isNullOrEmpty() -> fallback
        raw.length == 2 -> 2000 + raw.toInt()
        else -> raw.toInt()
    }

    internal fun parseDate(text: String, reference: LocalDate): LocalDate? {
        iso.find(text)?.let { m ->
            runCatching { return LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        }
        textual.find(text)?.let { m ->
            val month = months.indexOf(m.groupValues[2].lowercase().take(3)) + 1
            val day = m.groupValues[1].toInt()
            val yearRaw = m.groupValues[3].ifEmpty { null }
            runCatching {
                var d = LocalDate.of(year(yearRaw, reference.year), month, day)
                if (yearRaw == null && d.isAfter(reference.plusDays(1))) d = d.minusYears(1)
                return d
            }
        }
        numeric.find(text)?.let { m ->
            // Indian formats are day-first.
            runCatching {
                return LocalDate.of(year(m.groupValues[3], reference.year), m.groupValues[2].toInt(), m.groupValues[1].toInt())
            }
        }
        return null
    }

    internal fun parseTime(text: String): LocalTime? {
        val m = time.find(text) ?: return null
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toInt()
        val second = m.groupValues[3].ifEmpty { "0" }.toInt()
        when (m.groupValues[4].lowercase()) {
            "pm" -> if (hour < 12) hour += 12
            "am" -> if (hour == 12) hour = 0
        }
        return runCatching { LocalTime.of(hour, minute, second) }.getOrNull()
    }

    fun sameDay(a: Long, b: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(a).atZone(zone).toLocalDate() == Instant.ofEpochMilli(b).atZone(zone).toLocalDate()

    fun daysBetween(a: Long, b: Long): Long = ChronoUnit.DAYS.between(Instant.ofEpochMilli(a), Instant.ofEpochMilli(b))
}

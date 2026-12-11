package com.pocketzero.domain.parsers

import com.pocketzero.domain.models.Money

data class ExtractedAmount(
    val amountMinor: Long,
    val currency: String,
    val start: Int,
    val end: Int,
)

data class AmountResult(
    val primary: ExtractedAmount,
    val ambiguous: Boolean,
)

/**
 * Finds monetary amounts in text: "Rs.450", "Rs 1,20,000.50", "INR12,000", "₹ 99", "450.00 INR", "USD 12.99".
 * Balances, limits, dues and promotional cashback amounts are skipped so that "Avl Bal Rs 5,000" is never
 * taken as the transaction amount.
 */
object AmountExtractor {
    private const val NUMBER = "(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)"
    private const val PREFIX_CURRENCY = "(₹|(?<![A-Za-z])(?:rs|inr|usd|eur|gbp|aed|sgd)\\.?|\\$|€|£)"
    private const val SUFFIX_CURRENCY = "(?<![A-Za-z])(rs|inr|rupees|usd|eur|gbp|aed|sgd)(?![A-Za-z])"

    private val prefixRegex = Regex("$PREFIX_CURRENCY\\s*$NUMBER", RegexOption.IGNORE_CASE)
    private val suffixRegex = Regex("(?<![\\d.,])$NUMBER\\s*$SUFFIX_CURRENCY", RegexOption.IGNORE_CASE)

    /** Bank formats that omit the currency symbol, e.g. SBI "debited by 1200.0". Assumed to be the local currency. */
    private val contextualRegex = Regex("\\b(?:debited|credited|deducted)\\s+(?:by|with|for)\\s+$NUMBER(?![\\d,])", RegexOption.IGNORE_CASE)

    private val nonTransactionalContext = Regex(
        "(?:avl|avbl|available|bal|balance|limit|outstanding|due|min(?:imum)?|cashback (?:up ?to|of up to)|up ?to|worth|reward|offer|emi of)\\W*(?:is|of|:|-)?\\W*$",
        RegexOption.IGNORE_CASE,
    )

    fun currencyCode(token: String): String = when (token.lowercase().trimEnd('.')) {
        "₹", "rs", "inr", "rupees" -> "INR"
        "$", "usd" -> "USD"
        "€", "eur" -> "EUR"
        "£", "gbp" -> "GBP"
        "aed" -> "AED"
        "sgd" -> "SGD"
        else -> "INR"
    }

    fun findAll(text: String): List<ExtractedAmount> {
        val results = mutableListOf<ExtractedAmount>()
        prefixRegex.findAll(text).forEach { m ->
            val minor = Money.toMinor(m.groupValues[2]) ?: return@forEach
            results += ExtractedAmount(minor, currencyCode(m.groupValues[1]), m.range.first, m.range.last + 1)
        }
        suffixRegex.findAll(text).forEach { m ->
            if (results.any { it.start <= m.range.first && m.range.first < it.end }) return@forEach
            val minor = Money.toMinor(m.groupValues[1]) ?: return@forEach
            results += ExtractedAmount(minor, currencyCode(m.groupValues[2]), m.range.first, m.range.last + 1)
        }
        if (results.isEmpty()) {
            contextualRegex.findAll(text).forEach { m ->
                val minor = Money.toMinor(m.groupValues[1]) ?: return@forEach
                val start = m.groups[1]!!.range.first
                results += ExtractedAmount(minor, "INR", start, m.range.last + 1)
            }
        }
        return results.sortedBy { it.start }.filter { it.amountMinor > 0 }
    }

    private fun isNonTransactional(text: String, amount: ExtractedAmount): Boolean {
        val windowStart = (amount.start - 24).coerceAtLeast(0)
        val window = text.substring(windowStart, amount.start)
        return nonTransactionalContext.containsMatchIn(window)
    }

    /** Returns the most likely transaction amount, or null if the text has none. */
    fun extract(text: String): AmountResult? {
        val all = findAll(text)
        if (all.isEmpty()) return null
        val transactional = all.filterNot { isNonTransactional(text, it) }
        if (transactional.isEmpty()) {
            // Every amount looked like a balance/limit. Do not guess.
            return null
        }
        val distinct = transactional.map { it.amountMinor to it.currency }.distinct()
        return AmountResult(primary = transactional.first(), ambiguous = distinct.size > 1)
    }
}

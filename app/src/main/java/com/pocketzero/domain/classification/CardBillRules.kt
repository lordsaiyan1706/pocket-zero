package com.pocketzero.domain.classification

import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import java.util.Locale

/**
 * The user's card bill payee rules: text that identifies a payment as a credit card bill (part of the payee name,
 * UPI ID or bank description, e.g. "AU SMALL FINANCE" or "nkcc@hdfcbank"). Matching ignores case, spaces and
 * punctuation other than "@" and ".", so "AU Small Finance Ban" matches "UPI-AU SMALL FINANCE BAN-…".
 */
object CardBillRules {
    /** Rules shorter than this would match far too much. */
    const val MIN_LENGTH = 3

    fun normalize(s: String): String = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it == '@' || it == '.' }

    /** A cleaned-up rule, or null when it's too short to be safe. */
    fun clean(rule: String): String? = rule.trim().replace(Regex("\\s+"), " ").takeIf { normalize(it).length >= MIN_LENGTH }

    fun matches(rule: String, vararg fields: String?): Boolean {
        val r = normalize(rule)
        if (r.length < MIN_LENGTH) return false
        return fields.any { f -> f != null && normalize(f).contains(r) }
    }

    /** Whether any rule matches this payment's merchant, UPI ID or original text. */
    fun matchesAny(rules: Collection<String>, merchant: String?, vpa: String?, text: String?): Boolean =
        rules.any { matches(it, merchant, vpa, text) }

    /** An outgoing payment that a rule would turn into a card bill. */
    fun applies(rule: String, t: Transaction): Boolean =
        t.type == TransactionType.EXPENSE && matches(rule, t.merchant, t.merchantKey, t.originalText)
}

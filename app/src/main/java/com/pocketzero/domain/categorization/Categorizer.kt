package com.pocketzero.domain.categorization

import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.TransactionType

/**
 * Offline categorisation. Priority:
 * 1. User-defined rules (learned from corrections): the payee's UPI ID first, then the merchant.
 * 2. Type-driven categories (income, transfers, cash).
 * 3. Non-user merchant rules stored in the database.
 * 4. Built-in merchant map.
 * 5. Keywords in merchant/notification text.
 * 6. Others.
 */
class Categorizer {
    companion object {
        const val VPA_PREFIX = "vpa:"

        /** Rule pattern for a payee's UPI ID, so a correction follows that payee whatever name the bank prints. */
        fun vpaPattern(vpa: String) = VPA_PREFIX + vpa.trim().lowercase()
    }

    fun categorize(
        type: TransactionType,
        merchantKey: String?,
        text: String?,
        rules: List<MerchantRule>,
        vpa: String? = null,
    ): String {
        if (vpa != null) {
            // A rule that only names the payee may carry Income or Transfers; those stay type-driven.
            rules.firstOrNull { it.userDefined && it.merchantPattern == vpaPattern(vpa) }
                ?.categoryId?.takeUnless { it == CategoryIds.INCOME || it == CategoryIds.TRANSFERS }
                ?.let { return it }
        }
        if (merchantKey != null) {
            matchRule(merchantKey, rules.filter { it.userDefined })?.let { return it }
        }
        when (type) {
            TransactionType.INCOME -> return CategoryIds.INCOME
            TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT -> return CategoryIds.TRANSFERS
            TransactionType.CASH_WITHDRAWAL -> return CategoryIds.CASH
            else -> Unit
        }
        if (merchantKey != null) {
            matchRule(merchantKey, rules.filter { !it.userDefined })?.let { return it }
            builtIn(merchantKey)?.let { return it }
            keyword(merchantKey)?.let { return it }
        }
        text?.lowercase()?.let { keyword(it) }?.let { return it }
        return CategoryIds.OTHERS
    }

    /** Suggestion for manual entry as the user types. */
    fun suggest(merchant: String, rules: List<MerchantRule>): String? {
        val key = MerchantNormalizer.key(merchant) ?: return null
        return matchRule(key, rules.filter { it.userDefined })
            ?: matchRule(key, rules.filter { !it.userDefined })
            ?: builtIn(key)
            ?: keyword(key)
    }

    private fun matchRule(key: String, rules: List<MerchantRule>): String? {
        @Suppress("NAME_SHADOWING") val rules = rules.filterNot { it.merchantPattern.startsWith(VPA_PREFIX) }
        rules.firstOrNull { it.merchantPattern == key }?.let { return it.categoryId }
        return rules
            .filter { it.merchantPattern.length >= 3 && containsWord(key, it.merchantPattern) }
            .maxByOrNull { it.merchantPattern.length }
            ?.categoryId
    }

    private fun builtIn(key: String): String? {
        BuiltInMerchantMap.merchants[key]?.let { return it }
        return BuiltInMerchantMap.merchants.entries
            .filter { it.key.length >= 3 && containsWord(key, it.key) }
            .maxByOrNull { it.key.length }
            ?.value
    }

    private fun keyword(text: String): String? =
        BuiltInMerchantMap.textKeywords.firstOrNull { it.first.containsMatchIn(text) }?.second

    private fun containsWord(haystack: String, needle: String): Boolean =
        Regex("(?:^|\\s)${Regex.escape(needle)}(?:\\s|$)").containsMatchIn(haystack) ||
            (needle.length >= 5 && haystack.replace(" ", "").contains(needle.replace(" ", "")))
}

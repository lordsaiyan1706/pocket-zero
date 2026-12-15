package com.pocketzero.domain.categorization

import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.TransactionType

/** How a category was decided. Stored with the transaction so the app can say why. */
enum class DecisionMethod {
    /** The user named a category for this payee's UPI ID. */
    USER_UPI_RULE,
    /** The user corrected a payment to this merchant before. */
    USER_MERCHANT_RULE,
    /** The kind of transaction decides it (income, transfer, cash, card bill, investment, loan). */
    TRANSACTION_TYPE,
    /** A stored, non-user merchant rule. */
    STORED_RULE,
    /** A business Pocket Zero knows (built-in merchant list). */
    KNOWN_MERCHANT,
    /** The optional on-device model; only used when installed and confident. */
    MODEL,
    /** A keyword in the merchant name. */
    MERCHANT_KEYWORD,
    /** A keyword in the message. */
    MESSAGE_KEYWORD,
    /** Nothing matched. */
    FALLBACK,
    /** Entered by hand, or changed by the user. */
    USER;

    val confidence: ConfidenceLevel
        get() = when (this) {
            USER_UPI_RULE, USER_MERCHANT_RULE, TRANSACTION_TYPE, STORED_RULE, KNOWN_MERCHANT, USER -> ConfidenceLevel.HIGH
            MODEL, MERCHANT_KEYWORD -> ConfidenceLevel.MEDIUM
            MESSAGE_KEYWORD, FALLBACK -> ConfidenceLevel.LOW
        }
}

/** A category and the evidence for it: [matched] is the rule pattern, merchant key or keyword that decided it. */
data class CategoryDecision(val categoryId: String, val method: DecisionMethod, val matched: String? = null) {
    val confidence: ConfidenceLevel get() = method.confidence
}

/**
 * Optional on-device category model (an installed extension). The base app has none; categorisation is complete
 * without it. Returns a category and its probability, or null to abstain.
 */
fun interface CategoryModel {
    fun predict(type: TransactionType, merchantKey: String?, text: String?): Pair<String, Double>?
}

/**
 * Offline, explainable categorisation. Each stage either decides or passes; the first decision wins. The order is
 * configurable ([order]); the default puts the user's own corrections first, then what the transaction type implies,
 * then merchant knowledge, then the optional model, then keywords:
 * 1. User rules learned from corrections: the payee's UPI ID first, then the merchant.
 * 2. Type-driven categories (income, transfers, cash, card bills, investments, loans).
 * 3. Non-user merchant rules stored in the database.
 * 4. Built-in merchant map.
 * 5. Optional on-device model, only above [modelThreshold].
 * 6. Keywords in the merchant name, then in the message.
 * 7. Others.
 */
class Categorizer(
    private val order: List<DecisionMethod> = DEFAULT_ORDER,
    private val model: CategoryModel? = null,
    private val modelThreshold: Double = 0.85,
) {
    companion object {
        const val VPA_PREFIX = "vpa:"

        val DEFAULT_ORDER = listOf(
            DecisionMethod.USER_UPI_RULE, DecisionMethod.USER_MERCHANT_RULE, DecisionMethod.TRANSACTION_TYPE,
            DecisionMethod.STORED_RULE, DecisionMethod.KNOWN_MERCHANT, DecisionMethod.MODEL,
            DecisionMethod.MERCHANT_KEYWORD, DecisionMethod.MESSAGE_KEYWORD,
        )

        /** Rule pattern for a payee's UPI ID, so a correction follows that payee whatever name the bank prints. */
        fun vpaPattern(vpa: String) = VPA_PREFIX + vpa.trim().lowercase()

        /** The category the transaction type implies, or null when the purchase itself decides (expenses, refunds). */
        fun typeCategory(type: TransactionType): String? = when (type) {
            TransactionType.INCOME, TransactionType.INCOME_REVERSAL -> CategoryIds.INCOME
            TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT -> CategoryIds.TRANSFERS
            TransactionType.CASH_WITHDRAWAL -> CategoryIds.CASH
            TransactionType.INVESTMENT, TransactionType.INVESTMENT_RETURN -> CategoryIds.INVESTMENTS
            TransactionType.LOAN_DISBURSEMENT -> CategoryIds.LOANS
            TransactionType.EXPENSE, TransactionType.REFUND, TransactionType.REVERSAL, TransactionType.UNKNOWN -> null
        }
    }

    fun categorize(type: TransactionType, merchantKey: String?, text: String?, rules: List<MerchantRule>, vpa: String? = null): String =
        decide(type, merchantKey, text, rules, vpa).categoryId

    fun decide(type: TransactionType, merchantKey: String?, text: String?, rules: List<MerchantRule>, vpa: String? = null): CategoryDecision {
        for (method in order) stage(method, type, merchantKey, text, rules, vpa)?.let { return it }
        return CategoryDecision(CategoryIds.OTHERS, DecisionMethod.FALLBACK)
    }

    private fun stage(m: DecisionMethod, type: TransactionType, key: String?, text: String?, rules: List<MerchantRule>, vpa: String?): CategoryDecision? = when (m) {
        // A payee's UPI ID rule applies to payments out (and their refunds). Marking a person as "Transfers" keeps
        // payments to them out of spending; income from them stays income.
        DecisionMethod.USER_UPI_RULE -> vpa?.takeIf { type == TransactionType.EXPENSE || type == TransactionType.REFUND || type == TransactionType.REVERSAL }?.let { v ->
            rules.firstOrNull { it.userDefined && it.merchantPattern == vpaPattern(v) }
                ?.takeUnless { it.categoryId == CategoryIds.INCOME }
                ?.let { CategoryDecision(it.categoryId, m, v) }
        }
        DecisionMethod.USER_MERCHANT_RULE -> key?.let { k -> matchRule(k, rules.filter { it.userDefined })?.let { (cat, p) -> CategoryDecision(cat, m, p) } }
        DecisionMethod.TRANSACTION_TYPE -> typeCategory(type)?.let { CategoryDecision(it, m, type.name) }
        DecisionMethod.STORED_RULE -> key?.let { k -> matchRule(k, rules.filter { !it.userDefined })?.let { (cat, p) -> CategoryDecision(cat, m, p) } }
        DecisionMethod.KNOWN_MERCHANT -> key?.let { k -> builtIn(k)?.let { (cat, p) -> CategoryDecision(cat, m, p) } }
        DecisionMethod.MODEL -> model?.predict(type, key, text)?.takeIf { it.second >= modelThreshold }?.let { CategoryDecision(it.first, m, "%.2f".format(it.second)) }
        DecisionMethod.MERCHANT_KEYWORD -> key?.let { k -> keyword(k)?.let { (cat, p) -> CategoryDecision(cat, m, p) } }
        DecisionMethod.MESSAGE_KEYWORD -> text?.lowercase()?.let { t -> keyword(t)?.let { (cat, p) -> CategoryDecision(cat, m, p) } }
        DecisionMethod.FALLBACK, DecisionMethod.USER -> null
    }

    /** Suggestion for manual entry as the user types. */
    fun suggest(merchant: String, rules: List<MerchantRule>): String? {
        val key = MerchantNormalizer.key(merchant) ?: return null
        return matchRule(key, rules.filter { it.userDefined })?.first
            ?: matchRule(key, rules.filter { !it.userDefined })?.first
            ?: builtIn(key)?.first
            ?: keyword(key)?.first
    }

    private fun matchRule(key: String, rules: List<MerchantRule>): Pair<String, String>? {
        @Suppress("NAME_SHADOWING") val rules = rules.filterNot { it.merchantPattern.startsWith(VPA_PREFIX) }
        rules.firstOrNull { it.merchantPattern == key }?.let { return it.categoryId to it.merchantPattern }
        return rules
            .filter { it.merchantPattern.length >= 3 && containsWord(key, it.merchantPattern) }
            .maxByOrNull { it.merchantPattern.length }
            ?.let { it.categoryId to it.merchantPattern }
    }

    private fun builtIn(key: String): Pair<String, String>? {
        BuiltInMerchantMap.merchants[key]?.let { return it to key }
        return BuiltInMerchantMap.merchants.entries
            .filter { it.key.length >= 3 && containsWord(key, it.key) }
            .maxByOrNull { it.key.length }
            ?.let { it.value to it.key }
    }

    private fun keyword(text: String): Pair<String, String>? =
        BuiltInMerchantMap.textKeywords.firstOrNull { it.first.containsMatchIn(text) }?.let { (rx, cat) -> cat to (rx.find(text)?.value ?: "") }

    private fun containsWord(haystack: String, needle: String): Boolean =
        Regex("(?:^|\\s)${Regex.escape(needle)}(?:\\s|$)").containsMatchIn(haystack) ||
            (needle.length >= 5 && haystack.replace(" ", "").contains(needle.replace(" ", "")))
}

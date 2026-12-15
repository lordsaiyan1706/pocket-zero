package com.pocketzero.domain.ledger

import com.pocketzero.domain.categorization.DecisionMethod
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType

/** Plain-language answers to "Why is this here?" Built only from what was stored; nothing is inferred after the fact. */
object Explanations {

    /** Why the entry has its category. [categoryName] is the category's display name. */
    fun category(tx: Transaction, categoryName: String): String {
        val method = tx.decisionMethod?.let { m -> DecisionMethod.entries.firstOrNull { it.name == m } }
        val matched = tx.decisionDetail
        return when (method) {
            DecisionMethod.USER -> "You chose $categoryName."
            DecisionMethod.USER_UPI_RULE -> "You filed payments to ${matched ?: "this UPI ID"} under $categoryName."
            DecisionMethod.USER_MERCHANT_RULE -> "You filed ${matched?.let { "“$it”" } ?: "this merchant"} under $categoryName before."
            DecisionMethod.TRANSACTION_TYPE -> "$categoryName follows from the kind of transaction (${typeWord(tx.type)})."
            DecisionMethod.STORED_RULE -> "A saved rule for ${matched?.let { "“$it”" } ?: "this merchant"} puts it in $categoryName."
            DecisionMethod.KNOWN_MERCHANT -> "${matched?.let { "“$it”" } ?: "This merchant"} is a business Pocket Zero knows: $categoryName."
            DecisionMethod.MODEL -> "Suggested by the on-device model. Change it if it's wrong; your choice is remembered."
            DecisionMethod.MERCHANT_KEYWORD -> "The name contains ${matched?.let { "“$it”" } ?: "a word"}, which suggests $categoryName."
            DecisionMethod.MESSAGE_KEYWORD -> "The message mentions ${matched?.let { "“$it”" } ?: "a word"}, which suggests $categoryName. A weak hint."
            DecisionMethod.FALLBACK -> "Nothing identified the merchant, so it's in $categoryName. Pick a category and similar payments will follow."
            null -> if (tx.isManual) "You chose $categoryName." else "Recorded before Pocket Zero kept explanations."
        }
    }

    /** Whether and how the entry counts, in one line. */
    fun counting(tx: Transaction): String = when (tx.type) {
        TransactionType.EXPENSE -> "Counts as spending."
        TransactionType.INCOME -> "Counts as income."
        TransactionType.REFUND, TransactionType.REVERSAL ->
            if (tx.linkedTransactionId != null) "Reduces the spending of the purchase it returns." else "Reduces spending in the period it arrived. Link it to its purchase to net it there."
        TransactionType.TRANSFER -> "Money moving between your own accounts: not spending, not income."
        TransactionType.CREDIT_CARD_PAYMENT -> "Pays off card purchases already counted: not counted again."
        TransactionType.CASH_WITHDRAWAL -> "Cash taken out. Counted as spending unless you log cash purchases yourself (Settings)."
        TransactionType.INVESTMENT -> "Invested: kept apart from spending unless you choose to count investments."
        TransactionType.INVESTMENT_RETURN -> "Investment proceeds: money in, but not income."
        TransactionType.LOAN_DISBURSEMENT -> "A loan paid out to you: money in, but not income."
        TransactionType.INCOME_REVERSAL -> "Income taken back: reduces income, not spending."
        TransactionType.UNKNOWN -> "Not counted until you set its type."
    }

    private fun typeWord(t: TransactionType) = when (t) {
        TransactionType.INCOME -> "income"
        TransactionType.INCOME_REVERSAL -> "income reversed"
        TransactionType.TRANSFER -> "transfer"
        TransactionType.CREDIT_CARD_PAYMENT -> "card bill"
        TransactionType.CASH_WITHDRAWAL -> "cash withdrawal"
        TransactionType.INVESTMENT -> "investment"
        TransactionType.INVESTMENT_RETURN -> "investment proceeds"
        TransactionType.LOAN_DISBURSEMENT -> "loan received"
        else -> t.name.lowercase()
    }

    /** One line for an edit-history entry. */
    fun change(e: HistoryEntry, categoryName: (String) -> String, money: (Long) -> String, date: (Long) -> String): String {
        val who = if (e.actor == Actor.USER) "You" else "Pocket Zero"
        fun v(x: String?) = when (e.field) {
            "category" -> x?.let(categoryName)
            "amount" -> x?.toLongOrNull()?.let(money)
            "date" -> x?.toLongOrNull()?.let(date)
            "type" -> x?.let { n -> TransactionType.entries.firstOrNull { it.name == n }?.let(::typeWord) ?: n.lowercase() }
            "status" -> x?.lowercase()?.replace('_', ' ')
            "link" -> if (x == null) "none" else "a purchase"
            else -> x
        } ?: "none"
        return when (e.field) {
            "recurring" -> "$who marked it ${if (e.newValue == "true") "recurring" else "not recurring"}"
            "notes" -> "$who ${if (e.newValue == null) "removed the note" else "edited the note"}"
            "link" -> if (e.newValue == null) "$who unlinked it" else "$who linked it to a purchase"
            "refund_review" -> "$who kept it unlinked: not a refund of a recorded purchase"
            "lifecycle" -> "$who added it from a pending payment that no message confirmed"
            else -> "$who changed ${e.field} from ${v(e.oldValue)} to ${v(e.newValue)}"
        }
    }
}

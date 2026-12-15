package com.pocketzero.domain.ledger

import com.pocketzero.domain.categorization.DecisionMethod
import com.pocketzero.domain.models.Transaction

/** One recorded change to a ledger entry. */
data class HistoryEntry(
    val transactionId: String,
    val field: String,
    val oldValue: String?,
    val newValue: String?,
    val actor: Actor,
    val changedAt: Long,
)

enum class Actor { USER, APP }

/**
 * Corrections and their audit trail. A change the user makes to what an entry *is* (category, type, amount, payee,
 * date) marks it as user-edited, so that later automatic work (learning from another correction, history
 * enrichment, re-checks) never overwrites it. Every field change is kept in the entry's history.
 */
object EditHistory {
    /** Fields whose correction by the user freezes the entry against automatic updates. */
    val CORRECTIONS = setOf("category", "type", "amount", "merchant", "date")

    fun diff(old: Transaction, new: Transaction, actor: Actor, now: Long): List<HistoryEntry> {
        val out = ArrayList<HistoryEntry>()
        fun field(name: String, a: Any?, b: Any?) {
            if (a != b) out += HistoryEntry(old.id, name, a?.toString(), b?.toString(), actor, now)
        }
        field("category", old.categoryId, new.categoryId)
        field("type", old.type.name, new.type.name)
        field("amount", old.amountMinor, new.amountMinor)
        field("merchant", old.merchant, new.merchant)
        field("date", old.occurredAt, new.occurredAt)
        field("method", old.paymentMethod.name, new.paymentMethod.name)
        field("status", old.reviewStatus.name, new.reviewStatus.name)
        field("link", old.linkedTransactionId, new.linkedTransactionId)
        field("recurring", old.isRecurring, new.isRecurring)
        field("notes", old.notes, new.notes)
        return out
    }

    /**
     * The entry as it should be saved after a change: user corrections mark it as edited, and a category the user
     * chose is explained as theirs.
     */
    fun apply(old: Transaction, new: Transaction, actor: Actor, now: Long): Pair<Transaction, List<HistoryEntry>> {
        val changes = diff(old, new, actor, now)
        if (changes.isEmpty()) return old to changes
        val corrected = actor == Actor.USER && changes.any { it.field in CORRECTIONS }
        val userCategory = actor == Actor.USER && changes.any { it.field == "category" }
        val saved = new.copy(
            updatedAt = now,
            userEdited = old.userEdited || corrected,
            decisionMethod = if (userCategory) DecisionMethod.USER.name else new.decisionMethod,
            decisionDetail = if (userCategory) null else new.decisionDetail,
        )
        return saved to changes
    }
}

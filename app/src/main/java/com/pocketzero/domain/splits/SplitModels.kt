package com.pocketzero.domain.splits

/** How an expense is divided. "Unequal" custom amounts and "exact amounts" are the same calculation: EXACT. */
enum class SplitMethod(val label: String, val description: String) {
    EQUAL("Equally", "Split the amount equally"),
    EXACT("Exact amounts", "Enter what each person owes"),
    PERCENT("By percentage", "e.g. 40%, 60%"),
    SHARES("By shares", "e.g. 2 : 1 : 1"),
}

enum class GroupKind(val label: String, val icon: String) {
    TRIP("Trip", "plane"),
    HOME("Flatmates", "rent"),
    COUPLE("Couple", "heart"),
    FRIENDS("Friends", "people"),
    OFFICE("Office", "work"),
    OTHER("Other", "dot"),
}

enum class SettlementMethod(val label: String) { CASH("Cash"), UPI("UPI"), BANK("Bank transfer"), OTHER("Other") }

data class Person(
    val id: String,
    val name: String,
    val phone: String? = null,
    val email: String? = null,
    val isMe: Boolean = false,
) {
    val initials: String
        get() = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
}

data class SplitGroup(
    val id: String,
    val name: String,
    val kind: GroupKind,
    val icon: String,
    val description: String?,
    val currency: String,
    val archived: Boolean,
    val simplifyDebts: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

/** One person's part of an expense. `input` is the raw value they entered (percent basis points, share weight, exact paise). */
data class Allocation(val personId: String, val amountMinor: Long, val input: Long? = null)

data class SplitExpense(
    val id: String,
    val groupId: String?,
    val title: String,
    val amountMinor: Long,
    val currency: String,
    val categoryId: String,
    val occurredAt: Long,
    val method: SplitMethod,
    val payers: List<Allocation>,
    val shares: List<Allocation>,
    val notes: String? = null,
    val receiptPath: String? = null,
    /** The personal transaction this expense was split from, if any. */
    val sourceTransactionId: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/** A payment from one person to another that reduces what they owe. Never edits an expense. */
data class Settlement(
    val id: String,
    val groupId: String?,
    val fromPersonId: String,
    val toPersonId: String,
    val amountMinor: Long,
    val currency: String,
    val method: SettlementMethod,
    val occurredAt: Long,
    val note: String? = null,
    /** The detected personal transaction that was this payment, if linked. */
    val linkedTransactionId: String? = null,
    val createdAt: Long = 0,
)

data class Transfer(val fromPersonId: String, val toPersonId: String, val amountMinor: Long)

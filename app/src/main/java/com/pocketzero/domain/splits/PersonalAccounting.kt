package com.pocketzero.domain.splits

import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType

/**
 * Keeps personal spending honest when money is shared.
 *
 * - A personal payment that was split counts only your share as spending. The rest was paid on behalf of others.
 * - A detected payment recorded as a settlement is moving money between people, not spending.
 * - Your share of an expense someone else paid is your consumption, so it counts as spending on its date.
 *
 * The original transactions are never changed; this produces the view used for totals and insights.
 */
object PersonalAccounting {

    data class Period(val from: Long, val toInclusive: Long)

    data class SharedSummary(
        /** What you paid beyond your own share, i.e. on behalf of others. */
        val paidForOthersMinor: Long,
        /** Your share of expenses that other people paid. */
        val othersPaidForYouMinor: Long,
        val settlementsPaidMinor: Long,
        val settlementsReceivedMinor: Long,
    )

    fun effectiveTransactions(
        transactions: List<Transaction>,
        expenses: List<SplitExpense>,
        settlements: List<Settlement>,
        meId: String?,
    ): List<Transaction> {
        if (meId == null || (expenses.isEmpty() && settlements.isEmpty())) return transactions
        val bySource = expenses.filter { it.sourceTransactionId != null }.associateBy { it.sourceTransactionId!! }
        val settlementTx = settlements.mapNotNull { it.linkedTransactionId }.toSet()
        val adjusted = transactions.mapNotNull { t ->
            when {
                t.id in settlementTx -> t.copy(type = TransactionType.TRANSFER)
                t.id in bySource -> {
                    val e = bySource.getValue(t.id)
                    val myShare = e.shares.firstOrNull { it.personId == meId }?.amountMinor ?: 0L
                    if (myShare <= 0) null else t.copy(amountMinor = minOf(myShare, t.amountMinor))
                }
                else -> t
            }
        }
        // Expenses that exist only in Splits (not split from a personal transaction): your share is your consumption,
        // whoever paid. If you paid with a detected payment, link it ("split from transaction") to avoid counting twice.
        val synthetic = expenses.filter { it.sourceTransactionId == null }.mapNotNull { e ->
            val myShare = e.shares.filter { it.personId == meId }.sumOf { it.amountMinor }
            if (myShare <= 0) null else shareAsTransaction(e, myShare)
        }
        return adjusted + synthetic
    }

    private fun shareAsTransaction(e: SplitExpense, myShare: Long) = Transaction(
        id = "split:${e.id}", amountMinor = myShare, currency = e.currency, merchant = e.title, merchantKey = null,
        categoryId = e.categoryId, type = TransactionType.EXPENSE, paymentMethod = PaymentMethod.OTHER,
        occurredAt = e.occurredAt, timeSource = TimeSource.MANUAL, reference = null, accountHint = null,
        sourcePackage = null, sourceSender = null, sourceType = SourceType.SHARED, originalText = null, confidence = 1.0,
        isManual = true, isVerified = true, reviewStatus = ReviewStatus.CONFIRMED, isRecurring = false,
        linkedTransactionId = null, notes = null, createdAt = e.createdAt, updatedAt = e.updatedAt,
    )

    fun summary(expenses: List<SplitExpense>, settlements: List<Settlement>, meId: String?, period: Period, currency: String): SharedSummary {
        if (meId == null) return SharedSummary(0, 0, 0, 0)
        var forOthers = 0L
        var forMe = 0L
        expenses.filter { it.currency == currency && it.occurredAt in period.from..period.toInclusive }.forEach { e ->
            val paid = e.payers.filter { it.personId == meId }.sumOf { it.amountMinor }
            val share = e.shares.filter { it.personId == meId }.sumOf { it.amountMinor }
            if (paid > share) forOthers += paid - share
            if (share > paid) forMe += share - paid
        }
        val inPeriod = settlements.filter { it.currency == currency && it.occurredAt in period.from..period.toInclusive }
        return SharedSummary(
            paidForOthersMinor = forOthers,
            othersPaidForYouMinor = forMe,
            settlementsPaidMinor = inPeriod.filter { it.fromPersonId == meId }.sumOf { it.amountMinor },
            settlementsReceivedMinor = inPeriod.filter { it.toPersonId == meId }.sumOf { it.amountMinor },
        )
    }
}

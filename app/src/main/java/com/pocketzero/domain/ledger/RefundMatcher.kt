package com.pocketzero.domain.ledger

import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import kotlin.math.abs

/**
 * Suggests the purchase a refund returns, for the user to confirm. Never links anything itself: the processor links
 * only clear cases, and this ranks the rest with the reasons shown to the user. A purchase can't be refunded more
 * than it cost, so refunds already linked to it reduce what it can take.
 */
object RefundMatcher {
    enum class Reason { SAME_REFERENCE, SAME_MERCHANT, SAME_AMOUNT, SAME_ACCOUNT }

    data class Candidate(val purchase: Transaction, val reasons: List<Reason>, val refundableMinor: Long, val score: Int)

    const val LOOKBACK_DAYS = 180L
    private const val DAY = 24 * 60 * 60 * 1000L

    /**
     * Purchases [refund] could belong to, best first. [purchases] are expenses before the refund; [linkedRefunds]
     * are refunds already linked to any of them.
     */
    fun candidates(refund: Transaction, purchases: List<Transaction>, linkedRefunds: List<Transaction>, limit: Int = 3): List<Candidate> {
        val refunded = linkedRefunds.filter { it.id != refund.id }.groupBy { it.linkedTransactionId }.mapValues { (_, l) -> l.sumOf { it.amountMinor } }
        return purchases.asSequence()
            .filter { it.type == TransactionType.EXPENSE && it.currency == refund.currency && it.id != refund.id }
            .filter { it.occurredAt <= refund.occurredAt && refund.occurredAt - it.occurredAt <= LOOKBACK_DAYS * DAY }
            .mapNotNull { p ->
                val refundable = p.amountMinor - (refunded[p.id] ?: 0L)
                if (refundable < refund.amountMinor) return@mapNotNull null
                val reasons = buildList {
                    if (refund.reference != null && refund.reference == p.reference) add(Reason.SAME_REFERENCE)
                    if (refund.merchantKey != null && p.merchantKey != null && MerchantNormalizer.similarity(refund.merchantKey, p.merchantKey) >= 0.85) add(Reason.SAME_MERCHANT)
                    if (p.amountMinor == refund.amountMinor) add(Reason.SAME_AMOUNT)
                    if (refund.accountId != null && refund.accountId == p.accountId) add(Reason.SAME_ACCOUNT)
                }
                // A suggestion needs something in common beyond "cost at least as much".
                if (reasons.isEmpty() || reasons == listOf(Reason.SAME_ACCOUNT)) return@mapNotNull null
                val days = (abs(refund.occurredAt - p.occurredAt) / DAY).toInt()
                val score = reasons.sumOf { r: Reason -> weight(r) } - days / 7
                Candidate(p, reasons, refundable, score)
            }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenByDescending { it.purchase.occurredAt })
            .take(limit)
            .toList()
    }

    private fun weight(r: Reason): Int = when (r) {
        Reason.SAME_REFERENCE -> 100
        Reason.SAME_MERCHANT -> 50
        Reason.SAME_AMOUNT -> 30
        Reason.SAME_ACCOUNT -> 15
    }

    fun label(r: Reason) = when (r) {
        Reason.SAME_REFERENCE -> "Same reference"
        Reason.SAME_MERCHANT -> "Same merchant"
        Reason.SAME_AMOUNT -> "Same amount"
        Reason.SAME_ACCOUNT -> "Same account"
    }
}

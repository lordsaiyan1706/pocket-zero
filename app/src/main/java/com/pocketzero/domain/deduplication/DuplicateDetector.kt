package com.pocketzero.domain.deduplication

import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionCandidate
import com.pocketzero.domain.models.TransactionType
import kotlin.math.abs

/** An existing ledger entry plus every reporter (app, or app + SMS sender) that has already reported it. */
data class KnownTransaction(val transaction: Transaction, val reportedBy: Set<String>)

sealed interface DuplicateVerdict {
    data object Distinct : DuplicateVerdict

    /** Confident match: the incoming notification is dropped and only enriches the existing entry. */
    data class Duplicate(val existing: Transaction, val reason: DuplicateReason, val score: Double) : DuplicateVerdict

    /** Plausible match: the incoming entry is held for the user to decide. */
    data class Probable(val existing: Transaction, val reason: DuplicateReason, val score: Double) : DuplicateVerdict
}

/**
 * Decides whether an incoming candidate is already in the ledger.
 *
 * Signals, strongest first:
 * 1. Same transaction reference / UTR / UPI ref (and compatible meaning) -> duplicate.
 * 2. Same amount + compatible meaning + time proximity + *different* reporting app, scored with merchant,
 *    account and payment-method agreement.
 *
 * Equal amounts alone never merge. An app reporting two payments of the same amount is treated as two payments:
 * an existing entry can absorb at most one notification per source app.
 */
class DuplicateDetector {

    enum class Group { OUT, IN, BACK, MOVE, UNKNOWN }

    fun group(type: TransactionType): Group = when (type) {
        TransactionType.EXPENSE, TransactionType.CASH_WITHDRAWAL, TransactionType.INVESTMENT, TransactionType.INCOME_REVERSAL -> Group.OUT
        TransactionType.INCOME, TransactionType.INVESTMENT_RETURN, TransactionType.LOAN_DISBURSEMENT -> Group.IN
        TransactionType.REFUND, TransactionType.REVERSAL -> Group.BACK
        TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT -> Group.MOVE
        TransactionType.UNKNOWN -> Group.UNKNOWN
    }

    private fun directionOf(type: TransactionType): Direction = when (group(type)) {
        Group.OUT -> Direction.DEBIT
        Group.IN, Group.BACK -> Direction.CREDIT
        else -> Direction.NONE
    }

    fun compatible(candidate: TransactionCandidate, existing: Transaction): Boolean {
        val a = group(candidate.type)
        val b = group(existing.type)
        if (a == b) return true
        if (a == Group.UNKNOWN) return candidate.direction != Direction.NONE && candidate.direction == directionOf(existing.type)
        if (b == Group.UNKNOWN) return true
        return false
    }

    fun evaluate(
        candidate: TransactionCandidate,
        referenceMatches: List<KnownTransaction>,
        nearby: List<KnownTransaction>,
        windowMinutes: Int,
    ): DuplicateVerdict {
        // 1. Reference match.
        if (candidate.reference != null) {
            referenceMatches
                .filter { it.transaction.reference == candidate.reference && it.transaction.currency == candidate.currency }
                .filter { compatible(candidate, it.transaction) }
                .filter { it.transaction.amountMinor == candidate.amountMinor }
                .minByOrNull { abs(it.transaction.occurredAt - candidate.occurredAt) }
                ?.let { return DuplicateVerdict.Duplicate(it.transaction, DuplicateReason.SAME_REFERENCE, 1.0) }
        }

        // 2. Secondary signals.
        var best: Pair<KnownTransaction, Double>? = null
        for (known in nearby) {
            val score = secondaryScore(candidate, known, windowMinutes) ?: continue
            val current = best
            if (current == null || score > current.second ||
                (score == current.second && abs(known.transaction.occurredAt - candidate.occurredAt) < abs(current.first.transaction.occurredAt - candidate.occurredAt))
            ) {
                best = known to score
            }
        }
        val match = best ?: return DuplicateVerdict.Distinct
        val existing = match.first.transaction
        val score = match.second
        return when {
            existing.isManual -> if (score >= PROBABLE_THRESHOLD) DuplicateVerdict.Probable(existing, DuplicateReason.PROBABLE_MATCH, score) else DuplicateVerdict.Distinct
            score >= EXACT_THRESHOLD -> DuplicateVerdict.Duplicate(existing, DuplicateReason.CROSS_SOURCE_MATCH, score)
            score >= PROBABLE_THRESHOLD -> DuplicateVerdict.Probable(existing, DuplicateReason.PROBABLE_MATCH, score)
            else -> DuplicateVerdict.Distinct
        }
    }

    /** Returns null when the pair is definitely not the same transaction. */
    internal fun secondaryScore(candidate: TransactionCandidate, known: KnownTransaction, windowMinutes: Int): Double? {
        val e = known.transaction
        if (e.amountMinor != candidate.amountMinor || e.currency != candidate.currency) return null
        if (!compatible(candidate, e)) return null
        // One notification per app per transaction: the same app reporting the same amount twice = two payments.
        if (candidate.reporterId in known.reportedBy) return null

        val dateOnly = candidate.timeSource == TimeSource.PARSED_DATE_ONLY || e.timeSource == TimeSource.PARSED_DATE_ONLY
        val deltaMin = abs(candidate.occurredAt - e.occurredAt) / 60_000.0
        if (dateOnly) {
            if (deltaMin > 24 * 60) return null
        } else if (deltaMin > windowMinutes) {
            return null
        }

        // Different references on both sides mean different transactions.
        if (candidate.reference != null && e.reference != null && candidate.reference != e.reference) return null

        val isMovePair = group(candidate.type) == Group.MOVE && group(e.type) == Group.MOVE
        if (!isMovePair && candidate.accountHint != null && e.accountHint != null && candidate.accountHint != e.accountHint) return null

        var score = 0.6
        score += when {
            dateOnly -> 0.0
            deltaMin <= 2 -> 0.2
            deltaMin <= 5 -> 0.1
            else -> 0.0
        }

        val sim = if (candidate.merchantKey != null && e.merchantKey != null) MerchantNormalizer.similarity(candidate.merchantKey, e.merchantKey) else null
        score += when {
            sim == null -> 0.0
            sim >= 0.85 -> 0.2
            sim >= 0.6 -> 0.05
            else -> -0.4
        }

        if (!isMovePair && candidate.accountHint != null && candidate.accountHint == e.accountHint) score += 0.1

        if (isMovePair) {
            // Two legs of one money movement use different rails (bank debit vs card credit); method is not evidence.
            if (candidate.type == e.type) score += 0.15
        } else {
            score += methodScore(candidate.paymentMethod, e.paymentMethod)
        }
        return score
    }

    private fun methodScore(a: PaymentMethod, b: PaymentMethod): Double {
        if (a == PaymentMethod.UNKNOWN || b == PaymentMethod.UNKNOWN) return 0.0
        if (a == b) return 0.05
        val cards = setOf(PaymentMethod.CARD, PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD)
        if (a in cards && b in cards && (a == PaymentMethod.CARD || b == PaymentMethod.CARD)) return 0.05
        val bankish = setOf(PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER, PaymentMethod.NET_BANKING)
        if (a in bankish && b in bankish) return 0.0
        // UPI vs credit card etc. are different payment rails.
        return -0.3
    }

    /**
     * A credit of the same amount shortly after a debit from a *different* account of the user's often means
     * money moved between their own accounts. Never auto-applied: surfaced for review.
     */
    fun suspectSelfTransfer(candidate: TransactionCandidate, nearby: List<KnownTransaction>, windowMinutes: Int): Transaction? {
        val candidateGroup = group(candidate.type)
        if (candidateGroup != Group.IN && candidateGroup != Group.OUT) return null
        val opposite = if (candidateGroup == Group.IN) Group.OUT else Group.IN
        return nearby.map { it.transaction }
            .filter { group(it.type) == opposite && it.type != TransactionType.CASH_WITHDRAWAL }
            .filter { it.amountMinor == candidate.amountMinor && it.currency == candidate.currency && !it.isManual }
            .filter { abs(it.occurredAt - candidate.occurredAt) <= windowMinutes * 60_000L }
            .filter { it.accountHint != null && candidate.accountHint != null && it.accountHint != candidate.accountHint }
            .minByOrNull { abs(it.occurredAt - candidate.occurredAt) }
    }

    companion object {
        const val EXACT_THRESHOLD = 0.85
        const val PROBABLE_THRESHOLD = 0.6
    }
}

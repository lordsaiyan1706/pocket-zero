package com.pocketzero.domain.ledger

import com.pocketzero.domain.categorization.MerchantNormalizer
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TransactionType
import kotlin.math.abs

/**
 * Where a payment reported as pending or scheduled stands.
 *
 * - OPEN: nothing has confirmed or cancelled it. Never counted.
 * - COMPLETED: a message confirmed it; [PendingPayment.transactionId] is that entry.
 * - FAILED: a message said it failed or was declined.
 * - ADDED: the user added it to the ledger without a confirmation; a later confirmation merges into that entry.
 * - DISMISSED: the user said it didn't go through.
 */
enum class PendingState { OPEN, COMPLETED, FAILED, ADDED, DISMISSED }

/**
 * A payment a message reported as pending or scheduled, held aside until it is confirmed or cancelled. Only the
 * fields read from the message are kept, never its text.
 */
data class PendingPayment(
    val id: String,
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val type: TransactionType,
    val merchant: String?,
    val merchantKey: String?,
    val reference: String?,
    val accountHint: String?,
    val paymentMethod: PaymentMethod,
    val counterpartyVpa: String?,
    val sourcePackage: String?,
    val sourceSender: String?,
    val sourceType: SourceType,
    /** When the pending message arrived. */
    val observedAt: Long,
    /** A later date the message named ("scheduled for 5 Jan"), if any. */
    val scheduledFor: Long?,
    val state: PendingState,
    val transactionId: String?,
    val resolvedAt: Long?,
) {
    /** When it was due to go through: the scheduled date if one was named, else when the message arrived. */
    val dueAt: Long get() = scheduledFor ?: observedAt
}

/**
 * Pairs pending payments with the messages that settle them. Amount and currency must match exactly, the
 * directions must agree, and the settling message must come after the pending one (with a little slack for
 * delivery order) and within [WINDOW_DAYS] of when it was due. Beyond that it needs one more thing in common:
 * the same reference, the same merchant, or the same account. A different reference rules a pair out.
 */
object PendingMatcher {
    const val WINDOW_DAYS = 10
    /** How long a pending payment waits before the list says nothing has confirmed it. */
    const val STALE_DAYS = 3
    private const val DAY = 86_400_000L
    /** Messages can arrive slightly out of order. */
    private const val EARLY_SLACK = 60 * 60_000L

    data class Observed(
        val amountMinor: Long,
        val currency: String,
        val direction: Direction,
        val reference: String?,
        val merchantKey: String?,
        val accountHint: String?,
        val at: Long,
    )

    fun matches(p: PendingPayment, o: Observed): Boolean {
        if (o.at < p.observedAt - EARLY_SLACK || o.at > p.dueAt + WINDOW_DAYS * DAY) return false
        return samePayment(p, o)
    }

    /** Everything but timing: the same amount, currency and direction, and the same reference, merchant or account. */
    fun samePayment(p: PendingPayment, o: Observed): Boolean {
        if (p.amountMinor != o.amountMinor || p.currency != o.currency) return false
        if (p.direction != Direction.NONE && o.direction != Direction.NONE && p.direction != o.direction) return false
        if (p.reference != null && o.reference != null) return p.reference == o.reference
        val sameMerchant = p.merchantKey != null && o.merchantKey != null && MerchantNormalizer.similarity(p.merchantKey, o.merchantKey) >= 0.85
        val sameAccount = p.accountHint != null && o.accountHint != null && p.accountHint == o.accountHint
        return sameMerchant || sameAccount
    }

    /**
     * The pending payment [o] settles, among [pending] (only OPEN and ADDED ones are considered). A shared
     * reference wins; otherwise the one due closest to [o]. An ADDED payment is preferred over an OPEN one with
     * equal standing, so a confirmation lands on the entry the user already added.
     */
    fun find(pending: List<PendingPayment>, o: Observed): PendingPayment? =
        pending.asSequence()
            .filter { it.state == PendingState.OPEN || it.state == PendingState.ADDED }
            .filter { matches(it, o) }
            .sortedWith(
                compareByDescending<PendingPayment> { it.reference != null && it.reference == o.reference }
                    .thenBy { abs(o.at - it.dueAt) }
                    .thenByDescending { it.state == PendingState.ADDED },
            )
            .firstOrNull()

    fun isStale(p: PendingPayment, now: Long) = p.state == PendingState.OPEN && now - p.dueAt > STALE_DAYS * DAY
}

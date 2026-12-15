package com.pocketzero.domain.accounts

import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Money through one account in a period, from its recorded entries only. For a card, money out is charges, and money
 * in is split into refunds and bill payments received. Suggested (unconfirmed) entries and other currencies don't count.
 */
data class AccountActivity(
    val moneyInMinor: Long,
    val moneyOutMinor: Long,
    val entries: Int,
    /** Cards only: refunds and reversals credited to the card. */
    val cardRefundsMinor: Long = 0,
    /** Cards only: bill payments received, whether reported by the card issuer or by the paying bank. */
    val cardPaymentsMinor: Long = 0,
)

object AccountActivities {
    private val moneyInTypes = setOf(
        TransactionType.INCOME, TransactionType.REFUND, TransactionType.REVERSAL, TransactionType.INVESTMENT_RETURN, TransactionType.LOAN_DISBURSEMENT,
    )

    /** Direction of [t] for its own account: stored, or implied by its type. Null when neither says. */
    fun directionOf(t: Transaction): Direction? = t.direction?.takeIf { it != Direction.NONE } ?: when (t.type) {
        in moneyInTypes -> Direction.CREDIT
        TransactionType.TRANSFER, TransactionType.UNKNOWN, TransactionType.CREDIT_CARD_PAYMENT -> null
        else -> Direction.DEBIT
    }

    fun of(account: Account, transactions: List<Transaction>, from: LocalDate, toInclusive: LocalDate, zone: ZoneId = ZoneId.systemDefault()): AccountActivity {
        var moneyIn = 0L
        var moneyOut = 0L
        var refunds = 0L
        var payments = 0L
        var count = 0
        for (t in transactions) {
            if (!t.reviewStatus.countsInTotals || t.currency != account.currency) continue
            val own = t.accountId == account.id
            val other = !own && t.counterAccountId == account.id
            if (!own && !other) continue
            val date = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()
            if (date < from || date > toInclusive) continue
            count++
            val d = directionOf(t)
            val dir = if (own) d else when (d) { Direction.DEBIT -> Direction.CREDIT; Direction.CREDIT -> Direction.DEBIT; else -> if (t.type == TransactionType.CREDIT_CARD_PAYMENT) Direction.CREDIT else null }
            val a = t.amountMinor
            when (dir) {
                Direction.CREDIT -> {
                    moneyIn += a
                    if (account.kind == AccountKind.CARD) {
                        if (t.type == TransactionType.CREDIT_CARD_PAYMENT) payments += a
                        else if (t.type == TransactionType.REFUND || t.type == TransactionType.REVERSAL) refunds += a
                    }
                }
                Direction.DEBIT -> moneyOut += a
                else -> Unit
            }
        }
        return AccountActivity(moneyIn, moneyOut, count, refunds, payments)
    }
}

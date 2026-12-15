package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.ledger.RefundMatcher
import com.pocketzero.domain.ledger.RefundMatcher.Reason
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import org.junit.Test

class RefundMatcherTest {
    private fun tx(
        id: String, amount: Long, merchant: String?, day: Int, type: TransactionType = TransactionType.EXPENSE,
        ref: String? = null, account: String? = null, linked: String? = null, month: Int = 12,
    ) = Transaction(
        id = id, amountMinor = amount * 100, currency = "INR", merchant = merchant, merchantKey = merchant?.lowercase(), categoryId = CategoryIds.SHOPPING,
        type = type, paymentMethod = PaymentMethod.UPI, occurredAt = at(12, 0, day = day, month = month), timeSource = TimeSource.NOTIFICATION_TIME,
        reference = ref, accountHint = null, sourcePackage = null, sourceSender = null, sourceType = SourceType.SMS_NOTIFICATION, originalText = null,
        confidence = 0.9, isManual = false, isVerified = true, reviewStatus = ReviewStatus.CONFIRMED, isRecurring = false, linkedTransactionId = linked,
        notes = null, createdAt = 0, updatedAt = 0, accountId = account,
    )

    @Test fun `ranks by reference, then merchant and amount, and says why`() {
        val refund = tx("r", 500, "Myntra", 20, TransactionType.REFUND, ref = "R1", account = "a")
        val purchases = listOf(
            tx("sameAmountOther", 500, "Zara", 18),
            tx("merchant", 1_200, "Myntra", 15, account = "a"),
            tx("reference", 800, "Shop", 10, ref = "R1"),
            tx("nothing", 900, "Other", 19),
        )
        val c = RefundMatcher.candidates(refund, purchases, emptyList())
        assertThat(c.map { it.purchase.id }).containsExactly("reference", "merchant", "sameAmountOther").inOrder()
        assertThat(c[1].reasons).containsExactly(Reason.SAME_MERCHANT, Reason.SAME_ACCOUNT)
    }

    @Test fun `a purchase can't be refunded more than it cost`() {
        val purchase = tx("p", 1_000, "Myntra", 5)
        val earlier = tx("r1", 700, "Myntra", 8, TransactionType.REFUND, linked = "p")
        val refund = tx("r2", 500, "Myntra", 10, TransactionType.REFUND)
        assertThat(RefundMatcher.candidates(refund, listOf(purchase), listOf(earlier))).isEmpty()
        val small = tx("r3", 300, "Myntra", 10, TransactionType.REFUND)
        assertThat(RefundMatcher.candidates(small, listOf(purchase), listOf(earlier)).single().refundableMinor).isEqualTo(300_00)
    }

    @Test fun `later purchases, old ones and ones with nothing in common are not suggested`() {
        val refund = tx("r", 500, "Myntra", 10, TransactionType.REFUND, account = "a")
        val purchases = listOf(
            tx("after", 500, "Myntra", 12),
            tx("old", 500, "Myntra", 1, month = 4),
            tx("onlyAccount", 900, "Other", 9, account = "a"),
        )
        assertThat(RefundMatcher.candidates(refund, purchases, emptyList())).isEmpty()
    }
}

package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.insights.Cycle
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Credit card bills: excluded by default, or counted instead of card purchases when the user chooses. */
class CardBillsTest {
    private var seq = 0
    private fun t(day: Int, amount: Long, type: TransactionType, method: PaymentMethod, merchant: String, category: String = "others"): Transaction {
        val at = LocalDate.of(2026, 12, day).atTime(13, 0).atZone(ZONE).toInstant().toEpochMilli()
        return Transaction("b${seq++}", amount, "INR", merchant, merchant.lowercase(), category, type, method, at, TimeSource.NOTIFICATION_TIME,
            null, null, Pkg.GPAY, null, SourceType.UPI_APP, null, 1.0, false, true, ReviewStatus.CONFIRMED, false, null, null, at, at)
    }

    private val month = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 15)
    private val bill = t(1, 97_155_00, TransactionType.CREDIT_CARD_PAYMENT, PaymentMethod.UPI, "CRED Club", CategoryIds.TRANSFERS)
    private val upi = t(2, 500_00, TransactionType.EXPENSE, PaymentMethod.UPI, "Zomato", "food")

    @Test fun `by default a card bill is left out and card purchases count`() {
        val card = t(3, 2_000_00, TransactionType.EXPENSE, PaymentMethod.CREDIT_CARD, "Amazon", "shopping")
        val s = InsightsCalculator(ZONE).month(listOf(bill, upi, card), month, today, SpendingRules())
        assertThat(s.spentMinor).isEqualTo(2_500_00)
        assertThat(s.transfersMinor).isEqualTo(97_155_00)
    }

    @Test fun `counting card bills counts the bill and leaves card purchases and card refunds out`() {
        val card = t(3, 2_000_00, TransactionType.EXPENSE, PaymentMethod.CREDIT_CARD, "Amazon", "shopping")
        val cardRefund = t(4, 300_00, TransactionType.REFUND, PaymentMethod.CREDIT_CARD, "Amazon", "shopping")
        val rules = SpendingRules(countCardBills = true)
        val s = InsightsCalculator(ZONE).month(listOf(bill, upi, card, cardRefund), month, today, rules)
        assertThat(s.spentMinor).isEqualTo(97_155_00 + 500_00)
        assertThat(s.transfersMinor).isEqualTo(0)
        assertThat(s.byCategory.first().categoryId).isEqualTo(CategoryIds.CARD_BILL)
        assertThat(s.byCategory.map { it.categoryId }).doesNotContain("shopping")
        // A bill is a lump sum of earlier purchases: never flagged as an unusual payment.
        val history = (1..30).map { t(it.coerceAtMost(28), 300_00, TransactionType.EXPENSE, PaymentMethod.UPI, "Shop $it") }
            .map { it.copy(occurredAt = it.occurredAt - 40L * 86_400_000) }
        assertThat(SpendingAnalytics(ZONE).anomalies(history + bill, Cycle.of(month), rules, emptyList()).anomalies).isEmpty()
    }

    @Test fun `bills without captured card purchases are flagged as missing spending`() {
        val a = SpendingAnalytics(ZONE)
        val missing = a.cardBills(listOf(bill, upi), Cycle.of(month), today, SpendingRules())!!
        assertThat(missing.billsMinor).isEqualTo(97_155_00)
        assertThat(missing.likelyMissing).isTrue()
        val captured = a.cardBills(listOf(bill, upi, t(5, 900_00, TransactionType.EXPENSE, PaymentMethod.CREDIT_CARD, "Swiggy", "food")), Cycle.of(month), today, SpendingRules())!!
        assertThat(captured.recentCardPurchases).isEqualTo(1)
        assertThat(captured.likelyMissing).isFalse()
        val counted = a.cardBills(listOf(bill), Cycle.of(month), today, SpendingRules(countCardBills = true))!!
        assertThat(counted.likelyMissing).isFalse()
        assertThat(a.cardBills(listOf(upi), Cycle.of(month), today, SpendingRules())).isNull()
    }

    // ---- Card bill payee rules ----

    private val auLine = "UPI-AU SMALL FINANCE BAN-***************NKCC@HDFCBANK-HDFC0000001-670030340470-PAYMENT"

    @Test fun `rules match payee names, UPI IDs and narrations loosely`() {
        val r = com.pocketzero.domain.classification.CardBillRules
        assertThat(r.matches("AU Small Finance Ban", null, null, auLine)).isTrue()
        assertThat(r.matches("au small finance", "Au Small Finance Ban", null, null)).isTrue()
        assertThat(r.matches("nkcc@hdfcbank", null, null, auLine)).isTrue()
        assertThat(r.matches("ICICI card", null, null, auLine)).isFalse()
        assertThat(r.clean("  AU   Small ")).isEqualTo("AU Small")
        assertThat(r.clean("a.")).isNull() // too short to be safe
        assertThat(r.matches("a.", "a.b", null, null)).isFalse()
    }

    @Test fun `the classifier turns matching outgoing payments into card bills`() {
        val classifier = com.pocketzero.domain.classification.TransactionClassifier()
        val identity = com.pocketzero.domain.models.SelfIdentity(cardBillPayees = setOf("AU SMALL FINANCE"))
        fun parsed(direction: com.pocketzero.domain.models.Direction) = com.pocketzero.domain.models.ParsedTransaction(
            amountMinor = 10_254_95, currency = "INR", direction = direction, merchant = "Au Small Finance Ban",
            parserId = "test", layer = com.pocketzero.domain.models.ParserLayer.GENERIC,
        )
        assertThat(classifier.classify(parsed(com.pocketzero.domain.models.Direction.DEBIT), auLine, identity)).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        // Money coming in from the same payee isn't a bill payment.
        assertThat(classifier.classify(parsed(com.pocketzero.domain.models.Direction.CREDIT), auLine, identity)).isEqualTo(TransactionType.INCOME)
        // Without the rule it's an ordinary expense.
        assertThat(classifier.classify(parsed(com.pocketzero.domain.models.Direction.DEBIT), auLine, com.pocketzero.domain.models.SelfIdentity())).isEqualTo(TransactionType.EXPENSE)
    }
}

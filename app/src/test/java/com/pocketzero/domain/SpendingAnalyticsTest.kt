package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.insights.Anomaly
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.RecurringDetector
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class SpendingAnalyticsTest {
    private val analytics = SpendingAnalytics(ZONE)
    private val calculator = InsightsCalculator(ZONE)
    private val rules = SpendingRules("INR", countCashAsSpending = true)
    private var seq = 0

    private fun t(
        date: LocalDate, amount: Long, merchant: String? = "Cafe", category: String = "food", type: TransactionType = TransactionType.EXPENSE,
        status: ReviewStatus = ReviewStatus.CONFIRMED, currency: String = "INR", hour: Int = 13,
    ): Transaction {
        val at = date.atTime(hour, 0).atZone(ZONE).toInstant().toEpochMilli()
        return Transaction(
            id = "t${seq++}", amountMinor = amount, currency = currency, merchant = merchant, merchantKey = merchant?.lowercase(), categoryId = category,
            type = type, paymentMethod = PaymentMethod.UPI, occurredAt = at, timeSource = TimeSource.NOTIFICATION_TIME, reference = null,
            accountHint = null, sourcePackage = Pkg.GPAY, sourceSender = null, sourceType = SourceType.UPI_APP, originalText = null, confidence = 1.0,
            isManual = false, isVerified = true, reviewStatus = status, isRecurring = false, linkedTransactionId = null, notes = null,
            createdAt = at, updatedAt = at,
        )
    }

    /** ₹500 a day at assorted cafes for every day of [month], plus rent of ₹20,000 on the 1st. */
    private fun steadyMonth(month: YearMonth, daily: Long = 500_00, rent: Boolean = true): List<Transaction> =
        (1..month.lengthOfMonth()).map { t(month.atDay(it), daily, merchant = "Shop ${month.monthValue}-$it") } +
            if (rent) listOf(t(month.atDay(1), 20_000_00, merchant = "Landlord", category = "rent", hour = 9)) else emptyList()

    @Test fun `no transactions at all`() {
        val today = LocalDate.of(2026, 12, 2)
        val month = YearMonth.from(today)
        assertThat(analytics.forecast(emptyList(), today, rules, emptyList())).isNull() // too early, no history
        assertThat(analytics.pace(emptyList(), today, rules)).isNull()
        assertThat(analytics.anomalies(emptyList(), month, rules, emptyList()).enoughHistory).isFalse()
        assertThat(analytics.categoryChanges(emptyList(), month, today, rules)).isEmpty()
        val b = analytics.behaviour(emptyList(), month, today, rules, 200_00)!!
        assertThat(b.transactionCount).isEqualTo(0)
        assertThat(b.weekendDifferencePercent).isNull()
        assertThat(b.patterns.busiestWeekday).isNull()
        val summary = calculator.month(emptyList(), month, today, rules)
        val o = analytics.overview(summary, month, today, null, null)
        assertThat(o.savingsRatePercent).isNull()
        assertThat(o.budget).isNull()
    }

    @Test fun `overview separates income, refunds, transfers and unconfirmed duplicates`() {
        val d = LocalDate.of(2026, 11, 10)
        val month = YearMonth.of(2026, 11)
        val txs = listOf(
            t(d, 10_000_00),
            t(d, 1_000_00, type = TransactionType.REFUND),
            t(d, 50_000_00, merchant = "Acme", category = "income", type = TransactionType.INCOME),
            t(d, 30_000_00, merchant = "Me", category = "transfers", type = TransactionType.TRANSFER),
            t(d, 5_000_00, merchant = "Card", category = "transfers", type = TransactionType.CREDIT_CARD_PAYMENT),
            t(d, 10_000_00, status = ReviewStatus.SUGGESTED), // probable duplicate, not counted
            t(d, 2_000_00, currency = "USD"), // other currency, not counted
        )
        val today = LocalDate.of(2026, 12, 13)
        val o = analytics.overview(calculator.month(txs, month, today, rules), month, today, 20_000_00, null)
        assertThat(o.spentMinor).isEqualTo(9_000_00)
        assertThat(o.incomeMinor).isEqualTo(50_000_00)
        assertThat(o.netSavingsMinor).isEqualTo(41_000_00)
        assertThat(o.savingsRatePercent).isEqualTo(82)
        assertThat(o.dailyAverageMinor).isEqualTo(30_000) // ₹9,000 over 30 days
        assertThat(o.budget!!.usedPercent).isEqualTo(45)
        assertThat(o.budget!!.daysRemaining).isEqualTo(0) // past month
        assertThat(o.budget!!.projectedOverMinor).isNull()
    }

    @Test fun `income-only and expense-only months`() {
        val month = YearMonth.of(2026, 10)
        val today = LocalDate.of(2026, 12, 13)
        val incomeOnly = listOf(t(month.atDay(5), 40_000_00, category = "income", type = TransactionType.INCOME))
        val o1 = analytics.overview(calculator.month(incomeOnly, month, today, rules), month, today, null, null)
        assertThat(o1.savingsRatePercent).isEqualTo(100)
        val expenseOnly = listOf(t(month.atDay(5), 4_000_00))
        val o2 = analytics.overview(calculator.month(expenseOnly, month, today, rules), month, today, null, null)
        assertThat(o2.savingsRatePercent).isNull()
        assertThat(o2.netSavingsMinor).isEqualTo(-4_000_00)
    }

    @Test fun `budget pace in the current month`() {
        val today = LocalDate.of(2026, 12, 21) // 10 days left of 31
        val month = YearMonth.from(today)
        val txs = listOf(t(month.atDay(3), 1_45_000_00))
        val summary = calculator.month(txs, month, today, rules)
        val o = analytics.overview(summary, month, today, 2_00_000_00, null)
        assertThat(o.budget!!.usedPercent).isEqualTo(73)
        assertThat(o.budget!!.daysRemaining).isEqualTo(10)
        assertThat(o.budget!!.evenPaceMinor).isEqualTo(1_35_483_87) // ₹2,00,000 × 21 / 31
    }

    @Test fun `forecast uses history, ignores one-off purchases and adds recurring payments still due`() {
        val history = steadyMonth(YearMonth.of(2026, 9)) + steadyMonth(YearMonth.of(2026, 10)) + steadyMonth(YearMonth.of(2026, 11))
        // A monthly subscription on the 20th that hasn't been charged yet in December.
        val netflix = listOf(9, 10, 11).map { t(LocalDate.of(2026, it, 20), 649_00, merchant = "Netflix", category = "subscriptions") }
        val today = LocalDate.of(2026, 12, 10)
        val december = (1..10).map { t(LocalDate.of(2026, 12, it), 500_00, merchant = "Shop 12-$it") } +
            t(LocalDate.of(2026, 12, 1), 20_000_00, merchant = "Landlord", category = "rent", hour = 9) +
            t(LocalDate.of(2026, 12, 8), 60_000_00, merchant = "Laptop Store", category = "shopping")
        val all = history + netflix + december
        val recurring = RecurringDetector(ZONE).detect(all)
        val f = analytics.forecast(all, today, rules, recurring)!!
        assertThat(f.spentSoFarMinor).isEqualTo(5_000_00 + 20_000_00 + 60_000_00)
        assertThat(f.everydayDailyMinor).isEqualTo(500_00) // the laptop didn't raise the daily rate
        assertThat(f.recurringDue.map { it.merchant }).containsExactly("Netflix")
        assertThat(f.recurringDueMinor).isEqualTo(649_00)
        assertThat(f.projectedMinor).isEqualTo(85_000_00 + 21 * 500_00 + 649_00)
        assertThat(f.historyMonths).isEqualTo(3)
        assertThat(f.confidence).isEqualTo(ConfidenceLevel.HIGH)
    }

    @Test fun `forecast without history is this month's pace, low confidence early on`() {
        val today = LocalDate.of(2026, 12, 4)
        val txs = (1..4).map { t(LocalDate.of(2026, 12, it), 1_000_00) }
        val f = analytics.forecast(txs, today, rules, emptyList())!!
        assertThat(f.historyMonths).isEqualTo(0)
        assertThat(f.confidence).isEqualTo(ConfidenceLevel.LOW)
        assertThat(f.projectedMinor).isEqualTo(31 * 1_000_00)
    }

    @Test fun `a partially recorded first month is not used as history`() {
        // Data starts on 15 November: November is partial, so December has no history months.
        val txs = (15..30).map { t(LocalDate.of(2026, 11, it), 500_00) } + t(LocalDate.of(2026, 12, 5), 500_00)
        assertThat(analytics.historyMonths(txs, YearMonth.of(2026, 12))).isEmpty()
        assertThat(analytics.pace(txs, LocalDate.of(2026, 12, 10), rules)).isNull()
    }

    @Test fun `pace compares with the same point of recent months`() {
        val history = steadyMonth(YearMonth.of(2026, 10), rent = false) + steadyMonth(YearMonth.of(2026, 11), rent = false)
        val december = (1..10).map { t(LocalDate.of(2026, 12, it), 1_000_00) }
        val p = analytics.pace(history + december, LocalDate.of(2026, 12, 10), rules)!!
        assertThat(p.usualByNowMinor).isEqualTo(5_000_00)
        assertThat(p.spentSoFarMinor).isEqualTo(10_000_00)
        assertThat(p.differencePercent).isEqualTo(100)
        assertThat(p.months).isEqualTo(2)
    }

    @Test fun `unusual payments are judged against the merchant first, then all payments`() {
        val history = (0 until 40).map { t(LocalDate.of(2026, 11, 1).plusDays((it % 30).toLong()), (200 + it * 10) * 100L, merchant = "Shop ${it % 8}") } +
            (1..3).map { t(LocalDate.of(2026, 10, it * 5), 1_500_00, merchant = "Zara", category = "shopping") }
        val december = listOf(
            t(LocalDate.of(2026, 12, 3), 25_000_00, merchant = "Croma", category = "shopping"),   // far above anything usual
            t(LocalDate.of(2026, 12, 4), 6_000_00, merchant = "Zara", category = "shopping"),     // 4× Zara's usual
            t(LocalDate.of(2026, 12, 5), 1_200_00, merchant = "Shop 1"),                          // ordinary
            t(LocalDate.of(2026, 12, 6), 30_000_00, merchant = null, category = "others"),        // no merchant at all
        )
        val r = analytics.anomalies(history + december, YearMonth.of(2026, 12), rules, emptyList())
        assertThat(r.enoughHistory).isTrue()
        assertThat(r.anomalies.map { it.transaction.amountMinor }).containsExactly(30_000_00L, 25_000_00L, 6_000_00L).inOrder()
        val zara = r.anomalies.first { it.transaction.merchant == "Zara" }
        assertThat(zara.basis).isEqualTo(Anomaly.Basis.MERCHANT)
        assertThat(zara.typicalMinor).isEqualTo(1_500_00)
        assertThat(zara.ratio).isEqualTo(4.0)
        assertThat(r.anomalies.first { it.transaction.merchant == "Croma" }.basis).isEqualTo(Anomaly.Basis.ALL_PAYMENTS)

        val few = analytics.anomalies(history.take(10) + december, YearMonth.of(2026, 12), rules, emptyList())
        assertThat(few.enoughHistory).isFalse()
        assertThat(few.anomalies).isEmpty()
    }

    @Test fun `recurring merchants are never unusual`() {
        val history = (0 until 30).map { t(LocalDate.of(2026, 11, 1).plusDays(it.toLong()), 300_00, merchant = "Shop ${it % 5}") } +
            listOf(9, 10, 11).map { t(LocalDate.of(2026, it, 1), 25_000_00, merchant = "Landlord", category = "rent") }
        val december = listOf(t(LocalDate.of(2026, 12, 1), 25_000_00, merchant = "Landlord", category = "rent"))
        val all = history + december
        val r = analytics.anomalies(all, YearMonth.of(2026, 12), rules, RecurringDetector(ZONE).detect(all))
        assertThat(r.anomalies).isEmpty()
    }

    @Test fun `category spikes compare the same part of the month and respect refunds`() {
        fun food(month: Int, perDay: Long) = (1..28).map { t(LocalDate.of(2026, month, it), perDay, merchant = "Swiggy") }
        val txs = food(9, 200_00) + food(10, 200_00) + food(11, 200_00) +
            (1..10).map { t(LocalDate.of(2026, 12, it), 400_00, merchant = "Swiggy") } +
            t(LocalDate.of(2026, 12, 9), 500_00, merchant = "Swiggy", type = TransactionType.REFUND) +
            (1..10).map { t(LocalDate.of(2026, 12, it), 120_00, merchant = "Uber", category = "transport") } // small, new
        val changes = analytics.categoryChanges(txs, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 10), rules)
        assertThat(changes).hasSize(1)
        val c = changes.single()
        assertThat(c.categoryId).isEqualTo("food")
        assertThat(c.baselineMinor).isEqualTo(2_000_00) // ₹200 × 10 days, averaged
        assertThat(c.currentMinor).isEqualTo(3_500_00)  // ₹400 × 10 − ₹500 refund
        assertThat(c.changePercent).isEqualTo(75)
        assertThat(c.excessMinor).isEqualTo(1_500_00)
        assertThat(c.baselineMonths).isEqualTo(3)
    }

    @Test fun `behaviour splits weekdays and weekends and counts small purchases`() {
        // December 2026: the 5th and 6th are a weekend.
        val today = LocalDate.of(2026, 12, 7)
        val txs = listOf(
            t(LocalDate.of(2026, 12, 1), 150_00), t(LocalDate.of(2026, 12, 2), 450_00, category = "groceries"),
            t(LocalDate.of(2026, 12, 3), 80_00), t(LocalDate.of(2026, 12, 5), 3_000_00, category = "shopping"),
            t(LocalDate.of(2026, 12, 6), 1_000_00), t(LocalDate.of(2026, 12, 7), 120_00),
            t(LocalDate.of(2026, 12, 7), 999_00, type = TransactionType.TRANSFER, category = "transfers"), // not spending
        )
        val b = analytics.behaviour(txs, YearMonth.of(2026, 12), today, rules, 200_00)!!
        assertThat(b.weekdayDays).isEqualTo(5)
        assertThat(b.weekendDays).isEqualTo(2)
        assertThat(b.weekdayTotalMinor).isEqualTo(800_00)
        assertThat(b.weekendTotalMinor).isEqualTo(4_000_00)
        assertThat(b.weekdayPerDayMinor).isEqualTo(160_00)
        assertThat(b.weekendPerDayMinor).isEqualTo(2_000_00)
        assertThat(b.weekendDifferencePercent).isEqualTo(1150)
        assertThat(b.transactionCount).isEqualTo(6)
        assertThat(b.averageTransactionMinor).isEqualTo(800_00)
        assertThat(b.small.count).isEqualTo(3) // 150, 80, 120
        assertThat(b.small.totalMinor).isEqualTo(350_00)
        assertThat(b.small.sharePercent).isEqualTo(7)
        assertThat(b.patterns.busiestWeekday?.first).isEqualTo(DayOfWeek.SATURDAY)
        assertThat(b.patterns.mostFrequentCategory).isEqualTo("food" to 4)
        assertThat(b.patterns.commonRange?.fromMinor).isEqualTo(100_00) // ₹100–500: 150, 450, 120
        assertThat(b.patterns.busiestDayOfMonth).isNull() // only a week of data
    }

    @Test fun `years of history only use recent months and month edges follow local time`() {
        val years = (0 until 35).flatMap { steadyMonth(YearMonth.of(2024, 1).plusMonths(it.toLong()), daily = 300_00, rent = false) }
        assertThat(analytics.historyMonths(years, YearMonth.of(2026, 12)).map { it.monthValue }).containsExactly(11, 10, 9).inOrder()
        // 00:30 IST on 1 December is still 30 November in UTC, but belongs to December here.
        val early = t(LocalDate.of(2026, 12, 1), 7_000_00, merchant = "Midnight Store", hour = 0)
        val summary = calculator.month(years + early, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 2), rules)
        assertThat(summary.spentMinor).isEqualTo(7_000_00)
        val b = analytics.behaviour(years + early, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 2), rules, 200_00)!!
        assertThat(b.patterns.windowDays).isAtMost(92)
        assertThat(b.patterns.busiestDayOfMonth).isNotNull()
    }

    @Test fun `irregular repeat purchases are not treated as recurring in the forecast`() {
        // Amazon at irregular intervals and amounts: not a subscription.
        val amazon = listOf(LocalDate.of(2026, 9, 3) to 899_00L, LocalDate.of(2026, 9, 29) to 2_499_00L, LocalDate.of(2026, 11, 14) to 349_00L)
            .map { (d, a) -> t(d, a, merchant = "Amazon", category = "shopping") }
        val txs = steadyMonth(YearMonth.of(2026, 10), rent = false) + steadyMonth(YearMonth.of(2026, 11), rent = false) + amazon +
            (1..10).map { t(LocalDate.of(2026, 12, it), 500_00, merchant = "Shop 12-$it") }
        val recurring = RecurringDetector(ZONE).detect(txs)
        assertThat(recurring.none { it.merchantKey == "amazon" && it.cadence != null }).isTrue()
        assertThat(analytics.forecast(txs, LocalDate.of(2026, 12, 10), rules, recurring)!!.recurringDue).isEmpty()
    }
}

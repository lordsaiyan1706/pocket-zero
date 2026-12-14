package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.Intelligence
import com.pocketzero.domain.insights.MoneyText
import com.pocketzero.domain.insights.Personality
import com.pocketzero.domain.insights.PersonalityClassifier
import com.pocketzero.domain.insights.RecapGenerator
import com.pocketzero.domain.insights.RecapInputs
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.RecurringDetector
import com.pocketzero.utils.Formatters
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class RecapTest {
    private val rules = SpendingRules("INR", true)
    private val calc = InsightsCalculator(ZONE)
    private val analytics = SpendingAnalytics(ZONE)
    private val intel = Intelligence(ZONE)
    private val detector = RecurringDetector(ZONE)
    private val names = mapOf("food" to "Food & Dining", "shopping" to "Shopping", "rent" to "Rent", "income" to "Income", "transport" to "Transport")
    private var seq = 0

    private fun t(date: LocalDate, amount: Long, merchant: String? = "Cafe", category: String = "food", type: TransactionType = TransactionType.EXPENSE): Transaction {
        val at = date.atTime(13, 0).atZone(ZONE).toInstant().toEpochMilli()
        return Transaction("r${seq++}", amount, "INR", merchant, merchant?.lowercase(), category, type, PaymentMethod.UPI, at, TimeSource.NOTIFICATION_TIME,
            null, null, Pkg.GPAY, null, SourceType.UPI_APP, null, 1.0, false, true, ReviewStatus.CONFIRMED, false, null, null, at, at)
    }

    private fun inputs(txs: List<Transaction>, month: YearMonth, today: LocalDate): RecapInputs {
        val current = YearMonth.from(today) == month
        val summary = calc.month(txs, month, today, rules)
        val previous = if (current) calc.previousMonthToDate(txs, today, rules) else calc.month(txs, month.minusMonths(1), today, rules)
        val recurring = detector.detect(txs)
        return RecapInputs(
            com.pocketzero.domain.insights.Cycle.of(month), today, "INR", summary, previous, analytics.historyMonths(txs, month, 1).isNotEmpty(),
            analytics.categoryChanges(txs, month, today, rules), analytics.anomalies(txs, month, rules, recurring).anomalies,
            intel.merchants(txs, month, today, rules), analytics.behaviour(txs, month, today, rules, 200_00),
            intel.recurring(recurring, txs, today, emptySet()), names,
        )
    }

    private val generator = RecapGenerator(MoneyText { m, c -> Formatters.money(m, c, decimals = false) })

    /** Three steady months, then a November with much more shopping. */
    private fun history(): List<Transaction> = buildList {
        for (m in 8..10) {
            add(t(LocalDate.of(2026, m, 1), 60_000_00, "Acme", "income", TransactionType.INCOME))
            for (d in 1..28) add(t(LocalDate.of(2026, m, d), (300 + (d * 7 + m * 11) % 90) * 100L, "Shop $m-$d"))
            add(t(LocalDate.of(2026, m, 10), 2_000_00, "Zara", "shopping"))
        }
        add(t(LocalDate.of(2026, 11, 1), 60_000_00, "Acme", "income", TransactionType.INCOME))
        for (d in 1..28) add(t(LocalDate.of(2026, 11, d), (300 + (d * 7 + 121) % 90) * 100L, "Shop 11-$d"))
        add(t(LocalDate.of(2026, 11, 10), 2_000_00, "Zara", "shopping"))
        add(t(LocalDate.of(2026, 11, 20), 30_000_00, "Croma", "shopping"))
    }

    @Test fun `a past month recap states facts and one supported suggestion`() {
        val txs = history()
        val r = generator.recap(inputs(txs, YearMonth.of(2026, 11), LocalDate.of(2026, 12, 13)))
        assertThat(r.partial).isFalse()
        val oct = calc.month(txs, YearMonth.of(2026, 10), LocalDate.of(2026, 12, 13), rules).spentMinor
        val nov = calc.month(txs, YearMonth.of(2026, 11), LocalDate.of(2026, 12, 13), rules).spentMinor
        val pct = InsightsCalculator.percentChange(oct, nov)
        assertThat(r.headline).isEqualTo("You spent ${Formatters.money(nov, "INR", false)} in November, $pct% more than in October.")
        assertThat(r.observations.first()).startsWith("Shopping was ")
        assertThat(r.observations.first()).contains("above your 3-month average")
        assertThat(r.observations.any { it.startsWith("Unusual payment: ₹30,000 at Croma") }).isTrue()
        assertThat(r.observations.any { it.startsWith("You kept ") }).isTrue()
        assertThat(r.observations.size).isAtMost(4)
        assertThat(r.suggestion).startsWith("Consider reviewing your shopping spending: it was ₹30,000 above")
        assertThat(r.transactionCount).isEqualTo(30)
    }

    @Test fun `the current month says so far and compares the same point of last month`() {
        val txs = history() + (1..10).map { t(LocalDate.of(2026, 12, it), 350_00, "Shop 12-$it") }
        val r = generator.recap(inputs(txs, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 10)))
        assertThat(r.partial).isTrue()
        assertThat(r.headline).startsWith("You've spent ₹3,500 so far in December,")
        assertThat(r.headline).endsWith("by this point in November.")
    }

    @Test fun `no comparison when the previous month is only partly recorded`() {
        val txs = (20..30).map { t(LocalDate.of(2026, 11, it), 500_00, "Shop $it") } + t(LocalDate.of(2026, 12, 3), 900_00, "Shop x")
        val r = generator.recap(inputs(txs, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 10)))
        assertThat(r.headline).isEqualTo("You've spent ₹900 so far in December.")
        assertThat(r.suggestion).isNull()
    }

    @Test fun `empty and income-only months`() {
        val empty = generator.recap(inputs(emptyList(), YearMonth.of(2026, 12), LocalDate.of(2026, 12, 10)))
        assertThat(empty.headline).isEqualTo("No spending recorded in December yet.")
        assertThat(empty.observations).isEmpty()
        assertThat(empty.suggestion).isNull()
        val income = generator.recap(inputs(listOf(t(LocalDate.of(2026, 10, 1), 50_000_00, "Acme", "income", TransactionType.INCOME)), YearMonth.of(2026, 10), LocalDate.of(2026, 12, 10)))
        assertThat(income.headline).isEqualTo("You received ₹50,000 in October and recorded no spending.")
        assertThat(income.observations).containsExactly("You kept 100% of your income (₹50,000).")
    }

    @Test fun `overspending is reported and suggested on when nothing else stands out`() {
        val txs = listOf(t(LocalDate.of(2026, 10, 1), 20_000_00, "Acme", "income", TransactionType.INCOME), t(LocalDate.of(2026, 10, 5), 25_000_00, "Landlord", "rent"))
        val r = generator.recap(inputs(txs, YearMonth.of(2026, 10), LocalDate.of(2026, 12, 10)))
        assertThat(r.observations).contains("You spent ₹5,000 more than you received.")
        assertThat(r.suggestion).isEqualTo("Spending was higher than income this month. Your categories show where it went.")
    }

    @Test fun `recaps are cached and regenerate when the data changes`() {
        val txs = history()
        val a = generator.recap(inputs(txs, YearMonth.of(2026, 11), LocalDate.of(2026, 12, 13)))
        val b = generator.recap(inputs(txs, YearMonth.of(2026, 11), LocalDate.of(2026, 12, 13)))
        assertThat(b).isSameInstanceAs(a)
        val changed = generator.recap(inputs(txs + t(LocalDate.of(2026, 11, 25), 4_000_00, "Zara", "shopping"), YearMonth.of(2026, 11), LocalDate.of(2026, 12, 13)))
        assertThat(changed.fingerprint).isNotEqualTo(a.fingerprint)
        assertThat(changed.headline).isNotEqualTo(a.headline)
    }

    // ---- Personality ----

    private val classifier = PersonalityClassifier(ZONE)
    private val today = LocalDate.of(2026, 12, 13)

    private fun days(n: Int = 90) = (0 until n).map { today.minusDays(it.toLong()) }

    @Test fun `foodie`() {
        val txs = days().flatMap { d -> listOf(t(d, 400_00, "Swiggy"), t(d, 200_00, "Uber ${d.dayOfMonth}", "transport")) }
        val p = classifier.classify(txs, today, rules, detector.detect(txs))!!
        assertThat(p.personality).isEqualTo(Personality.FOODIE)
        assertThat(p.reason).isEqualTo("67% of your spending went to food & dining.")
    }

    @Test fun `weekend spender`() {
        val txs = days().map { d -> t(d, if (d.dayOfWeek.value >= 6) 3_000_00 else 500_00, "Store ${d.dayOfYear}", "transport") }
        assertThat(classifier.classify(txs, today, rules, emptyList())!!.personality).isEqualTo(Personality.WEEKEND_SPENDER)
    }

    @Test fun `frequent transactor`() {
        val txs = days().flatMap { d -> (1..4).map { k -> t(d, (100 + k * 13) * 100L, "Kiosk ${d.dayOfYear}-$k", "transport") } }
        assertThat(classifier.classify(txs, today, rules, emptyList())!!.personality).isEqualTo(Personality.FREQUENT_TRANSACTOR)
    }

    @Test fun `minimalist`() {
        val txs = days().filter { it.dayOfYear % 3 == 0 }.map { d -> t(d, (500 + d.dayOfYear) * 100L, "Store ${d.dayOfYear}", "transport") }
        assertThat(classifier.classify(txs, today, rules, emptyList())!!.personality).isEqualTo(Personality.MINIMALIST)
    }

    @Test fun `too little data gives no personality`() {
        assertThat(classifier.classify(days(20).map { t(it, 100_00) }, today, rules, emptyList())).isNull()
        assertThat(classifier.classify(days(90).take(10).map { t(it, 100_00) }, today, rules, emptyList())).isNull()
        assertThat(classifier.classify(emptyList(), today, rules, emptyList())).isNull()
    }

    @Test fun `no dominant habit is an all-rounder`() {
        val cats = listOf("transport", "groceries", "bills", "health")
        val txs = days().map { d -> t(d, (900 + d.dayOfYear % 50) * 100L, "Store ${d.dayOfYear}", cats[d.dayOfYear % 4]) }
        assertThat(classifier.classify(txs, today, rules, emptyList())!!.personality).isEqualTo(Personality.BALANCED)
    }
}

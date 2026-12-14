package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.insights.CalendarMonths
import com.pocketzero.domain.insights.Cycle
import com.pocketzero.domain.insights.CycleMode
import com.pocketzero.domain.insights.Cycles
import com.pocketzero.domain.insights.FixedDayCycles
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.MoneyText
import com.pocketzero.domain.insights.RecapGenerator
import com.pocketzero.domain.insights.RecapInputs
import com.pocketzero.domain.insights.SalaryCycles
import com.pocketzero.domain.insights.SpendingAnalytics
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.utils.Formatters
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CycleTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private var seq = 0

    private fun t(date: LocalDate, amount: Long, merchant: String = "Shop", type: TransactionType = TransactionType.EXPENSE, category: String = "food"): Transaction {
        val at = date.atTime(13, 0).atZone(ZONE).toInstant().toEpochMilli()
        return Transaction("c${seq++}", amount, "INR", merchant, merchant.lowercase(), category, type, PaymentMethod.UPI, at, TimeSource.NOTIFICATION_TIME,
            null, null, Pkg.GPAY, null, SourceType.UPI_APP, null, 1.0, false, true, ReviewStatus.CONFIRMED, false, null, null, at, at)
    }

    @Test fun `calendar months are cycles starting on the 1st`() {
        assertThat(CalendarMonths.cycleOf(d(2026, 12, 13))).isEqualTo(Cycle.of(YearMonth.of(2026, 12)))
        assertThat(CalendarMonths.previous(Cycle.of(YearMonth.of(2026, 3)))).isEqualTo(Cycle.of(YearMonth.of(2026, 2)))
        assertThat(Cycle.of(YearMonth.of(2026, 12)).isCalendarMonth).isTrue()
    }

    @Test fun `a cycle starting on the 28th`() {
        val cal = FixedDayCycles(28)
        assertThat(cal.cycleOf(d(2026, 12, 13))).isEqualTo(Cycle(d(2026, 11, 28), d(2026, 12, 27)))
        assertThat(cal.cycleOf(d(2026, 12, 28))).isEqualTo(Cycle(d(2026, 12, 28), d(2027, 1, 27)))
        assertThat(cal.cycleOf(d(2026, 12, 27))).isEqualTo(Cycle(d(2026, 11, 28), d(2026, 12, 27)))
        assertThat(cal.previous(cal.cycleOf(d(2026, 12, 13)))).isEqualTo(Cycle(d(2026, 10, 28), d(2026, 11, 27)))
        val c = cal.cycleOf(d(2026, 12, 13))
        assertThat(c.length).isEqualTo(30)
        assertThat(c.daysCounted(d(2026, 12, 13))).isEqualTo(16)
        assertThat(c.day(16)).isEqualTo(d(2026, 12, 13))
        assertThat(c.labelMonth).isEqualTo(YearMonth.of(2026, 12))
        assertThat(c.isCalendarMonth).isFalse()
    }

    @Test fun `days the month doesn't have fall on its last day`() {
        val cal = FixedDayCycles(31)
        assertThat(cal.cycleOf(d(2026, 3, 15))).isEqualTo(Cycle(d(2026, 2, 28), d(2026, 3, 30)))
        assertThat(cal.cycleOf(d(2026, 3, 31))).isEqualTo(Cycle(d(2026, 3, 31), d(2026, 4, 29)))
        assertThat(cal.cycleOf(d(2026, 4, 30))).isEqualTo(Cycle(d(2026, 4, 30), d(2026, 5, 30)))
        // Every day belongs to exactly one cycle, and cycles follow each other without gaps.
        var c = cal.cycleOf(d(2026, 1, 1))
        repeat(24) { val n = cal.next(c); assertThat(n.start).isEqualTo(c.endInclusive.plusDays(1)); c = n }
    }

    @Test fun `salary cycles follow the actual credit dates`() {
        // Paid on the last working day: 30 Sep (weekend shift), 31 Oct, 28 Nov.
        val cal = SalaryCycles(listOf(d(2026, 9, 30), d(2026, 10, 31), d(2026, 11, 28)), fallbackDay = 30, today = d(2026, 12, 13))
        assertThat(cal.cycleOf(d(2026, 10, 15))).isEqualTo(Cycle(d(2026, 9, 30), d(2026, 10, 30)))
        assertThat(cal.cycleOf(d(2026, 11, 5))).isEqualTo(Cycle(d(2026, 10, 31), d(2026, 11, 27)))
        // After the latest salary: expected to run to the day before the same date next month.
        assertThat(cal.cycleOf(d(2026, 12, 13))).isEqualTo(Cycle(d(2026, 11, 28), d(2026, 12, 27)))
        // Before the first salary: the usual day.
        assertThat(cal.cycleOf(d(2026, 9, 10))).isEqualTo(Cycle(d(2026, 8, 30), d(2026, 9, 29)))
        assertThat(cal.previous(cal.cycleOf(d(2026, 12, 13)), 2)).isEqualTo(Cycle(d(2026, 9, 30), d(2026, 10, 30)))
    }

    @Test fun `a late salary keeps the cycle open, and a bonus doesn't start a new one`() {
        val late = SalaryCycles(listOf(d(2026, 10, 28), d(2026, 11, 28)), fallbackDay = 28, today = d(2026, 12, 30))
        assertThat(late.cycleOf(d(2026, 12, 30))).isEqualTo(Cycle(d(2026, 11, 28), d(2026, 12, 30)))
        val bonus = SalaryCycles(listOf(d(2026, 10, 28), d(2026, 11, 3), d(2026, 11, 28)), fallbackDay = 28, today = d(2026, 12, 5))
        assertThat(bonus.boundaries).containsExactly(d(2026, 10, 28), d(2026, 11, 28)).inOrder()
    }

    @Test fun `a missed salary doesn't create one huge cycle`() {
        val cal = SalaryCycles(listOf(d(2026, 8, 1), d(2026, 11, 1)), fallbackDay = 1, today = d(2026, 11, 20))
        assertThat(cal.cycleOf(d(2026, 9, 15))).isEqualTo(Cycle(d(2026, 9, 1), d(2026, 9, 30)))
        assertThat(cal.cycleOf(d(2026, 8, 10))).isEqualTo(Cycle(d(2026, 8, 1), d(2026, 8, 31)))
    }

    @Test fun `salary sources and dates come from income only`() {
        val txs = listOf(
            t(d(2026, 10, 31), 85_000_00, "Acme Technologies", TransactionType.INCOME, "income"),
            t(d(2026, 11, 28), 85_000_00, "Acme Technologies", TransactionType.INCOME, "income"),
            t(d(2026, 11, 15), 2_000_00, "Rahul", TransactionType.INCOME, "income"),
            t(d(2026, 11, 20), 85_000_00, "Acme Technologies", TransactionType.REFUND), // not income
        )
        val sources = Cycles.incomeSources(txs, ZONE)
        assertThat(sources.first().name).isEqualTo("Acme Technologies")
        assertThat(sources.first().count).isEqualTo(2)
        assertThat(sources.first().typicalDay).isEqualTo(31)
        assertThat(Cycles.salaryDates(txs, "acme technologies", ZONE)).containsExactly(d(2026, 10, 31), d(2026, 11, 28))
        val cal = Cycles.calendar(CycleMode.SALARY, 28, "acme technologies", txs, d(2026, 12, 13), ZONE)
        assertThat(cal.cycleOf(d(2026, 12, 13)).start).isEqualTo(d(2026, 11, 28))
        assertThat(Cycles.calendar(CycleMode.CALENDAR, 28, null, txs, d(2026, 12, 13), ZONE)).isSameInstanceAs(CalendarMonths)
    }

    @Test fun `totals, comparisons, pace and forecast follow a 28th-to-27th cycle`() {
        val cal = FixedDayCycles(28)
        val rules = SpendingRules("INR", true)
        val calc = InsightsCalculator(ZONE)
        val analytics = SpendingAnalytics(ZONE)
        // ₹500 every day from 28 Aug, then ₹1,000 a day from 28 Nov.
        val txs = generateSequence(d(2026, 8, 28)) { it.plusDays(1) }.takeWhile { it <= d(2026, 12, 7) }
            .map { t(it, if (it >= d(2026, 11, 28)) 1_000_00 else 500_00, "Shop ${it.dayOfYear}") }.toList()
        val today = d(2026, 12, 7) // day 10 of the cycle 28 Nov – 27 Dec
        val cycle = cal.cycleOf(today)
        val summary = calc.cycle(txs, cycle, today, rules)
        assertThat(summary.spentMinor).isEqualTo(10_000_00)
        assertThat(summary.dailyAverageMinor).isEqualTo(1_000_00)
        val previous = calc.previousCycleComparable(txs, cycle, cal, today, rules)
        assertThat(previous.from).isEqualTo(d(2026, 10, 28))
        assertThat(previous.toInclusive).isEqualTo(d(2026, 11, 6)) // same 10 days
        assertThat(previous.spentMinor).isEqualTo(5_000_00)
        assertThat(analytics.historyCycles(txs, cycle, cal).map { it.start }).containsExactly(d(2026, 10, 28), d(2026, 9, 28), d(2026, 8, 28)).inOrder()
        val pace = analytics.pace(txs, today, rules, cal)!!
        assertThat(pace.differencePercent).isEqualTo(100)
        val f = analytics.forecast(txs, today, rules, emptyList(), cal)!!
        assertThat(f.remainingDays).isEqualTo(20)
        assertThat(f.historyMonths).isEqualTo(3)
        assertThat(analytics.overview(summary, cycle, today, 30_000_00, f).budget!!.daysRemaining).isEqualTo(20)
        val trend = calc.trendCycles(txs, cycle, cal, 3, rules)
        assertThat(trend.map { it.first.start }).containsExactly(d(2026, 9, 28), d(2026, 10, 28), d(2026, 11, 28)).inOrder()
        assertThat(trend.map { it.first.labelMonth.monthValue }).containsExactly(10, 11, 12).inOrder()

        val recap = RecapGenerator(MoneyText { m, c -> Formatters.money(m, c, decimals = false) }).recap(
            RecapInputs(cycle, today, "INR", summary, previous, true, emptyList(), emptyList(), null, null, null, emptyMap()),
        )
        assertThat(recap.headline).isEqualTo("You've spent ₹10,000 so far this cycle, 100% more than by this point in the previous cycle.")
        val past = cal.previous(cycle)
        val pastRecap = RecapGenerator(MoneyText { m, c -> Formatters.money(m, c, decimals = false) }).recap(
            RecapInputs(past, today, "INR", calc.cycle(txs, past, today, rules), calc.previousCycleComparable(txs, past, cal, today, rules), true,
                emptyList(), emptyList(), null, null, null, emptyMap()),
        )
        // 31 days × ₹500 against the 30-day cycle before it.
        assertThat(pastRecap.headline).isEqualTo("You spent ₹15,500 in 28 Oct – 27 Nov, 3% more than in the previous cycle.")
    }
}

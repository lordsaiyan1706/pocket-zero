package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.insights.EssentialCategories
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.insights.Intelligence
import com.pocketzero.domain.insights.SpendingRules
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.Cadence
import com.pocketzero.domain.recurring.RecurringDetector
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class IntelligenceTest {
    private val intel = Intelligence(ZONE)
    private val detector = RecurringDetector(ZONE)
    private val calc = InsightsCalculator(ZONE)
    private val rules = SpendingRules("INR", true)
    private var seq = 0

    private fun t(
        date: LocalDate, amount: Long, merchant: String? = "Cafe", category: String = "food",
        type: TransactionType = TransactionType.EXPENSE, recurring: Boolean = false,
    ): Transaction {
        val at = date.atTime(12, 0).atZone(ZONE).toInstant().toEpochMilli()
        return Transaction(
            "i${seq++}", amount, "INR", merchant, merchant?.lowercase(), category, type, PaymentMethod.UPI, at, TimeSource.NOTIFICATION_TIME,
            null, null, Pkg.GPAY, null, SourceType.UPI_APP, null, 1.0, false, true, ReviewStatus.CONFIRMED, recurring, null, null, at, at,
        )
    }

    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    @Test fun `merchants ranked by amount and by visits, with usual amounts and concentration`() {
        val txs = buildList {
            for (m in 9..11) { add(t(d(m, 5), 2_000_00, "Swiggy")); add(t(d(m, 6), 1_000_00, "Uber")); add(t(d(m, 20), 500_00, "Uber")) }
            add(t(d(12, 2), 3_000_00, "Swiggy")); add(t(d(12, 3), 3_500_00, "Swiggy"))
            repeat(4) { add(t(d(12, 4 + it), 200_00, "Chai Point")) }
            add(t(d(12, 8), 9_000_00, "Croma", "shopping"))
            add(t(d(12, 9), 1_000_00, null, "cash", TransactionType.CASH_WITHDRAWAL))
            add(t(d(12, 9), 800_00, "Swiggy", type = TransactionType.REFUND)) // refunds aren't merchant spending
        }
        val m = intel.merchants(txs, YearMonth.of(2026, 12), d(12, 10), rules)
        assertThat(m.byAmount.map { it.name }).containsExactly("Croma", "Swiggy", "Chai Point").inOrder()
        assertThat(m.byCount.first().name).isEqualTo("Chai Point")
        val swiggy = m.byAmount.first { it.name == "Swiggy" }
        assertThat(swiggy.amountMinor).isEqualTo(6_500_00)
        assertThat(swiggy.largestMinor).isEqualTo(3_500_00)
        assertThat(swiggy.usualMinor).isEqualTo(2_000_00) // by the 10th in Sep–Nov
        assertThat(swiggy.changePercent).isEqualTo(225)
        assertThat(m.byAmount.first { it.name == "Croma" }.usualMinor).isEqualTo(0)
        assertThat(m.byAmount.first { it.name == "Croma" }.changePercent).isNull()
        assertThat(m.unnamedMinor).isEqualTo(1_000_00)
        assertThat(m.topFiveSharePercent).isEqualTo(94) // ₹16,300 of ₹17,300 is at named merchants
        assertThat(m.firstTime!!.map { it.name }).containsExactly("Croma", "Chai Point").inOrder()
    }

    @Test fun `first-time merchants need two months of history`() {
        val txs = listOf(t(d(11, 20), 500_00, "Swiggy"), t(d(12, 2), 700_00, "Zara", "shopping"))
        val m = intel.merchants(txs, YearMonth.of(2026, 12), d(12, 10), rules)
        assertThat(m.firstTime).isNull()
        assertThat(m.byAmount.first().usualMinor).isNull() // not enough history for "usual"
    }

    @Test fun `merchant detail shows six months, averages and the largest payment`() {
        val txs = listOf(
            t(d(7, 3), 400_00, "Zara", "shopping"), t(d(10, 3), 1_200_00, "Zara", "shopping"), t(d(11, 3), 2_400_00, "Zara", "shopping"),
            t(d(12, 3), 900_00, "Zara", "shopping"), t(d(12, 4), 300_00, "Zara", "shopping", TransactionType.REFUND),
        )
        val m = intel.merchantDetail(txs, "zara", d(12, 10), rules)!!
        assertThat(m.count).isEqualTo(4)
        assertThat(m.totalMinor).isEqualTo(4_900_00)
        assertThat(m.averageMinor).isEqualTo(1_225_00)
        assertThat(m.largest!!.amountMinor).isEqualTo(2_400_00)
        assertThat(m.firstSeen).isEqualTo(d(7, 3))
        assertThat(m.months.map { it.month.monthValue }).containsExactly(7, 8, 9, 10, 11, 12).inOrder()
        assertThat(m.months.map { it.amountMinor }).containsExactly(400_00L, 0L, 0L, 1_200_00L, 2_400_00L, 900_00L).inOrder()
        assertThat(m.thisMonthMinor).isEqualTo(900_00)
        assertThat(m.previousMonthMinor).isEqualTo(2_400_00)
        assertThat(m.threeMonthAverageMinor).isEqualTo(1_200_00) // (0 + 1,200 + 2,400) ÷ 3
        assertThat(intel.merchantDetail(txs, "nobody", d(12, 10), rules)).isNull()
    }

    @Test fun `recurring payments get costs, next dates, price changes and confidence`() {
        val txs = buildList {
            listOf(8, 9, 10, 11).forEach { add(t(d(it, 12), 649_00, "Netflix", "subscriptions")) }
            add(t(d(12, 12), 799_00, "Netflix", "subscriptions")) // price rise
            listOf(1, 8, 15, 22, 29).forEach { add(t(d(11, it), 150_00, "Milk Basket", "groceries")) }
            add(t(d(1, 20), 1_499_00, "Domain Co", "bills")); add(t(d(4, 20), 1_499_00, "Domain Co", "bills"))
            add(t(d(7, 20), 1_499_00, "Domain Co", "bills"))
            add(t(d(12, 1), 3_000_00, "Gym", "health", recurring = true)) // marked by the user
            listOf(3, 9, 27).forEach { add(t(d(11, it), (300 + it * 37) * 100L, "Amazon", "shopping")) } // irregular: not recurring
        }
        val today = d(12, 13)
        val r = intel.recurring(detector.detect(txs), txs, today, dismissed = emptySet())
        val netflix = r.items.first { it.pattern.merchant == "Netflix" }
        assertThat(netflix.pattern.cadence).isEqualTo(Cadence.MONTHLY)
        assertThat(netflix.priceChange!!.fromMinor).isEqualTo(649_00)
        assertThat(netflix.priceChange!!.toMinor).isEqualTo(799_00)
        assertThat(netflix.priceChange!!.percent).isEqualTo(23)
        assertThat(netflix.expectedMinor).isEqualTo(799_00)
        assertThat(netflix.nextDate).isEqualTo(d(12, 12).plusMonths(1))
        assertThat(netflix.monthlyMinor).isEqualTo(799_00)
        assertThat(netflix.yearlyMinor).isEqualTo(9_588_00)
        assertThat(netflix.confidence).isEqualTo(ConfidenceLevel.MEDIUM) // the price changed, so not "stable"

        val milk = r.items.first { it.pattern.merchant == "Milk Basket" }
        assertThat(milk.pattern.cadence).isEqualTo(Cadence.WEEKLY)
        assertThat(milk.monthlyMinor).isEqualTo(650_00) // ₹150 × 52 ÷ 12
        assertThat(milk.confidence).isEqualTo(ConfidenceLevel.HIGH)
        assertThat(milk.nextDate).isEqualTo(d(12, 13)) // weekly from 29 Nov, rolled forward to today

        val domain = r.items.first { it.pattern.merchant == "Domain Co" }
        assertThat(domain.pattern.cadence).isEqualTo(Cadence.QUARTERLY)
        assertThat(domain.monthlyMinor).isEqualTo(499_67) // ₹1,499 ÷ 3

        val gym = r.items.first { it.pattern.merchant == "Gym" }
        assertThat(gym.confirmed).isTrue()
        assertThat(gym.monthlyMinor).isNull()
        assertThat(gym.confidence).isNull()

        assertThat(r.items.none { it.pattern.merchant == "Amazon" }).isTrue()
        assertThat(r.monthlyCommitmentMinor).isEqualTo(799_00 + 650_00 + 499_67)
        assertThat(domain.nextDate).isEqualTo(LocalDate.of(2027, 1, 20)) // Jul 20 + quarters, rolled past today
        assertThat(r.upcoming.map { it.pattern.merchant }).containsExactly("Milk Basket", "Netflix").inOrder() // next 30 days only

        val dismissed = intel.recurring(detector.detect(txs), txs, today, dismissed = setOf("netflix|INR"))
        assertThat(dismissed.items.none { it.pattern.merchant == "Netflix" }).isTrue()
        assertThat(dismissed.monthlyCommitmentMinor).isEqualTo(650_00 + 499_67)
    }

    @Test fun `financial health splits spending and estimates the emergency fund`() {
        val txs = buildList {
            for (m in 9..11) {
                add(t(d(m, 1), 60_000_00, "Acme", "income", TransactionType.INCOME))
                add(t(d(m, 1), 20_000_00, "Landlord", "rent"))
                add(t(d(m, 3 * m - 17), listOf(9_200_00L, 11_300_00L, 9_500_00L)[m - 9], "Swiggy", "food"))
            }
            add(t(d(12, 1), 60_000_00, "Acme", "income", TransactionType.INCOME))
            add(t(d(12, 1), 20_000_00, "Landlord", "rent"))
            add(t(d(12, 5), 5_000_00, "Swiggy", "food"))
            add(t(d(12, 6), 3_000_00, "More", "groceries"))
            add(t(d(12, 7), 2_000_00, null, "cash", TransactionType.CASH_WITHDRAWAL))
            add(t(d(12, 8), 4_000_00, "Me", "transfers", TransactionType.TRANSFER)) // not spending
        }
        val month = YearMonth.of(2026, 12)
        val today = d(12, 10)
        val recurring = intel.recurring(detector.detect(txs), txs, today, emptySet())
        val summary = calc.month(txs, month, today, rules)
        val h = intel.health(txs, month, today, rules, summary, recurring, EssentialCategories.DEFAULT, savingsMinor = 2_40_000_00)
        assertThat(h.savingsRatePercent).isEqualTo(50) // (60,000 − 30,000) ÷ 60,000
        assertThat(h.historySavingsRatePercent).isEqualTo(50)
        assertThat(h.historyMonths).isEqualTo(3)
        assertThat(h.fixedVariable.aMinor).isEqualTo(20_000_00) // rent is recurring
        assertThat(h.fixedVariable.bMinor).isEqualTo(10_000_00)
        assertThat(h.essentialDiscretionary.aMinor).isEqualTo(23_000_00) // rent + groceries
        assertThat(h.essentialDiscretionary.bMinor).isEqualTo(5_000_00)  // food
        assertThat(h.essentialDiscretionary.otherMinor).isEqualTo(2_000_00) // cash
        assertThat(h.averageMonthlySpendMinor).isEqualTo(30_000_00)
        assertThat(h.emergencyMonths).isEqualTo(8.0)

        // The user calls food essential: it moves over.
        val custom = intel.health(txs, month, today, rules, summary, recurring, EssentialCategories.DEFAULT + "food", savingsMinor = null)
        assertThat(custom.essentialDiscretionary.aMinor).isEqualTo(28_000_00)
        assertThat(custom.emergencyMonths).isNull()
    }

    @Test fun `health with no history and no income`() {
        val txs = listOf(t(d(12, 3), 1_000_00, "Swiggy"))
        val month = YearMonth.of(2026, 12)
        val h = intel.health(txs, month, d(12, 10), rules, calc.month(txs, month, d(12, 10), rules),
            intel.recurring(emptyList(), txs, d(12, 10), emptySet()), EssentialCategories.DEFAULT, savingsMinor = 50_000_00)
        assertThat(h.savingsRatePercent).isNull()
        assertThat(h.historySavingsRatePercent).isNull()
        assertThat(h.averageMonthlySpendMinor).isNull()
        assertThat(h.emergencyMonths).isNull() // no history to base it on
        assertThat(h.fixedVariable.bMinor).isEqualTo(1_000_00)
    }
}

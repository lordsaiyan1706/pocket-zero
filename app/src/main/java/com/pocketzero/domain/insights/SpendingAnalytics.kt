package com.pocketzero.domain.insights

import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.Cadence
import com.pocketzero.domain.recurring.RecurringPattern
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * Definitions used everywhere below (same as InsightsCalculator):
 *  - A *spending transaction* is a confirmed (not suggested) EXPENSE, or CASH_WITHDRAWAL when cash counts as spending,
 *    in the primary currency. Transfers, credit-card bill payments, income, refunds and foreign currencies are not.
 *  - *Spent* (net) = spending transactions − refunds and reversals, never below zero.
 *  - *Income* = INCOME transactions only (refunds, reversals and transfers are not income).
 *  - Dates are local dates in the user's time zone.
 *  - A month counts as *history* only if the ledger covers all of it (the first recorded transaction is on or before
 *    its 3rd day). Partial first months would understate the baseline.
 */

/** Overview figures for one month. */
data class MonthOverview(
    val spentMinor: Long,
    val incomeMinor: Long,
    /** Income − spent. Negative when more was spent than received. */
    val netSavingsMinor: Long,
    /** Net savings ÷ income × 100; null without income. */
    val savingsRatePercent: Int?,
    val dailyAverageMinor: Long,
    /** Days of the month counted (elapsed days for the current month). */
    val daysCounted: Int,
    val daysInMonth: Int,
    val budget: BudgetPace?,
)

/** Budget progress; only when a monthly budget is set. */
data class BudgetPace(
    val budgetMinor: Long,
    val spentMinor: Long,
    val usedPercent: Int,
    val daysRemaining: Int,
    /** Where spending would be if the budget were spent evenly through the month. */
    val evenPaceMinor: Long,
    /** Forecast month-end spend minus budget (positive = over); null for past months or without a forecast. */
    val projectedOverMinor: Long?,
)

/** How this month's spending so far compares with the same point of recent full months. */
data class SpendingPace(
    val spentSoFarMinor: Long,
    /** Average net spend by the same day of the month across [months] history months. */
    val usualByNowMinor: Long,
    /** (spent so far ÷ usual by now − 1) × 100. */
    val differencePercent: Int,
    val months: Int,
)

data class MonthForecast(
    val projectedMinor: Long,
    val spentSoFarMinor: Long,
    /** Estimated everyday spending per remaining day (excludes recurring charges and one-off large payments). */
    val everydayDailyMinor: Long,
    val remainingDays: Int,
    /** Recurring payments expected before the month ends that haven't been charged yet. */
    val recurringDueMinor: Long,
    val recurringDue: List<RecurringPattern>,
    /** Full months of history used (0 = this month's pace only). */
    val historyMonths: Int,
    val confidence: ConfidenceLevel,
)

data class Anomaly(
    val transaction: Transaction,
    /** What the amount is compared with: this merchant's usual amount, or the user's usual payment. */
    val basis: Basis,
    val typicalMinor: Long,
    /** amount ÷ typical, rounded to one decimal. */
    val ratio: Double,
) {
    enum class Basis { MERCHANT, ALL_PAYMENTS }
}

data class AnomalyResult(val anomalies: List<Anomaly>, val enoughHistory: Boolean)

data class CategoryChange(
    val categoryId: String,
    val currentMinor: Long,
    /** Average over [baselineMonths] months up to the same day of the month (or whole months for past months). */
    val baselineMinor: Long,
    val changePercent: Int,
    val baselineMonths: Int,
) {
    /** How much lower this month would be at the baseline average. Only meaningful when positive. */
    val excessMinor: Long get() = (currentMinor - baselineMinor).coerceAtLeast(0)
}

/**
 * Credit card bills paid in a cycle, and whether card purchases are being captured. Without captured purchases and
 * with bills not counted, card spending is missing from the totals.
 */
data class CardBills(
    val billsMinor: Long,
    val billCount: Int,
    /** Card purchases (credit card expenses) recorded in the 60 days up to the cycle's end or today. */
    val recentCardPurchases: Int,
    val countedAsSpending: Boolean,
) {
    /** Bills are excluded and no purchases are captured: the money is likely missing from spending. */
    val likelyMissing: Boolean get() = !countedAsSpending && recentCardPurchases == 0
}

data class SmallPurchases(val thresholdMinor: Long, val count: Int, val totalMinor: Long, val sharePercent: Int)

/** Spending transactions with fromMinor ≤ amount < toMinor (no upper bound when toMinor is null). */
data class AmountRange(val fromMinor: Long, val toMinor: Long?, val count: Int)

data class BehaviourPatterns(
    /** Average spend per calendar day for Monday..Sunday over [windowDays] days. */
    val weekdayAverages: List<Pair<DayOfWeek, Long>>,
    val busiestWeekday: Pair<DayOfWeek, Long>?,
    /** Day of the month with the highest average spend, when the window covers at least two months. */
    val busiestDayOfMonth: Pair<Int, Long>?,
    /** Category with the most spending transactions and how many. */
    val mostFrequentCategory: Pair<String, Int>?,
    val amountRanges: List<AmountRange>,
    val commonRange: AmountRange?,
    val windowDays: Int,
)

data class SpendingBehaviour(
    val weekdayTotalMinor: Long,
    val weekendTotalMinor: Long,
    val weekdayDays: Int,
    val weekendDays: Int,
    val weekdayPerDayMinor: Long,
    val weekendPerDayMinor: Long,
    /** (weekend per day ÷ weekday per day − 1) × 100; null when either side has no days or no weekday spending. */
    val weekendDifferencePercent: Int?,
    val transactionCount: Int,
    val transactionsPerDay: Double,
    val averageTransactionMinor: Long,
    val grossMinor: Long,
    val small: SmallPurchases,
    val patterns: BehaviourPatterns,
)

class SpendingAnalytics(private val zone: ZoneId = ZoneId.systemDefault()) {

    private fun date(t: Transaction): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    fun isSpending(t: Transaction, rules: SpendingRules): Boolean = rules.isSpending(t)

    private fun isRefund(t: Transaction, rules: SpendingRules): Boolean = rules.isRefund(t)

    /** Net spend (spending − refunds, floored at zero) between two dates inclusive. */
    private fun netSpent(txs: List<Transaction>, from: LocalDate, to: LocalDate, rules: SpendingRules): Long {
        var gross = 0L; var refunds = 0L
        for (t in txs) {
            val d = date(t)
            if (d < from || d > to) continue
            if (isSpending(t, rules)) gross += t.amountMinor else if (isRefund(t, rules)) refunds += t.amountMinor
        }
        return (gross - refunds).coerceAtLeast(0)
    }

    /** First local date the ledger covers (any transaction), or null when empty. */
    fun dataStart(txs: List<Transaction>): LocalDate? = txs.minOfOrNull { it.occurredAt }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

    /** Up to [max] full cycles before [cycle] that the ledger fully covers, most recent first. */
    fun historyCycles(txs: List<Transaction>, cycle: Cycle, calendar: CycleCalendar, max: Int = 3): List<Cycle> {
        val start = dataStart(txs) ?: return emptyList()
        val out = mutableListOf<Cycle>()
        var c = cycle
        repeat(max) { c = calendar.previous(c); if (!start.isAfter(c.start.plusDays(2))) out += c }
        return out
    }

    /** Calendar-month version of [historyCycles]. */
    fun historyMonths(txs: List<Transaction>, month: YearMonth, max: Int = 3): List<YearMonth> =
        historyCycles(txs, Cycle.of(month), CalendarMonths, max).map { YearMonth.from(it.start) }

    /** Days of [month] counted: elapsed days for the current month, all days for past months, 0 for future ones. */
    fun daysCounted(month: YearMonth, today: LocalDate): Int = Cycle.of(month).daysCounted(today)

    // ---------------------------------------------------------------------------------------------------------------
    // Overview, pace and forecast
    // ---------------------------------------------------------------------------------------------------------------

    fun overview(summary: PeriodSummary, month: YearMonth, today: LocalDate, budgetMinor: Long?, forecast: MonthForecast?): MonthOverview =
        overview(summary, Cycle.of(month), today, budgetMinor, forecast)

    fun overview(summary: PeriodSummary, cycle: Cycle, today: LocalDate, budgetMinor: Long?, forecast: MonthForecast?): MonthOverview {
        val days = cycle.daysCounted(today)
        val net = summary.incomeMinor - summary.spentMinor
        val isCurrent = today in cycle
        val budget = budgetMinor?.takeIf { it > 0 }?.let { b ->
            BudgetPace(
                budgetMinor = b,
                spentMinor = summary.spentMinor,
                usedPercent = ((summary.spentMinor.toDouble() / b) * 100).roundToInt(),
                daysRemaining = if (isCurrent) cycle.length - days else 0,
                evenPaceMinor = (b.toDouble() * days / cycle.length).roundToLong(),
                projectedOverMinor = if (isCurrent) forecast?.let { it.projectedMinor - b } else null,
            )
        }
        return MonthOverview(
            spentMinor = summary.spentMinor,
            incomeMinor = summary.incomeMinor,
            netSavingsMinor = net,
            savingsRatePercent = if (summary.incomeMinor > 0) ((net.toDouble() / summary.incomeMinor) * 100).roundToInt() else null,
            dailyAverageMinor = if (days > 0) summary.spentMinor / days else 0,
            daysCounted = days,
            daysInMonth = cycle.length,
            budget = budget,
        )
    }

    /** Current month only: spending so far versus the average of recent full months by the same day. */
    fun pace(txs: List<Transaction>, today: LocalDate, rules: SpendingRules, calendar: CycleCalendar = CalendarMonths): SpendingPace? {
        val cycle = calendar.cycleOf(today)
        val history = historyCycles(txs, cycle, calendar)
        if (history.isEmpty()) return null
        val day = cycle.daysCounted(today)
        val usual = history.map { c -> netSpent(txs, c.start, c.day(day), rules) }.average().roundToLong()
        if (usual <= 0) return null
        val now = netSpent(txs, cycle.start, today, rules)
        return SpendingPace(now, usual, (((now.toDouble() / usual) - 1) * 100).roundToInt(), history.size)
    }

    /**
     * Month-end estimate for the current month:
     *   spent so far (net) + everyday rate × remaining days + recurring payments still due.
     * The everyday rate excludes recurring charges and one-off large payments, and blends this month's everyday pace
     * with the everyday average of up to three full history months: weight d ÷ (d + 10) on this month after d days.
     * Without history it is this month's pace alone (low confidence in the first week).
     */
    fun forecast(
        txs: List<Transaction>, today: LocalDate, rules: SpendingRules, recurring: List<RecurringPattern>, calendar: CycleCalendar = CalendarMonths,
    ): MonthForecast? {
        val cycle = calendar.cycleOf(today)
        val d = cycle.daysCounted(today)
        val length = cycle.length
        val history = historyCycles(txs, cycle, calendar)
        if (history.isEmpty() && d < 3) return null

        val recurringIds = recurring.filter { it.cadence != null }.flatMap { it.transactionIds }.toSet()
        val oneOff = oneOffCutoff(txs, cycle.start, rules)
        fun everyday(from: LocalDate, to: LocalDate): Long = txs.filter {
            isSpending(it, rules) && it.id !in recurringIds && it.amountMinor <= oneOff && date(it) in from..to
        }.sumOf { it.amountMinor }

        val currentRate = everyday(cycle.start, today).toDouble() / d
        val historyRate = if (history.isEmpty()) null
        else history.sumOf { everyday(it.start, it.endInclusive) }.toDouble() / history.sumOf { it.length }
        val w = d.toDouble() / (d + 10)
        val rate = historyRate?.let { w * currentRate + (1 - w) * it } ?: currentRate

        val monthEnd = cycle.endInclusive
        val due = mutableListOf<RecurringPattern>()
        var dueMinor = 0L
        for (p in recurring) {
            val cadence = p.cadence ?: continue
            if (p.currency != rules.primaryCurrency) continue
            // Step by calendar periods from the last charge (a monthly charge on the 1st is next due on the 1st).
            fun step(d: LocalDate): LocalDate = when (cadence) {
                Cadence.WEEKLY -> d.plusWeeks(1)
                Cadence.MONTHLY -> d.plusMonths(1)
                Cadence.QUARTERLY -> d.plusMonths(3)
                Cadence.YEARLY -> d.plusYears(1)
            }
            var at = step(Instant.ofEpochMilli(p.lastChargedAt).atZone(zone).toLocalDate())
            if (at <= today) {
                // Expected earlier this month but not charged yet: still due. Older misses are not counted.
                if (at >= cycle.start) at = today.plusDays(1) else while (at <= today) at = step(at)
            }
            var n = 0
            while (at <= monthEnd) { n++; at = step(at) }
            if (n > 0) { due += p; dueMinor += p.typicalAmountMinor * n }
        }

        val spent = netSpent(txs, cycle.start, today, rules)
        val remaining = length - d
        val projected = spent + (rate * remaining).roundToLong() + dueMinor
        val confidence = when {
            history.size >= 3 && d >= 10 -> ConfidenceLevel.HIGH
            history.isEmpty() && d < 7 -> ConfidenceLevel.LOW
            else -> ConfidenceLevel.MEDIUM
        }
        return MonthForecast(projected, spent, rate.roundToLong(), remaining, dueMinor, due, history.size, confidence)
    }

    /** Payments above this count as one-off large payments: 3 × the 90th percentile of the past 90 days, at least ₹5,000. */
    private fun oneOffCutoff(txs: List<Transaction>, cycleStart: LocalDate, rules: SpendingRules): Long {
        val from = cycleStart.minusDays(90)
        val amounts = txs.filter { isSpending(it, rules) && date(it) >= from }.map { it.amountMinor }.sorted()
        if (amounts.size < 10) return Long.MAX_VALUE
        return maxOf(5_000_00L, 3 * amounts[(amounts.size * 0.9).toInt().coerceAtMost(amounts.lastIndex)])
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Unusual payments
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Payments in [month] that are unusually large for the user. Compared with history from the 12 months before the
     * month (needs 15+ spending transactions). Only payments of ₹1,000 or more are considered; merchants with a
     * recurring pattern are skipped.
     *  - With 3+ earlier payments at the same merchant: flagged when at least 3 × that merchant's median.
     *  - Otherwise: flagged when the log-amount is 3+ robust standard deviations above the user's median, at least
     *    5 × the median payment, and above the 95th percentile.
     */
    fun anomalies(txs: List<Transaction>, month: YearMonth, rules: SpendingRules, recurring: List<RecurringPattern>, limit: Int = 3): AnomalyResult =
        anomalies(txs, Cycle.of(month), rules, recurring, limit)

    fun anomalies(txs: List<Transaction>, cycle: Cycle, rules: SpendingRules, recurring: List<RecurringPattern>, limit: Int = 3): AnomalyResult {
        val start = cycle.start
        val history = txs.filter { isSpending(it, rules) && date(it) < start && date(it) >= start.minusMonths(12) }
        if (history.size < 15) return AnomalyResult(emptyList(), enoughHistory = false)
        val recurringKeys = recurring.filter { it.cadence != null }.map { it.merchantKey }.toSet()
        val logs = history.map { ln(it.amountMinor.toDouble()) }.sorted()
        val medLog = median(logs)
        val mad = median(logs.map { abs(it - medLog) }.sorted()).let { if (it < 1e-6) 0.5 else it }
        val sorted = history.map { it.amountMinor }.sorted()
        val p95 = sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.lastIndex)]
        val typical = exp(medLog).roundToLong()
        val byMerchant = history.filter { it.merchantKey != null }.groupBy { it.merchantKey!! }

        // Card bill payments (when counted) are lump sums of earlier purchases, never "unusual" purchases themselves.
        val found = txs.filter {
            isSpending(it, rules) && it.type != TransactionType.CREDIT_CARD_PAYMENT && date(it) in cycle && it.amountMinor >= 1_000_00 && it.merchantKey !in recurringKeys
        }
            .mapNotNull { t ->
                val own = t.merchantKey?.let { byMerchant[it] }
                if (own != null && own.size >= 3) {
                    val m = median(own.map { it.amountMinor.toDouble() }.sorted())
                    if (t.amountMinor >= 3 * m) Anomaly(t, Anomaly.Basis.MERCHANT, m.roundToLong(), round1(t.amountMinor / m)) else null
                } else {
                    val z = (ln(t.amountMinor.toDouble()) - medLog) / (1.4826 * mad)
                    if (z >= 3 && t.amountMinor >= 5 * typical && t.amountMinor > p95) {
                        Anomaly(t, Anomaly.Basis.ALL_PAYMENTS, typical, round1(t.amountMinor.toDouble() / typical))
                    } else null
                }
            }
            .sortedByDescending { it.transaction.amountMinor }
            .take(limit)
        return AnomalyResult(found, enoughHistory = true)
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Category changes
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Categories whose net spending in [month] is at least 30% and ₹1,000 above their average over up to three full
     * history months (2+ needed). For the current month both sides are cut at today's day of the month, so a
     * half-finished month is compared with half-months. Transfers, income and cash are left out.
     */
    fun categoryChanges(txs: List<Transaction>, month: YearMonth, today: LocalDate, rules: SpendingRules): List<CategoryChange> =
        categoryChanges(txs, Cycle.of(month), today, rules, CalendarMonths)

    fun categoryChanges(txs: List<Transaction>, cycle: Cycle, today: LocalDate, rules: SpendingRules, calendar: CycleCalendar): List<CategoryChange> {
        val history = historyCycles(txs, cycle, calendar)
        if (history.size < 2) return emptyList()
        // Same day of the cycle for the current cycle; whole cycles otherwise.
        val cut = if (today in cycle) cycle.daysCounted(today) else Int.MAX_VALUE
        fun byCategory(c: Cycle): Map<String, Long> {
            val to = c.day(minOf(cut, c.length))
            val out = HashMap<String, Long>()
            for (t in txs) {
                val d = date(t)
                if (d < c.start || d > to) continue
                when {
                    isSpending(t, rules) -> out.merge(rules.categoryOf(t), t.amountMinor, Long::plus)
                    isRefund(t, rules) -> out.merge(t.categoryId, -t.amountMinor, Long::plus)
                }
            }
            return out
        }
        val current = byCategory(cycle)
        val past = history.map(::byCategory)
        val excluded = setOf(CategoryIds.TRANSFERS, CategoryIds.INCOME, CategoryIds.CASH)
        return current.filter { it.key !in excluded && it.value > 0 }.mapNotNull { (cat, amount) ->
            val avg = past.map { (it[cat] ?: 0L).coerceAtLeast(0) }.average().roundToLong()
            if (avg <= 0) return@mapNotNull null
            val pct = (((amount.toDouble() / avg) - 1) * 100).roundToInt()
            if (pct >= 30 && amount - avg >= 1_000_00) CategoryChange(cat, amount, avg, pct, history.size) else null
        }.sortedByDescending { it.excessMinor }
    }

    /** Card bills paid in [cycle]; null when there were none. */
    fun cardBills(txs: List<Transaction>, cycle: Cycle, today: LocalDate, rules: SpendingRules): CardBills? {
        val bills = txs.filter {
            it.type == TransactionType.CREDIT_CARD_PAYMENT && it.reviewStatus.countsInTotals && it.currency == rules.primaryCurrency && date(it) in cycle
        }
        if (bills.isEmpty()) return null
        val end = minOf(cycle.endInclusive, today)
        val purchases = txs.count {
            it.type == TransactionType.EXPENSE && it.paymentMethod == com.pocketzero.domain.models.PaymentMethod.CREDIT_CARD &&
                it.reviewStatus.countsInTotals && date(it) in end.minusDays(59)..end
        }
        return CardBills(bills.sumOf { it.amountMinor }, bills.size, purchases, rules.countCardBills)
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Behaviour
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Behaviour for [month] (elapsed days only for the current month), from individual spending transactions (gross,
     * before refunds). Patterns use a trailing window of up to three months ending at the same day, starting no
     * earlier than the first recorded transaction. Null when the month has no spending days yet.
     */
    fun behaviour(txs: List<Transaction>, month: YearMonth, today: LocalDate, rules: SpendingRules, smallThresholdMinor: Long): SpendingBehaviour? =
        behaviour(txs, Cycle.of(month), today, rules, smallThresholdMinor)

    fun behaviour(txs: List<Transaction>, cycle: Cycle, today: LocalDate, rules: SpendingRules, smallThresholdMinor: Long): SpendingBehaviour? {
        val days = cycle.daysCounted(today)
        if (days <= 0) return null
        val from = cycle.start
        val to = cycle.day(days)
        val spend = txs.filter { isSpending(it, rules) && date(it) in from..to }
        var weekdayDays = 0; var weekendDays = 0
        generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.forEach { if (isWeekend(it)) weekendDays++ else weekdayDays++ }
        val weekend = spend.filter { isWeekend(date(it)) }.sumOf { it.amountMinor }
        val weekday = spend.sumOf { it.amountMinor } - weekend
        val weekdayPer = if (weekdayDays > 0) weekday / weekdayDays else 0
        val weekendPer = if (weekendDays > 0) weekend / weekendDays else 0
        val gross = weekday + weekend
        val small = spend.filter { it.amountMinor <= smallThresholdMinor }
        val smallTotal = small.sumOf { it.amountMinor }
        return SpendingBehaviour(
            weekdayTotalMinor = weekday,
            weekendTotalMinor = weekend,
            weekdayDays = weekdayDays,
            weekendDays = weekendDays,
            weekdayPerDayMinor = weekdayPer,
            weekendPerDayMinor = weekendPer,
            weekendDifferencePercent = if (weekdayPer > 0 && weekendDays > 0) (((weekendPer.toDouble() / weekdayPer) - 1) * 100).roundToInt() else null,
            transactionCount = spend.size,
            transactionsPerDay = spend.size.toDouble() / days,
            averageTransactionMinor = if (spend.isNotEmpty()) gross / spend.size else 0,
            grossMinor = gross,
            small = SmallPurchases(smallThresholdMinor, small.size, smallTotal, if (gross > 0) ((smallTotal.toDouble() / gross) * 100).roundToInt() else 0),
            patterns = patterns(txs, to, rules),
        )
    }

    private fun patterns(txs: List<Transaction>, end: LocalDate, rules: SpendingRules): BehaviourPatterns {
        val start = maxOf(end.minusMonths(3).plusDays(1), dataStart(txs) ?: end)
        val window = txs.filter { isSpending(it, rules) && date(it) in start..end }
        val dates = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.toList()
        val weekdayCounts = dates.groupingBy { it.dayOfWeek }.eachCount()
        val weekdaySums = window.groupBy { date(it).dayOfWeek }.mapValues { e -> e.value.sumOf { it.amountMinor } }
        val weekdayAverages = DayOfWeek.entries.map { d -> d to ((weekdaySums[d] ?: 0L) / (weekdayCounts[d] ?: 1).coerceAtLeast(1)) }
        val busiestWeekday = weekdayAverages.filter { it.second > 0 }.maxByOrNull { it.second }

        val busiestDay = if (dates.size >= 56) {
            val dayCounts = dates.groupingBy { it.dayOfMonth }.eachCount()
            window.groupBy { date(it).dayOfMonth }.mapValues { e -> e.value.sumOf { it.amountMinor } / (dayCounts[e.key] ?: 1) }
                .maxByOrNull { it.value }?.toPair()
        } else null

        val frequentCategory = window.groupingBy { it.categoryId }.eachCount().maxByOrNull { it.value }?.toPair()
        val ranges = RANGES.map { (lo, hi) -> AmountRange(lo, hi, window.count { it.amountMinor >= lo && (hi == null || it.amountMinor < hi) }) }
        return BehaviourPatterns(
            weekdayAverages = weekdayAverages,
            busiestWeekday = busiestWeekday,
            busiestDayOfMonth = busiestDay,
            mostFrequentCategory = frequentCategory,
            amountRanges = ranges,
            commonRange = ranges.filter { it.count > 0 }.maxByOrNull { it.count },
            windowDays = dates.size,
        )
    }

    private fun isWeekend(d: LocalDate) = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY

    companion object {
        val SMALL_THRESHOLDS = listOf(100_00L, 200_00L, 500_00L)

        private val RANGES: List<Pair<Long, Long?>> = listOf(
            0L to 100_00L, 100_00L to 500_00L, 500_00L to 1_000_00L, 1_000_00L to 5_000_00L, 5_000_00L to 20_000_00L, 20_000_00L to null,
        )

        fun median(sorted: List<Double>): Double = when {
            sorted.isEmpty() -> 0.0
            sorted.size % 2 == 1 -> sorted[sorted.size / 2]
            else -> (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        }

        private fun round1(v: Double) = (v * 10).roundToInt() / 10.0
    }
}

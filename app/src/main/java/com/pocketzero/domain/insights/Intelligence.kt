package com.pocketzero.domain.insights

import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.ConfidenceLevel
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.recurring.Cadence
import com.pocketzero.domain.recurring.RecurringPattern
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ---------------------------------------------------------------------------------------------------------------
// Merchants
// ---------------------------------------------------------------------------------------------------------------

data class MerchantStat(
    val key: String,
    val name: String,
    val amountMinor: Long,
    val count: Int,
    val largestMinor: Long,
    /** Average by the same point of the month over the history months; null without 2+ history months. */
    val usualMinor: Long?,
    /** (amount ÷ usual − 1) × 100 when [usualMinor] is known and above zero. */
    val changePercent: Int?,
)

data class MerchantInsights(
    val byAmount: List<MerchantStat>,
    val byCount: List<MerchantStat>,
    /** Share of the month's spending (gross) at the top five merchants by amount. */
    val topFiveSharePercent: Int,
    val merchantCount: Int,
    /** Merchants paid for the first time this month; only when the ledger reaches back 2+ months before it. */
    val firstTime: List<MerchantStat>?,
    /** Spending with no merchant name (e.g. cash or unnamed bank lines), so shares are honest. */
    val unnamedMinor: Long,
)

/** One cycle at a merchant; [month] is the month the cycle mostly covers, for labels. */
data class MerchantMonth(val month: YearMonth, val amountMinor: Long, val count: Int, val cycle: Cycle = Cycle.of(month))

data class MerchantDetail(
    val key: String,
    val name: String,
    val totalMinor: Long,
    val count: Int,
    val averageMinor: Long,
    val largest: Transaction?,
    val firstSeen: LocalDate?,
    val lastSeen: LocalDate?,
    /** The last six months, oldest first. */
    val months: List<MerchantMonth>,
    val thisMonthMinor: Long,
    val previousMonthMinor: Long,
    /** Average of the three months before this one (including months with nothing). */
    val threeMonthAverageMinor: Long,
    val categoryId: String?,
)

// ---------------------------------------------------------------------------------------------------------------
// Recurring payments
// ---------------------------------------------------------------------------------------------------------------

data class PriceChange(val fromMinor: Long, val toMinor: Long, val on: LocalDate) {
    val percent: Int get() = if (fromMinor == 0L) 0 else (((toMinor - fromMinor).toDouble() / fromMinor) * 100).roundToInt()
}

data class RecurringItem(
    val pattern: RecurringPattern,
    /** The amount to expect next: the latest charge when the price changed, otherwise the typical amount. */
    val expectedMinor: Long,
    val nextDate: LocalDate?,
    /** Expected cost per month: weekly × 52 ÷ 12, quarterly ÷ 3, yearly ÷ 12. Null for manual-only patterns. */
    val monthlyMinor: Long?,
    val yearlyMinor: Long?,
    val priceChange: PriceChange?,
    /** HIGH: 4+ charges, regular and stable; MEDIUM: 3+; LOW: two identical charges. Null when only marked by you. */
    val confidence: ConfidenceLevel?,
    /** You marked a payment from this merchant as recurring. */
    val confirmed: Boolean,
)

data class RecurringInsights(
    val items: List<RecurringItem>,
    /** Next 30 days, soonest first. */
    val upcoming: List<RecurringItem>,
    /** Sum of monthly equivalents of all recurring payments. */
    val monthlyCommitmentMinor: Long,
)

// ---------------------------------------------------------------------------------------------------------------
// Financial health
// ---------------------------------------------------------------------------------------------------------------

data class SplitAmount(val aMinor: Long, val bMinor: Long, val otherMinor: Long = 0) {
    val total get() = aMinor + bMinor + otherMinor
    fun percentA() = if (total > 0) ((aMinor.toDouble() / total) * 100).roundToInt() else 0
    fun percentB() = if (total > 0) ((bMinor.toDouble() / total) * 100).roundToInt() else 0
}

data class FinancialHealth(
    val savingsRatePercent: Int?,
    /** (Income − spent) ÷ income over the history months combined; null without income there. */
    val historySavingsRatePercent: Int?,
    val historyMonths: Int,
    /** Fixed (recurring payments) vs variable spending this month, gross. */
    val fixedVariable: SplitAmount,
    /** Essential vs discretionary by category; cash and uncategorised spending is "other". */
    val essentialDiscretionary: SplitAmount,
    val monthlyCommitmentMinor: Long,
    /** Average monthly net spend over the history months; null without history. */
    val averageMonthlySpendMinor: Long?,
    /** Savings you entered ÷ average monthly spend, one decimal; null when either is missing. */
    val emergencyMonths: Double?,
    val savingsEnteredMinor: Long?,
)

object EssentialCategories {
    /** Defaults; the user can change them. Cash and "others" stay unclassified. */
    val DEFAULT: Set<String> = setOf(
        CategoryIds.RENT, CategoryIds.BILLS, CategoryIds.GROCERIES, CategoryIds.HEALTHCARE, CategoryIds.EDUCATION,
        CategoryIds.TRANSPORT, CategoryIds.FUEL,
    )
    val UNCLASSIFIED: Set<String> = setOf(CategoryIds.CASH, CategoryIds.OTHERS, CategoryIds.TRANSFERS, CategoryIds.INCOME, CategoryIds.CARD_BILL)
}

class Intelligence(private val zone: ZoneId = ZoneId.systemDefault()) {
    private val analytics = SpendingAnalytics(zone)
    private fun date(t: Transaction): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    // ---- Merchants ---------------------------------------------------------------------------------------------

    /**
     * Merchants for [month] (elapsed days only for the current month), from spending transactions (gross).
     * "Usual" is the average over 2–3 full history months up to the same day of the month.
     */
    fun merchants(txs: List<Transaction>, month: YearMonth, today: LocalDate, rules: SpendingRules, limit: Int = 5): MerchantInsights =
        merchants(txs, Cycle.of(month), today, rules, CalendarMonths, limit)

    fun merchants(txs: List<Transaction>, cycle: Cycle, today: LocalDate, rules: SpendingRules, calendar: CycleCalendar, limit: Int = 5): MerchantInsights {
        val days = cycle.daysCounted(today)
        val cut = if (today in cycle) days else Int.MAX_VALUE
        fun inMonth(c: Cycle, t: Transaction): Boolean { val d = date(t); return d >= c.start && d <= c.day(minOf(cut, c.length)) }
        val spend = txs.filter { analytics.isSpending(it, rules) && days > 0 && inMonth(cycle, it) }
        val named = spend.filter { it.merchantKey != null }
        val history = analytics.historyCycles(txs, cycle, calendar)
        val usualByKey: Map<String, Long>? = if (history.size >= 2) {
            val sums = HashMap<String, Long>()
            for (m in history) txs.filter { analytics.isSpending(it, rules) && it.merchantKey != null && inMonth(m, it) }.forEach { sums.merge(it.merchantKey!!, it.amountMinor, Long::plus) }
            sums.mapValues { (it.value.toDouble() / history.size).roundToLong() }
        } else null

        val stats = named.groupBy { it.merchantKey!! }.map { (key, list) ->
            val amount = list.sumOf { it.amountMinor }
            val usual = usualByKey?.let { it[key] ?: 0L }
            MerchantStat(
                key = key, name = list.maxBy { it.occurredAt }.merchant ?: key, amountMinor = amount, count = list.size,
                largestMinor = list.maxOf { it.amountMinor }, usualMinor = usual,
                changePercent = usual?.takeIf { it > 0 }?.let { (((amount.toDouble() / it) - 1) * 100).roundToInt() },
            )
        }
        val gross = spend.sumOf { it.amountMinor }
        val byAmount = stats.sortedByDescending { it.amountMinor }
        val start = analytics.dataStart(txs)
        val firstTime = if (start != null && !start.isAfter(cycle.start.minusMonths(2))) {
            val seenBefore = txs.filter { analytics.isSpending(it, rules) && it.merchantKey != null && date(it) < cycle.start }.mapTo(HashSet()) { it.merchantKey!! }
            byAmount.filter { it.key !in seenBefore }
        } else null
        return MerchantInsights(
            byAmount = byAmount.take(limit),
            byCount = stats.sortedWith(compareByDescending<MerchantStat> { it.count }.thenByDescending { it.amountMinor }).take(limit),
            topFiveSharePercent = if (gross > 0) ((byAmount.take(5).sumOf { it.amountMinor }.toDouble() / gross) * 100).roundToInt() else 0,
            merchantCount = stats.size,
            firstTime = firstTime,
            unnamedMinor = spend.filter { it.merchantKey == null }.sumOf { it.amountMinor },
        )
    }

    /** Everything about one merchant from its spending transactions (refunds and income are not counted). */
    fun merchantDetail(txs: List<Transaction>, key: String, today: LocalDate, rules: SpendingRules, calendar: CycleCalendar = CalendarMonths): MerchantDetail? {
        val list = txs.filter { it.merchantKey == key && analytics.isSpending(it, rules) }.sortedBy { it.occurredAt }
        val any = txs.lastOrNull { it.merchantKey == key } ?: return null
        val now = calendar.cycleOf(today)
        val cycles = generateSequence(now) { calendar.previous(it) }.take(6).toList()
        fun monthSum(i: Int) = cycles[i].let { c -> list.filter { date(it) in c }.let { MerchantMonth(c.labelMonth, it.sumOf { t -> t.amountMinor }, it.size, c) } }
        return MerchantDetail(
            key = key, name = any.merchant ?: key, totalMinor = list.sumOf { it.amountMinor }, count = list.size,
            averageMinor = if (list.isNotEmpty()) list.sumOf { it.amountMinor } / list.size else 0,
            largest = list.maxByOrNull { it.amountMinor }, firstSeen = list.firstOrNull()?.let(::date), lastSeen = list.lastOrNull()?.let(::date),
            months = (5 downTo 0).map { monthSum(it) },
            thisMonthMinor = monthSum(0).amountMinor, previousMonthMinor = monthSum(1).amountMinor,
            threeMonthAverageMinor = ((1..3).sumOf { monthSum(it).amountMinor } / 3.0).roundToLong(),
            categoryId = list.lastOrNull()?.categoryId ?: any.categoryId,
        )
    }

    // ---- Recurring ---------------------------------------------------------------------------------------------

    /** Adds amounts, dates, costs, price changes and confidence to detected and marked recurring payments. */
    fun recurring(patterns: List<RecurringPattern>, txs: List<Transaction>, today: LocalDate, dismissed: Set<String>): RecurringInsights {
        val byId = txs.associateBy { it.id }
        val items = patterns.filter { key(it) !in dismissed }.map { p ->
            val charges = p.transactionIds.mapNotNull { byId[it] }.sortedBy { it.occurredAt }.distinctBy { date(it) }
            val last = charges.lastOrNull()
            val prev = charges.getOrNull(charges.size - 2)
            val change = if (last != null && prev != null && last.amountMinor != prev.amountMinor &&
                abs(last.amountMinor - prev.amountMinor) >= maxOf(100L, prev.amountMinor * 3 / 100)
            ) PriceChange(prev.amountMinor, last.amountMinor, date(last)) else null
            val expected = change?.toMinor ?: p.typicalAmountMinor
            val cadence = p.cadence
            val next = if (cadence != null && last != null) {
                var at = step(date(last), cadence)
                while (at < today) at = step(at, cadence)
                at
            } else null
            val monthly = cadence?.let { c ->
                when (c) {
                    Cadence.WEEKLY -> (expected * 52.0 / 12).roundToLong()
                    Cadence.MONTHLY -> expected
                    Cadence.QUARTERLY -> (expected / 3.0).roundToLong()
                    Cadence.YEARLY -> (expected / 12.0).roundToLong()
                }
            }
            RecurringItem(
                pattern = p, expectedMinor = expected, nextDate = next, monthlyMinor = monthly, yearlyMinor = monthly?.times(12),
                priceChange = change, confidence = cadence?.let { confidence(charges, it) }, confirmed = p.manuallyMarked,
            )
        }.sortedWith(compareBy<RecurringItem> { it.nextDate ?: LocalDate.MAX }.thenBy { it.pattern.merchant })
        return RecurringInsights(
            items = items,
            upcoming = items.filter { it.nextDate != null && !it.nextDate.isAfter(today.plusDays(30)) },
            monthlyCommitmentMinor = items.sumOf { it.monthlyMinor ?: 0L },
        )
    }

    private fun confidence(charges: List<Transaction>, cadence: Cadence): ConfidenceLevel {
        val intervals = charges.zipWithNext { a, b -> ChronoUnit.DAYS.between(date(a), date(b)).toInt() }
        val regular = intervals.all { it in cadence.minDays..cadence.maxDays }
        val amounts = charges.map { it.amountMinor }
        val median = amounts.sorted()[amounts.size / 2].toDouble()
        val stable = amounts.all { abs(it - median) <= median * 0.05 }
        return when {
            charges.size >= 4 && regular && stable -> ConfidenceLevel.HIGH
            charges.size >= 3 -> ConfidenceLevel.MEDIUM
            else -> ConfidenceLevel.LOW
        }
    }

    private fun step(d: LocalDate, c: Cadence): LocalDate = when (c) {
        Cadence.WEEKLY -> d.plusWeeks(1)
        Cadence.MONTHLY -> d.plusMonths(1)
        Cadence.QUARTERLY -> d.plusMonths(3)
        Cadence.YEARLY -> d.plusYears(1)
    }

    // ---- Financial health --------------------------------------------------------------------------------------

    /**
     * Health figures for [month]. Fixed spending is spending that belongs to a (not dismissed) recurring payment;
     * the rest is variable. Essential vs discretionary follows [essential] category ids; cash, "others", transfers
     * and income are unclassified. Both splits use gross spending (before refunds).
     */
    fun health(
        txs: List<Transaction>, month: YearMonth, today: LocalDate, rules: SpendingRules, summary: PeriodSummary,
        recurring: RecurringInsights, essential: Set<String>, savingsMinor: Long?,
    ): FinancialHealth = health(txs, Cycle.of(month), today, rules, summary, recurring, essential, savingsMinor, CalendarMonths)

    fun health(
        txs: List<Transaction>, cycle: Cycle, today: LocalDate, rules: SpendingRules, summary: PeriodSummary,
        recurring: RecurringInsights, essential: Set<String>, savingsMinor: Long?, calendar: CycleCalendar,
    ): FinancialHealth {
        val days = cycle.daysCounted(today)
        val spend = if (days <= 0) emptyList() else txs.filter { analytics.isSpending(it, rules) && date(it) >= cycle.start && date(it) <= cycle.day(days) }
        val fixedIds = recurring.items.filter { it.pattern.cadence != null || it.confirmed }.flatMap { it.pattern.transactionIds }.toSet()
        val fixed = spend.filter { it.id in fixedIds }.sumOf { it.amountMinor }
        val variable = spend.sumOf { it.amountMinor } - fixed
        var ess = 0L; var disc = 0L; var other = 0L
        for (t in spend) when (rules.categoryOf(t)) {
            in EssentialCategories.UNCLASSIFIED -> other += t.amountMinor
            in essential -> ess += t.amountMinor
            else -> disc += t.amountMinor
        }
        val history = analytics.historyCycles(txs, cycle, calendar)
        val calc = InsightsCalculator(zone)
        val past = history.map { calc.summarize(txs, it.start, it.endInclusive, rules) }
        val pastIncome = past.sumOf { it.incomeMinor }
        val pastSpent = past.sumOf { it.spentMinor }
        val avgSpend = if (past.isNotEmpty()) (pastSpent.toDouble() / past.size).roundToLong() else null
        return FinancialHealth(
            savingsRatePercent = if (summary.incomeMinor > 0) (((summary.incomeMinor - summary.spentMinor).toDouble() / summary.incomeMinor) * 100).roundToInt() else null,
            historySavingsRatePercent = if (pastIncome > 0) (((pastIncome - pastSpent).toDouble() / pastIncome) * 100).roundToInt() else null,
            historyMonths = history.size,
            fixedVariable = SplitAmount(fixed, variable),
            essentialDiscretionary = SplitAmount(ess, disc, other),
            monthlyCommitmentMinor = recurring.monthlyCommitmentMinor,
            averageMonthlySpendMinor = avgSpend,
            emergencyMonths = if (savingsMinor != null && avgSpend != null && avgSpend > 0) ((savingsMinor.toDouble() / avgSpend) * 10).roundToInt() / 10.0 else null,
            savingsEnteredMinor = savingsMinor,
        )
    }

    companion object {
        /** Identity used to remember dismissed recurring payments. */
        fun key(p: RecurringPattern) = "${p.merchantKey}|${p.currency}"
    }
}

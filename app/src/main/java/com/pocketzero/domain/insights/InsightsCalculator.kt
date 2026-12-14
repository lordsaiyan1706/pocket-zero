package com.pocketzero.domain.insights

import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.recurring.RecurringPattern
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

data class SpendingRules(
    val primaryCurrency: String = "INR",
    val countCashAsSpending: Boolean = true,
    /**
     * Count credit card bill payments as spending (for users whose card purchases aren't captured). Card purchases
     * and card refunds are then left out, so the same money is never counted twice.
     */
    val countCardBills: Boolean = false,
) {
    private fun cardSide(t: Transaction) = t.paymentMethod == PaymentMethod.CREDIT_CARD

    /** A spending transaction (before refunds), in the primary currency and confirmed. */
    fun isSpending(t: Transaction): Boolean = t.reviewStatus.countsInTotals && t.currency == primaryCurrency && when (t.type) {
        TransactionType.EXPENSE -> !(countCardBills && cardSide(t))
        TransactionType.CASH_WITHDRAWAL -> countCashAsSpending
        TransactionType.CREDIT_CARD_PAYMENT -> countCardBills
        else -> false
    }

    fun isRefund(t: Transaction): Boolean = t.reviewStatus.countsInTotals && t.currency == primaryCurrency &&
        (t.type == TransactionType.REFUND || t.type == TransactionType.REVERSAL) && !(countCardBills && cardSide(t))

    /** Category for breakdowns: card bill payments get their own. */
    fun categoryOf(t: Transaction): String = if (t.type == TransactionType.CREDIT_CARD_PAYMENT) CategoryIds.CARD_BILL else t.categoryId
}

data class CategoryAmount(val categoryId: String, val amountMinor: Long, val share: Float)
data class MerchantAmount(val name: String, val key: String, val amountMinor: Long, val count: Int)
data class DayAmount(val date: LocalDate, val amountMinor: Long)

data class PeriodSummary(
    val from: LocalDate,
    val toInclusive: LocalDate,
    /** Net spending: expenses (+ cash if enabled) minus refunds and reversals. Never negative. */
    val spentMinor: Long,
    val grossExpenseMinor: Long,
    val refundsMinor: Long,
    val incomeMinor: Long,
    val transfersMinor: Long,
    val byCategory: List<CategoryAmount>,
    val topMerchants: List<MerchantAmount>,
    val daily: List<DayAmount>,
    val dailyAverageMinor: Long,
    val highestDay: DayAmount?,
    val countedTransactions: Int,
    val foreignCurrencyExcluded: Int,
)

/**
 * All figures come from stored transactions only. Suggested (unconfirmed) entries, transfers, credit-card bill
 * payments and foreign-currency entries are excluded from spending.
 */
class InsightsCalculator(private val zone: ZoneId = ZoneId.systemDefault()) {

    private fun dateOf(t: Transaction): LocalDate = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()

    fun summarize(
        transactions: List<Transaction>,
        from: LocalDate,
        toInclusive: LocalDate,
        rules: SpendingRules,
        daysForAverage: Int = (toInclusive.toEpochDay() - from.toEpochDay() + 1).toInt(),
    ): PeriodSummary {
        val inRange = transactions.filter { it.reviewStatus.countsInTotals && dateOf(it) in from..toInclusive }
        val counted = inRange.filter { it.currency == rules.primaryCurrency }
        val foreign = inRange.size - counted.size

        var gross = 0L
        var refunds = 0L
        var income = 0L
        var transfers = 0L
        val byCategory = HashMap<String, Long>()
        val byMerchant = HashMap<String, Triple<String, Long, Int>>()
        val byDay = HashMap<LocalDate, Long>()

        for (t in counted) {
            when {
                rules.isSpending(t) -> {
                    gross += t.amountMinor
                    byCategory.merge(rules.categoryOf(t), t.amountMinor, Long::plus)
                    byDay.merge(dateOf(t), t.amountMinor, Long::plus)
                    val key = t.merchantKey ?: t.merchant?.lowercase()
                    if (key != null) {
                        val prev = byMerchant[key]
                        byMerchant[key] = Triple(t.merchant ?: key, (prev?.second ?: 0L) + t.amountMinor, (prev?.third ?: 0) + 1)
                    }
                }
                rules.isRefund(t) -> {
                    refunds += t.amountMinor
                    if (t.categoryId != CategoryIds.INCOME && t.categoryId != CategoryIds.TRANSFERS) {
                        byCategory.merge(t.categoryId, -t.amountMinor, Long::plus)
                    }
                }
                t.type == TransactionType.INCOME -> income += t.amountMinor
                t.type == TransactionType.TRANSFER || t.type == TransactionType.CREDIT_CARD_PAYMENT ||
                    t.type == TransactionType.CASH_WITHDRAWAL -> transfers += t.amountMinor
                else -> Unit
            }
        }
        val spent = (gross - refunds).coerceAtLeast(0)
        val categoryTotal = byCategory.values.filter { it > 0 }.sum().coerceAtLeast(1)
        val categories = byCategory.filter { it.value > 0 }
            .map { CategoryAmount(it.key, it.value, it.value.toFloat() / categoryTotal) }
            .sortedByDescending { it.amountMinor }
        val merchants = byMerchant.map { MerchantAmount(it.value.first, it.key, it.value.second, it.value.third) }
            .sortedByDescending { it.amountMinor }
            .take(10)
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(toInclusive) }
            .map { DayAmount(it, byDay[it] ?: 0L) }.toList()
        val highest = days.filter { it.amountMinor > 0 }.maxByOrNull { it.amountMinor }
        return PeriodSummary(
            from = from,
            toInclusive = toInclusive,
            spentMinor = spent,
            grossExpenseMinor = gross,
            refundsMinor = refunds,
            incomeMinor = income,
            transfersMinor = transfers,
            byCategory = categories,
            topMerchants = merchants,
            daily = days,
            dailyAverageMinor = if (daysForAverage > 0) spent / daysForAverage else 0,
            highestDay = highest,
            countedTransactions = counted.size,
            foreignCurrencyExcluded = foreign,
        )
    }

    /** Month summary; for the current month only the elapsed days count towards the daily average. */
    fun month(transactions: List<Transaction>, month: YearMonth, today: LocalDate, rules: SpendingRules): PeriodSummary {
        val end = month.atEndOfMonth()
        val elapsed = when {
            YearMonth.from(today) == month -> today.dayOfMonth
            today.isBefore(month.atDay(1)) -> 0
            else -> month.lengthOfMonth()
        }
        return summarize(transactions, month.atDay(1), end, rules, elapsed)
    }

    /** Summary of a cycle; for the current cycle only the elapsed days count towards the daily average. */
    fun cycle(transactions: List<Transaction>, cycle: Cycle, today: LocalDate, rules: SpendingRules): PeriodSummary =
        summarize(transactions, cycle.start, cycle.endInclusive, rules, cycle.daysCounted(today))

    /**
     * The cycle before [current], cut at the same day of the cycle when [current] is still running (a fair "so far"
     * comparison); the whole previous cycle otherwise.
     */
    fun previousCycleComparable(transactions: List<Transaction>, current: Cycle, calendar: CycleCalendar, today: LocalDate, rules: SpendingRules): PeriodSummary {
        val prev = calendar.previous(current)
        return if (today in current) summarize(transactions, prev.start, prev.day(current.daysCounted(today)), rules)
        else summarize(transactions, prev.start, prev.endInclusive, rules)
    }

    /** [count] cycles ending with [end], oldest first. */
    fun trendCycles(transactions: List<Transaction>, end: Cycle, calendar: CycleCalendar, count: Int, rules: SpendingRules): List<Pair<Cycle, PeriodSummary>> {
        val cycles = generateSequence(end) { calendar.previous(it) }.take(count).toList().reversed()
        return cycles.map { it to summarize(transactions, it.start, it.endInclusive, rules) }
    }

    /** Previous month cut at the same day-of-month, for a fair "so far" comparison. */
    fun previousMonthToDate(transactions: List<Transaction>, today: LocalDate, rules: SpendingRules): PeriodSummary {
        val prev = YearMonth.from(today).minusMonths(1)
        val endDay = minOf(today.dayOfMonth, prev.lengthOfMonth())
        return summarize(transactions, prev.atDay(1), prev.atDay(endDay), rules)
    }

    fun trend(transactions: List<Transaction>, endMonth: YearMonth, months: Int, rules: SpendingRules): List<Pair<YearMonth, PeriodSummary>> =
        (months - 1 downTo 0).map { offset ->
            val m = endMonth.minusMonths(offset.toLong())
            m to summarize(transactions, m.atDay(1), m.atEndOfMonth(), rules)
        }

    /** Plain factual observations. No financial advice. */
    fun observations(
        current: PeriodSummary,
        previousComparable: PeriodSummary,
        recurring: List<RecurringPattern>,
        categoryNames: Map<String, String>,
        monthStart: Long,
        /** Leave out the overall change (when a pace comparison is already shown). */
        includeTotalChange: Boolean = true,
        /** Categories already reported against a longer baseline; their month-to-month line is left out. */
        skipCategories: Set<String> = emptySet(),
    ): List<String> {
        val out = mutableListOf<String>()
        if (includeTotalChange && previousComparable.spentMinor > 0 && current.spentMinor > 0) {
            val pct = percentChange(previousComparable.spentMinor, current.spentMinor)
            if (abs(pct) >= 5) out += "You've spent ${abs(pct)}% ${if (pct > 0) "more" else "less"} than this point last month."
        }
        val prevByCat = previousComparable.byCategory.associateBy { it.categoryId }
        current.byCategory.take(5).forEach { c ->
            if (c.categoryId in skipCategories) return@forEach
            val prev = prevByCat[c.categoryId] ?: return@forEach
            if (prev.amountMinor < 50_000 && c.amountMinor < 50_000) return@forEach // ignore tiny categories (< 500)
            val pct = percentChange(prev.amountMinor, c.amountMinor)
            if (abs(pct) >= 15) {
                val name = categoryNames[c.categoryId] ?: c.categoryId
                out += "You spent ${abs(pct)}% ${if (pct > 0) "more" else "less"} on ${name.lowercase()} this month."
            }
        }
        current.byCategory.firstOrNull()?.let { top ->
            out += "Your highest spending category is ${categoryNames[top.categoryId] ?: top.categoryId}."
        }
        recurring.filter { it.cadence != null && it.lastChargedAt >= monthStart && it.occurrences >= 2 }
            .take(3)
            .forEach { out += "${it.merchant} was charged again this month." }
        return out
    }

    companion object {
        fun percentChange(previous: Long, current: Long): Int =
            if (previous == 0L) 0 else (((current - previous).toDouble() / previous) * 100).roundToInt()
    }
}

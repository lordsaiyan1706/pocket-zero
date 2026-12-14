package com.pocketzero.domain.insights

import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * A spending cycle: the user's "month". By default a calendar month; it can instead run from a fixed day (e.g. the
 * 28th to the 27th) or from one salary credit to the next.
 */
data class Cycle(val start: LocalDate, val endInclusive: LocalDate) {
    val length: Int get() = (endInclusive.toEpochDay() - start.toEpochDay() + 1).toInt()

    operator fun contains(d: LocalDate): Boolean = !d.isBefore(start) && !d.isAfter(endInclusive)

    /** The n-th day of the cycle (1-based), kept within the cycle. */
    fun day(n: Int): LocalDate = start.plusDays((n - 1).toLong().coerceIn(0, length - 1L))

    /** Days counted so far: elapsed days while [today] is inside, all days once past, none before it starts. */
    fun daysCounted(today: LocalDate): Int = when {
        today in this -> (today.toEpochDay() - start.toEpochDay() + 1).toInt()
        today.isBefore(start) -> 0
        else -> length
    }

    val isCalendarMonth: Boolean get() = start.dayOfMonth == 1 && endInclusive == YearMonth.from(start).atEndOfMonth()

    /** The month the cycle mostly covers (its middle day), for short labels such as "DEC". */
    val labelMonth: YearMonth get() = YearMonth.from(start.plusDays(length / 2L))

    companion object {
        fun of(month: YearMonth) = Cycle(month.atDay(1), month.atEndOfMonth())
    }
}

/** Says which cycle any date belongs to. */
interface CycleCalendar {
    fun cycleOf(date: LocalDate): Cycle

    fun previous(c: Cycle, n: Int = 1): Cycle {
        var x = c
        repeat(n) { x = cycleOf(x.start.minusDays(1)) }
        return x
    }

    fun next(c: Cycle): Cycle = cycleOf(c.endInclusive.plusDays(1))
}

/**
 * Cycles that start on the same day every month. Day 1 gives calendar months. A start day the month doesn't have
 * (29–31) falls on its last day, e.g. starting on the 31st gives 28 Feb – 30 Mar, 31 Mar – 29 Apr.
 */
open class FixedDayCycles(val startDay: Int) : CycleCalendar {
    init { require(startDay in 1..31) }

    private fun startIn(m: YearMonth): LocalDate = m.atDay(minOf(startDay, m.lengthOfMonth()))

    override fun cycleOf(date: LocalDate): Cycle {
        var start = startIn(YearMonth.from(date))
        if (date.isBefore(start)) start = startIn(YearMonth.from(date).minusMonths(1))
        val end = startIn(YearMonth.from(start).plusMonths(1)).minusDays(1)
        return Cycle(start, end)
    }
}

object CalendarMonths : FixedDayCycles(1)

/**
 * Cycles that start the day a salary is credited. Credits within 10 days of the previous one belong to the same cycle
 * (e.g. a bonus). Before the first known salary, and across gaps of more than 45 days (a missed or unrecorded
 * salary), cycles follow [fallbackDay]. The cycle after the latest salary is expected to end the day before the same
 * date next month; if the salary is late, it stays open until [today].
 */
class SalaryCycles(salaryDates: List<LocalDate>, fallbackDay: Int, private val today: LocalDate) : CycleCalendar {
    private val fallback = FixedDayCycles(fallbackDay)
    val boundaries: List<LocalDate> = salaryDates.sorted().distinct().fold(mutableListOf()) { acc, d ->
        if (acc.isEmpty() || ChronoUnit.DAYS.between(acc.last(), d) > 10) acc += d
        acc
    }

    override fun cycleOf(date: LocalDate): Cycle {
        if (boundaries.isEmpty()) return fallback.cycleOf(date)
        val first = boundaries.first()
        if (date.isBefore(first)) {
            val f = fallback.cycleOf(date)
            return Cycle(f.start, minOf(f.endInclusive, first.minusDays(1)))
        }
        val i = boundaries.indexOfLast { !it.isAfter(date) }
        val start = boundaries[i]
        val nextSalary = boundaries.getOrNull(i + 1)
        if (nextSalary != null) {
            if (ChronoUnit.DAYS.between(start, nextSalary) <= 45) return Cycle(start, nextSalary.minusDays(1))
            return clip(fallback.cycleOf(date), start, nextSalary.minusDays(1))
        }
        val expectedEnd = start.plusMonths(1).minusDays(1)
        val end = if (today.isAfter(expectedEnd) && !date.isAfter(today) && ChronoUnit.DAYS.between(start, today) <= 45) today else expectedEnd
        if (!date.isAfter(end)) return Cycle(start, end)
        return clip(fallback.cycleOf(date), end.plusDays(1), LocalDate.MAX)
    }

    private fun clip(c: Cycle, from: LocalDate, to: LocalDate) = Cycle(maxOf(c.start, from), minOf(c.endInclusive, to))
}

enum class CycleMode { CALENDAR, FIXED_DAY, SALARY }

object Cycles {
    /** Builds the user's calendar. Salary dates are confirmed INCOME credits from [salaryKey] (a merchant key). */
    fun calendar(mode: CycleMode, startDay: Int, salaryKey: String?, txs: List<Transaction>, today: LocalDate, zone: ZoneId): CycleCalendar = when (mode) {
        CycleMode.CALENDAR -> CalendarMonths
        CycleMode.FIXED_DAY -> FixedDayCycles(startDay.coerceIn(1, 31))
        CycleMode.SALARY -> SalaryCycles(salaryDates(txs, salaryKey, zone), startDay.coerceIn(1, 31), today)
    }

    fun salaryDates(txs: List<Transaction>, salaryKey: String?, zone: ZoneId): List<LocalDate> =
        if (salaryKey == null) emptyList()
        else txs.filter { it.type == TransactionType.INCOME && it.reviewStatus.countsInTotals && it.merchantKey == salaryKey }
            .map { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }

    data class IncomeSource(val key: String, val name: String, val count: Int, val typicalMinor: Long, val typicalDay: Int)

    /** Income payers from the history, most regular first: candidates for "my salary". */
    fun incomeSources(txs: List<Transaction>, zone: ZoneId): List<IncomeSource> =
        txs.filter { it.type == TransactionType.INCOME && it.reviewStatus.countsInTotals && it.merchantKey != null }
            .groupBy { it.merchantKey!! }
            .map { (key, list) ->
                val amounts = list.map { it.amountMinor }.sorted()
                val days = list.map { Instant.ofEpochMilli(it.occurredAt).atZone(zone).dayOfMonth }.sorted()
                IncomeSource(key, list.maxBy { it.occurredAt }.merchant ?: key, list.size, amounts[amounts.size / 2], days[days.size / 2])
            }
            .sortedWith(compareByDescending<IncomeSource> { it.count }.thenByDescending { it.typicalMinor })
}

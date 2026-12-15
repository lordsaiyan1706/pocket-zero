package com.pocketzero.domain.insights

import java.time.DayOfWeek
import java.time.LocalDate

/** One day of the spending calendar. */
data class CalendarDay(
    val date: LocalDate,
    /** Spending that day (before refunds), as counted in the cycle's totals. */
    val spentMinor: Long,
    /** 0 for no spending; 1–4 by how the day ranks among the cycle's spending days. */
    val level: Int,
    val isToday: Boolean,
    val isFuture: Boolean,
    val isHighest: Boolean,
)

/**
 * The cycle laid out as weeks. A cycle that starts mid-month (the 28th, or a salary day) is shown as it runs, so the
 * grid can span two calendar months; days outside the cycle are null.
 */
data class SpendingCalendar(
    val firstDayOfWeek: DayOfWeek,
    val weeks: List<List<CalendarDay?>>,
    /** Days so far with no spending. Future days are not counted. */
    val noSpendDays: Int,
    val spendDays: Int,
    /** Longest run of no-spend days so far. */
    val longestNoSpendRun: Int,
) {
    val days: List<CalendarDay> get() = weeks.flatten().filterNotNull()
}

object SpendingCalendars {
    const val LEVELS = 4

    fun build(daily: List<DayAmount>, cycle: Cycle, today: LocalDate, firstDayOfWeek: DayOfWeek): SpendingCalendar {
        val byDate = daily.associate { it.date to it.amountMinor }
        val dates = generateSequence(cycle.start) { it.plusDays(1) }.takeWhile { !it.isAfter(cycle.endInclusive) }.toList()
        val spent = dates.filter { !it.isAfter(today) }.map { byDate[it] ?: 0L }
        val nonZero = spent.filter { it > 0 }.sorted()
        val highest = nonZero.lastOrNull()

        // Levels by rank, so one large day doesn't wash out the rest; ties share a level.
        fun level(v: Long): Int = when {
            v <= 0 -> 0
            nonZero.size < LEVELS -> ((v * LEVELS + highest!! - 1) / highest).toInt().coerceIn(1, LEVELS)
            // Rank spread evenly from 1 (lowest day) to 4 (highest), rounded.
            else -> 1 + ((LEVELS - 1) * nonZero.count { it < v } + (nonZero.size - 1) / 2) / (nonZero.size - 1)
        }

        val days = dates.map { d ->
            val v = if (d.isAfter(today)) 0L else byDate[d] ?: 0L
            CalendarDay(d, v, level(v), d == today, d.isAfter(today), highest != null && v == highest)
        }
        val lead = (days.first().date.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
        val cells: List<CalendarDay?> = List(lead) { null } + days
        val weeks = cells.chunked(7).map { w -> w + List(7 - w.size) { null } }

        var run = 0
        var longest = 0
        days.filter { !it.isFuture }.forEach { if (it.spentMinor == 0L) { run++; longest = maxOf(longest, run) } else run = 0 }
        return SpendingCalendar(
            firstDayOfWeek = firstDayOfWeek,
            weeks = weeks,
            noSpendDays = spent.count { it == 0L },
            spendDays = nonZero.size,
            longestNoSpendRun = longest,
        )
    }
}

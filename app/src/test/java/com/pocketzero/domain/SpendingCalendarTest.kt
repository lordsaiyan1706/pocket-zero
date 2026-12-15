package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.insights.Cycle
import com.pocketzero.domain.insights.DayAmount
import com.pocketzero.domain.insights.SpendingCalendars
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class SpendingCalendarTest {
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    @Test fun `a cycle from the 28th is laid out as it runs, across two months`() {
        val cycle = Cycle(d(11, 28), d(12, 27))
        val cal = SpendingCalendars.build(emptyList(), cycle, d(12, 18), DayOfWeek.MONDAY)
        // 28 Nov 2026 is a Saturday: five empty cells before it in a Monday-first week.
        assertThat(cal.weeks.first().take(5).all { it == null }).isTrue()
        assertThat(cal.weeks.first()[5]!!.date).isEqualTo(d(11, 28))
        assertThat(cal.days).hasSize(30)
        assertThat(cal.weeks.all { it.size == 7 }).isTrue()
        // Sunday-first weeks shift by one.
        val sunday = SpendingCalendars.build(emptyList(), cycle, d(12, 18), DayOfWeek.SUNDAY)
        assertThat(sunday.weeks.first().indexOfFirst { it != null }).isEqualTo(6)
    }

    @Test fun `levels rank days so one big purchase doesn't wash out the rest`() {
        val cycle = Cycle.of(java.time.YearMonth.of(2026, 12))
        val daily = listOf(1 to 100_00L, 2 to 200_00L, 3 to 300_00L, 4 to 400_00L, 5 to 42_000_00L, 6 to 0L).map { DayAmount(d(12, it.first), it.second) }
        val cal = SpendingCalendars.build(daily, cycle, d(12, 6), DayOfWeek.MONDAY)
        val byDay = cal.days.associateBy { it.date.dayOfMonth }
        assertThat(byDay.getValue(1).level).isEqualTo(1)
        assertThat(byDay.getValue(2).level).isEqualTo(2)
        assertThat(byDay.getValue(4).level).isEqualTo(3)
        assertThat(byDay.getValue(5).level).isEqualTo(4)
        assertThat(byDay.getValue(5).isHighest).isTrue()
        assertThat(byDay.getValue(6).level).isEqualTo(0)
        assertThat(byDay.getValue(6).isToday).isTrue()
    }

    @Test fun `days ahead are blank and not counted as no-spend days`() {
        val cycle = Cycle.of(java.time.YearMonth.of(2026, 12))
        val daily = listOf(DayAmount(d(12, 1), 50_00), DayAmount(d(12, 4), 70_00), DayAmount(d(12, 20), 999_00))
        val cal = SpendingCalendars.build(daily, cycle, d(12, 10), DayOfWeek.MONDAY)
        assertThat(cal.noSpendDays).isEqualTo(8) // 2, 3, 5–10
        assertThat(cal.spendDays).isEqualTo(2)
        assertThat(cal.longestNoSpendRun).isEqualTo(6)
        val later = cal.days.first { it.date == d(12, 20) }
        assertThat(later.isFuture).isTrue()
        assertThat(later.spentMinor).isEqualTo(0) // a future-dated entry isn't shown ahead of time
    }
}

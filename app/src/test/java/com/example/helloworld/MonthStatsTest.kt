package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** LNS days come from column AD ("LNS"). */
class MonthStatsTest {

    private fun day(dayOfMonth: Int, month: Int = 11, lns: Boolean = false) = DayRecord(
        date = LocalDate.of(2026, month, dayOfMonth),
        wakeUp = null, sleep = null, officeIn = null, officeOut = null,
        lunchFrom = null, lunchTo = null, snacksFrom = null, snacksTo = null,
        cycling = false, book = false, lns = lns,
    )

    @Test
    fun lnsDaysAreCountedForTheMonth() {
        val records = listOf(
            day(31, month = 10, lns = true),
            day(5, lns = true),
            day(9),
            day(10),
        )
        val stats = MonthStats(YearMonth.of(2026, 11), records, today = LocalDate.of(2026, 11, 10))

        assertEquals(1, stats.lnsDays)
        assertEquals(LocalDate.of(2026, 11, 5), stats.lastLnsDay)
        assertEquals(5L, stats.daysSinceLastLns)
    }

    @Test
    fun longestRunWithoutLns() {
        // November: LNS on the 2nd and 7th; today is the 10th.
        val records = listOf(day(31, month = 10, lns = true), day(2, lns = true), day(7, lns = true)) +
            listOf(1, 3, 4, 5, 6, 8, 9, 10).map { day(it) }
        val stats = MonthStats(YearMonth.of(2026, 11), records, today = LocalDate.of(2026, 11, 10))

        val month = stats.longestWithoutLnsInMonth!!
        assertEquals(DayRun(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 6)), month)
        assertEquals(4, month.days)
        assertEquals("3–6 Nov", formatRun(month))

        // For the year, days before 31 Oct have no LNS here, so that's the longest run.
        val year = stats.longestWithoutLnsInYear!!
        assertEquals(LocalDate.of(2026, 1, 1), year.start)
        assertEquals(LocalDate.of(2026, 10, 30), year.end)
        assertEquals("1 Jan – 30 Oct", formatRun(year))
    }

    @Test
    fun aMonthInTheFutureHasNoRun() {
        val stats = MonthStats(YearMonth.of(2026, 12), listOf(day(9)), today = LocalDate.of(2026, 11, 10))
        assertEquals(null, stats.longestWithoutLnsInMonth)
    }

    @Test
    fun octoberHasItsOwnCounts() {
        val records = listOf(day(31, month = 10, lns = true), day(9))
        val stats = MonthStats(YearMonth.of(2026, 10), records, today = LocalDate.of(2026, 11, 10))
        assertEquals(1, stats.lnsDays)
    }
}

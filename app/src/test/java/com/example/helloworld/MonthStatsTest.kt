package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Happy days now come from column AC ("M") and SE days from column AD ("SE"). */
class MonthStatsTest {

    private fun day(dayOfMonth: Int, month: Int = 11, happy: Boolean = false, se: Boolean = false) = DayRecord(
        date = LocalDate.of(2026, month, dayOfMonth),
        wakeUp = null, sleep = null, officeIn = null, officeOut = null,
        lunchFrom = null, lunchTo = null, snacksFrom = null, snacksTo = null,
        cycling = false, book = false, happy = happy, se = se,
    )

    @Test
    fun happyAndSeDaysAreCountedFromTheirOwnColumns() {
        val records = listOf(
            day(31, month = 10, happy = true),
            day(5, happy = true, se = true), // both: 😃❄️ in the calendar
            day(9, se = true),
            day(10),
        )
        val stats = MonthStats(YearMonth.of(2026, 11), records, today = LocalDate.of(2026, 11, 10))

        assertEquals(1, stats.happyDays)
        assertEquals(2, stats.seDays)
        assertEquals(2, stats.yearSeDays)
        assertEquals(LocalDate.of(2026, 11, 5), stats.lastHappyDay)
        assertEquals(5L, stats.daysSinceLastHappy)
    }

    @Test
    fun longestRunWithoutAHappyDay() {
        // November: happy on the 2nd and 7th; today is the 10th.
        val records = listOf(day(31, month = 10, happy = true), day(2, happy = true), day(7, happy = true)) +
            listOf(1, 3, 4, 5, 6, 8, 9, 10).map { day(it) }
        val stats = MonthStats(YearMonth.of(2026, 11), records, today = LocalDate.of(2026, 11, 10))

        val month = stats.longestNonHappyInMonth!!
        assertEquals(DayRun(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 6)), month)
        assertEquals(4, month.days)
        assertEquals("3–6 Nov", formatRun(month))

        // For the year, days before 31 Oct have no happy day here, so that's the longest run.
        val year = stats.longestNonHappyInYear!!
        assertEquals(LocalDate.of(2026, 1, 1), year.start)
        assertEquals(LocalDate.of(2026, 10, 30), year.end)
        assertEquals("1 Jan – 30 Oct", formatRun(year))
    }

    @Test
    fun aMonthInTheFutureHasNoRun() {
        val stats = MonthStats(YearMonth.of(2026, 12), listOf(day(9, se = true)), today = LocalDate.of(2026, 11, 10))
        assertEquals(null, stats.longestNonHappyInMonth)
    }

    @Test
    fun octoberHasItsOwnCounts() {
        val records = listOf(day(31, month = 10, happy = true), day(9, se = true))
        val stats = MonthStats(YearMonth.of(2026, 10), records, today = LocalDate.of(2026, 11, 10))
        assertEquals(1, stats.happyDays)
        assertEquals(0, stats.seDays)
        assertEquals(1, stats.yearSeDays) // the year total doesn't depend on the month
    }
}

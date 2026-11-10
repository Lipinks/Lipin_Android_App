package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** The widget's "Days without 😃" bar. */
class NonHappyStreakTest {

    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth)

    /** 😃 on 1 Jan, 13 Jan (11 days without in between) and 31 Oct. */
    private val happy = setOf(day(1, 1), day(1, 13), day(10, 31))

    @Test
    fun currentRunCountsUpToTodayAgainstTheLongestEarlierRun() {
        // 1 Nov to 10 Nov is 10 days. The longest earlier run is 14 Jan to 30 Oct.
        val streak = NonHappyStreak.of(happy, day(11, 10))
        assertEquals(10, streak.current)
        assertEquals(290, streak.longest)
        assertFalse(streak.isRecord)
        assertEquals(10f / 290, streak.progress, 0.0001f)
    }

    @Test
    fun barIsTenOfElevenThenTieThenTrophy() {
        // 2 Jan to 12 Jan is 11 days; then the run from 14 Jan grows.
        val early = setOf(day(1, 1), day(1, 13))
        val ten = NonHappyStreak.of(early, day(1, 23))
        assertEquals(NonHappyStreak(current = 10, longest = 11), ten)
        assertEquals(10f / 11, ten.progress, 0.0001f)

        val tie = NonHappyStreak.of(early, day(1, 24))
        assertTrue(tie.isTie)
        assertFalse(tie.isRecord)
        assertEquals(1f, tie.progress, 0.0001f)

        val record = NonHappyStreak.of(early, day(1, 25))
        assertEquals(12, record.current)
        assertTrue(record.isRecord)
        assertEquals(1f, record.progress, 0.0001f)
    }

    @Test
    fun tickingTodayResetsTheRun() {
        val streak = NonHappyStreak.of(happy + day(11, 10), day(11, 10))
        assertEquals(0, streak.current)
        assertEquals(0f, streak.progress, 0.0001f)
        assertFalse(streak.isTie)
        assertFalse(streak.isRecord)
    }

    @Test
    fun matchesTheAnalyticsNumbers() {
        val today = day(11, 10)
        val records = (0..313L).map { offset ->
            val date = SheetConfig.FIRST_DAY.plusDays(offset)
            DayRecord(
                date, null, null, null, null, null, null, null, null,
                cycling = false, book = false, happy = date in happy, se = false,
            )
        }
        val stats = MonthStats(YearMonth.of(2026, 11), records, today)
        val streak = NonHappyStreak.of(happy, today)
        assertEquals(stats.daysSinceLastHappy, streak.current.toLong())
        assertEquals(stats.longestNonHappyInYear?.days, maxOf(streak.current, streak.longest))
    }

    @Test
    fun laterDaysAddOneEachWithoutGoingPast2026() {
        val streak = NonHappyStreak(current = 10, longest = 11)
        assertEquals(streak, streak.on(day(11, 10), day(11, 10)))
        assertEquals(NonHappyStreak(current = 12, longest = 11), streak.on(day(11, 10), day(11, 12)))
        // A run worked out on a 😃 day starts again the next day.
        assertEquals(1, NonHappyStreak(0, 11).on(day(11, 10), day(11, 11)).current)
        assertEquals(10 + 51, streak.on(day(11, 10), LocalDate.of(2027, 1, 5)).current)
    }
}

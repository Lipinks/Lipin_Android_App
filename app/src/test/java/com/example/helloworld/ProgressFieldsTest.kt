package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** What the Daily entry progress bar counts. */
class ProgressFieldsTest {

    @Test
    fun weekendsCountOnlyWakeUpAndSleep() {
        val saturday = LocalDate.of(2026, 11, 28)
        val sunday = LocalDate.of(2026, 11, 29)
        assertEquals(listOf(RoutineField.WAKE_UP, RoutineField.SLEEP), DayEntry.progressFields(saturday))
        assertEquals(listOf(RoutineField.WAKE_UP, RoutineField.SLEEP), DayEntry.progressFields(sunday))
    }

    @Test
    fun weekdaysStillCountTwelve() {
        assertEquals(12, DayEntry.progressFields(LocalDate.of(2026, 11, 30)).size)
    }
}

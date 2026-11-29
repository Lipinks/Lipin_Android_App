package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** What the Daily entry progress bar counts. */
class ProgressFieldsTest {

    @Test
    fun weekendsCountWakeUpHomeOutfitAndSleep() {
        val weekend = listOf(RoutineField.WAKE_UP, RoutineField.T_SHIRT, RoutineField.SHORTS, RoutineField.SLEEP)
        assertEquals(weekend, DayEntry.progressFields(LocalDate.of(2026, 11, 28)))
        assertEquals(weekend, DayEntry.progressFields(LocalDate.of(2026, 11, 29)))
    }

    @Test
    fun weekdaysCountFourteenIncludingTShirtAndShorts() {
        val monday = DayEntry.progressFields(LocalDate.of(2026, 11, 30))
        assertEquals(14, monday.size)
        assertTrue(monday.containsAll(listOf(RoutineField.SHIRT, RoutineField.PANT, RoutineField.T_SHIRT, RoutineField.SHORTS)))
    }

    @Test
    fun aDayIsCompleteOnlyWithTShirtAndShorts() {
        val sunday = LocalDate.of(2026, 11, 29)
        val fields = DayEntry.progressFields(sunday)
        val entry = DayEntry()
            .withTime(RoutineField.WAKE_UP, java.time.LocalTime.of(6, 30))
            .withTime(RoutineField.SLEEP, java.time.LocalTime.of(22, 30))
            .withText(RoutineField.T_SHIRT, "Orange")
        assertEquals(3, entry.filledCount(fields))
        assertEquals(4, entry.withText(RoutineField.SHORTS, "Grey - Checked").filledCount(fields))
    }
}

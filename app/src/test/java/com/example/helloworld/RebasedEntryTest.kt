package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

/** Unsaved edits stay when newer values arrive from the sheet. */
class RebasedEntryTest {
    private val before = DayEntry()
        .withTime(RoutineField.WAKE_UP, LocalTime.of(7, 0))
        .withText(RoutineField.SHIRT, "Navy")
        .withCheck(RoutineField.BOOK, true)

    @Test
    fun withoutEditsTheSheetWins() {
        val fresh = before.withTime(RoutineField.SLEEP, LocalTime.of(23, 0)).withText(RoutineField.SHIRT, "White")
        assertEquals(fresh, before.rebasedOn(before, fresh))
    }

    @Test
    fun editsStayOnTopOfNewerValues() {
        val edited = before
            .withTime(RoutineField.OFFICE_IN, LocalTime.of(9, 30))
            .withCheck(RoutineField.BOOK, false)
            .withText(RoutineField.REMARKS, "Long day")
        // Meanwhile the widget filled in Sleep, and the shirt was changed in the sheet.
        val fresh = before.withTime(RoutineField.SLEEP, LocalTime.of(23, 0)).withText(RoutineField.SHIRT, "White")
        val merged = edited.rebasedOn(before, fresh)
        assertEquals(LocalTime.of(9, 30), merged.time(RoutineField.OFFICE_IN))
        assertEquals(LocalTime.of(23, 0), merged.time(RoutineField.SLEEP))
        assertEquals("White", merged.text(RoutineField.SHIRT))
        assertEquals("Long day", merged.text(RoutineField.REMARKS))
        assertEquals(false, merged.isChecked(RoutineField.BOOK))
    }

    @Test
    fun aClearedFieldStaysCleared() {
        val edited = before.withTime(RoutineField.WAKE_UP, null)
        val fresh = before.withTime(RoutineField.SLEEP, LocalTime.of(23, 0))
        val merged = edited.rebasedOn(before, fresh)
        assertEquals(null, merged.time(RoutineField.WAKE_UP))
        assertEquals(LocalTime.of(23, 0), merged.time(RoutineField.SLEEP))
    }
}

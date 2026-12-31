package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's columns against the headings in row 1 of each year's DR tab, in order from A. */
class SheetColumnsTest {
    private val headings2026 = listOf(
        "Date", "Day", "Programme", "Wake Up", "🚲", "🚲 km", "Book", "Sleep", "Office in", "Transport",
        "Lunch from", "Lunch to", "Lunch Hrs", "Game", "Snacks from", "Snacks to", "Snack Hrs", "Office out",
        "Transport", "Hrs worked", "Actual W.Hrs", "Focus Sessions", "Shirt", "Pant", "T-Shirt", "Shorts",
        "Sleep Hrs", "Remarks (if any)", "Movies\\Series", "LNS", "Top Apps",
    )

    /** DR 2027: no Programme or Focus Sessions, Sleep beside Sleep Hrs, and one Hobbies column after them. */
    private val headings2027 = listOf(
        "Date", "Day", "Wake Up", "Office in", "Transport", "Lunch from", "Lunch to", "Lunch Hrs", "Game", "Snacks from",
        "Snacks to", "Snack Hrs", "Office out", "Transport", "Hrs worked", "Actual W.Hrs", "Sleep", "Sleep Hrs", "Hobbies",
        "Shirt", "Pant", "T-Shirt", "Shorts", "Remarks (if any)", "Movies\\Series", "LNS", "Top Apps",
    )

    private fun letter(index: Int) = OutfitTracker.columnLetter(index)

    private fun everyFieldIsUnderItsHeading(year: Int, headings: List<String>) {
        val layout = DayLayout.of(year)
        for (field in layout.fields) assertEquals("${field.name} in $year", field.header, headings.getOrNull(layout.columnIndex(field)))
        // Top Apps has its own column, one past the last the form uses.
        assertEquals(ScreenTime.HEADER, headings.last())
        assertEquals(letter(headings.lastIndex), layout.topAppsColumn)
        assertEquals(letter(headings.lastIndex - 1), layout.lastColumn)
    }

    @Test
    fun the2026TabHasItsThreeHobbyColumns() {
        everyFieldIsUnderItsHeading(2026, headings2026)
        val layout = DayLayout.of(2026)
        assertTrue(layout.has(RoutineField.CYCLING) && layout.has(RoutineField.BOOK))
        assertFalse(layout.has(RoutineField.HOBBIES) || layout.hasHobbies)
        assertEquals(listOf("E", "G", "H", "AD", "AE"), listOf(layout.column(RoutineField.CYCLING), layout.column(RoutineField.BOOK), layout.column(RoutineField.SLEEP), layout.lastColumn, layout.topAppsColumn))
    }

    @Test
    fun from2027OneHobbiesColumnTakesTheirPlace() {
        assertEquals(27, headings2027.size)
        for (year in listOf(2027, 2030)) {
            everyFieldIsUnderItsHeading(year, headings2027)
            val layout = DayLayout.of(year)
            assertTrue(layout.has(RoutineField.HOBBIES) && layout.hasHobbies)
            assertFalse(layout.has(RoutineField.CYCLING) || layout.has(RoutineField.BOOK))
            assertEquals(
                listOf("C", "D", "Q", "S", "T", "X", "Y", "Z", "AA"),
                listOf(
                    RoutineField.WAKE_UP, RoutineField.OFFICE_IN, RoutineField.SLEEP, RoutineField.HOBBIES, RoutineField.SHIRT,
                    RoutineField.REMARKS, RoutineField.MOVIES, RoutineField.LNS,
                ).map(layout::column) + layout.topAppsColumn,
            )
        }
    }
}

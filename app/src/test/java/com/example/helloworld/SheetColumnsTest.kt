package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's columns against the headings in row 1 of DR 2026, in order from A. */
class SheetColumnsTest {
    private val headings = listOf(
        "Date", "Day", "Programme", "Wake Up", "🚲", "🚲 km", "Book", "Sleep", "Office in", "Transport",
        "Lunch from", "Lunch to", "Lunch Hrs", "Game", "Snacks from", "Snacks to", "Snack Hrs", "Office out",
        "Transport", "Hrs worked", "Actual W.Hrs", "Focus Sessions", "Shirt", "Pant", "T-Shirt", "Shorts",
        "Sleep Hrs", "Remarks (if any)", "Movies\\Series", "M", "SE",
    )

    @Test
    fun everyFieldIsUnderItsHeading() {
        for (field in RoutineField.entries) assertEquals(field.name, field.header, headings.getOrNull(field.columnIndex))
    }
}

package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Which row a widget tap goes to: before 4 AM it's still the day before. */
class LogicalDateTest {

    @Test
    fun sleepAfterMidnightGoesToTheDayBefore() {
        assertEquals(LocalDate.of(2026, 11, 10), SheetConfig.logicalDate(LocalDateTime.of(2026, 11, 11, 0, 30)))
        assertEquals(LocalDate.of(2026, 11, 10), SheetConfig.logicalDate(LocalDateTime.of(2026, 11, 11, 3, 59)))
    }

    @Test
    fun fromFourAmItIsTheNewDay() {
        assertEquals(LocalDate.of(2026, 11, 11), SheetConfig.logicalDate(LocalDateTime.of(2026, 11, 11, 4, 0)))
        assertEquals(LocalDate.of(2026, 11, 11), SheetConfig.logicalDate(LocalDateTime.of(2026, 11, 11, 23, 45)))
    }

    @Test
    fun widgetTapsOutside2026AreNotIn2026() {
        // The widget refuses these instead of writing to 31 December.
        assertEquals(false, SheetConfig.isInRange(SheetConfig.logicalDate(LocalDateTime.of(2027, 1, 1, 9, 0))))
    }
}

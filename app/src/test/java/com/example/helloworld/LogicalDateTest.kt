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

    /** Each year has its own tab, so the app opens dates up to the end of the year it is now. */
    @Test
    fun theDatesTheAppOpensRunToTheEndOfThisYear() {
        val newYearsDay = LocalDate.of(2027, 1, 1)
        at(LocalDateTime.of(2026, 12, 31, 23, 0)) {
            assertEquals(LocalDate.of(2026, 12, 31), SheetConfig.LAST_DAY)
            assertEquals(false, SheetConfig.isInRange(newYearsDay))
            assertEquals(LocalDate.of(2026, 12, 31), SheetConfig.clamp(newYearsDay))
            assertEquals(2026, SheetConfig.thisYear)
        }
        // Until 4 AM it's still the last day of the old year, in the old year's tab.
        at(LocalDateTime.of(2027, 1, 1, 0, 30)) {
            assertEquals(LocalDate.of(2026, 12, 31), SheetConfig.logicalToday())
            assertEquals(2026, SheetConfig.thisYear)
        }
        at(LocalDateTime.of(2027, 1, 1, 9, 0)) {
            assertEquals(newYearsDay, SheetConfig.logicalToday())
            assertEquals(LocalDate.of(2027, 12, 31), SheetConfig.LAST_DAY)
            assertEquals(true, SheetConfig.isInRange(newYearsDay))
            assertEquals(true, SheetConfig.isInRange(LocalDate.of(2026, 12, 31))) // last year's days still open
            assertEquals(false, SheetConfig.isInRange(LocalDate.of(2028, 1, 1)))
            assertEquals(LocalDate.of(2026, 1, 1), SheetConfig.clamp(LocalDate.of(2025, 12, 31)))
            assertEquals(2027, SheetConfig.thisYear)
        }
        assertEquals(listOf("DR 2027", "DE 2027", "Daily Tasks 2027"), listOf(SheetConfig.tabName(2027), ExpenseConfig.tabName(2027), TaskConfig.tabName(2027)))
    }
}

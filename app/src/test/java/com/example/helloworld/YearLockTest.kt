package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * A year that's over can only be viewed, and so can a year whose tabs are locked in the sheets,
 * except the day it is now.
 */
class YearLockTest {
    private val dec29 = LocalDate.of(2026, 12, 29)
    private val dec30 = LocalDate.of(2026, 12, 30)
    private val dec31 = LocalDate.of(2026, 12, 31)
    private val jan1 = LocalDate.of(2027, 1, 1)

    private val lastMorning = LocalDateTime.of(2026, 12, 31, 10, 0)
    private val afterMidnight = LocalDateTime.of(2027, 1, 1, 3, 59)
    private val newYear = LocalDateTime.of(2027, 1, 1, 4, 0)
    private val june = LocalDateTime.of(2027, 6, 10, 9, 0)

    /** The lock as the app ships it, whatever another test left behind. */
    @get:Rule
    val shipped = Locked(through = 2026, now = lastMorning)

    @Test
    fun onTheLastDayOfALockedYearOnlyThatDayIsOpen() {
        assertFalse(YearLock.isReadOnly(dec31))
        assertTrue(YearLock.isReadOnly(dec30))
        assertTrue(YearLock.isReadOnly(LocalDate.of(2026, 1, 1)))
        assertTrue(YearLock.isReadOnly(LocalDate.of(2025, 12, 31)))
        assertTrue(YearLock.isClosed(2026))
        assertEquals(dec31..dec31, YearLock.openDays())
        assertEquals("2026 is locked. Only today can still be changed.", YearLock.notice(2026))
    }

    @Test
    fun theLastDayStaysOpenUntilTheNewDayBeginsAtFour() {
        at(afterMidnight) {
            assertFalse(YearLock.isReadOnly(dec31))
            assertFalse("an expense of the new year, entered after midnight", YearLock.isReadOnly(jan1))
        }
        at(newYear) {
            assertTrue(YearLock.isReadOnly(dec31))
            assertFalse(YearLock.isReadOnly(jan1))
            assertEquals("2026 is locked. You can look at it, but not change it.", YearLock.notice(2026))
        }
    }

    @Test
    fun aYearThatIsNotLockedIsOpenOnEveryDayUntilItIsOver() = at(june) {
        assertFalse(YearLock.isReadOnly(LocalDate.of(2027, 3, 1)))
        assertFalse(YearLock.isReadOnly(june.toLocalDate()))
        assertFalse(YearLock.isClosed(2027))
        assertTrue(YearLock.isClosed(2026))
        assertEquals(jan1..LocalDate.of(2027, 12, 31), YearLock.openDays())
        at(LocalDateTime.of(2028, 1, 1, 4, 0)) {
            assertTrue("over, though nobody locked it", YearLock.isReadOnly(LocalDate.of(2027, 12, 31)))
            assertTrue(YearLock.isClosed(2027))
        }
    }

    @Test
    fun aDaysTopAppsCanStillBeWrittenTheDayAfter() {
        assertTrue(YearLock.takesTopApps(dec31))
        assertTrue(YearLock.takesTopApps(dec30))
        assertFalse(YearLock.takesTopApps(dec29))
        at(LocalDateTime.of(2027, 1, 1, 6, 5)) {
            assertTrue("the year's last day, saved once it's over", YearLock.takesTopApps(dec31))
            assertFalse(YearLock.takesTopApps(dec30))
        }
        at(LocalDateTime.of(2027, 1, 2, 6, 5)) { assertFalse(YearLock.takesTopApps(dec31)) }
    }

    /** A stand-in for a sheet that counts what it's asked and has nothing to give. */
    private class Sheet {
        var calls = 0
        val api = SheetsApi("token", "sheet") { _, _, _, _ ->
            calls++
            JSONObject()
        }
    }

    private fun refused(sheet: Sheet, change: suspend () -> Unit) {
        val error = assertThrows(ReadOnlyException::class.java) { runBlocking { change() } }
        assertEquals("2026 is locked. Only today can still be changed.", error.message)
        assertEquals("the sheet wasn't even read", 0, sheet.calls)
        assertEquals(error.message, friendlyMessage(error, "com.example.helloworld"))
    }

    @Test
    fun aLockedDayOfTheRoutineSheetIsNotSaved() {
        val sheet = Sheet()
        val entry = DayEntry().withText(RoutineField.REMARKS, "Late")
        refused(sheet) { RoutineRepository(sheet.api).save(dec30, entry, listOf(RoutineField.REMARKS)) }
    }

    @Test
    fun aTimeTappedOnTheWidgetIsSavedThoughTheYearEndedBeforeItWentOnline() = at(newYear) {
        val sheet = Sheet()
        val entry = DayEntry().withTime(RoutineField.SLEEP, LocalTime.of(23, 58))
        // The empty stand-in has no such row to write to; what matters is that the lock let it through.
        val error = runCatching {
            runBlocking { RoutineRepository(sheet.api).save(dec31, entry, listOf(RoutineField.SLEEP), today = dec31) }
        }.exceptionOrNull()
        assertFalse(error is ReadOnlyException)
        assertTrue("it went on to read the sheet", sheet.calls > 0)
    }

    @Test
    fun topAppsOfLockedDaysAreLeftOutWithoutAFuss() = runBlocking {
        val sheet = Sheet()
        RoutineRepository(sheet.api).saveTopApps(mapOf(dec29 to "Chrome 5m", LocalDate.of(2026, 3, 2) to "Maps 9m"))
        assertEquals(0, sheet.calls)
    }

    @Test
    fun aLockedDaysTaskIsNotSavedAndNoWorkDaysAreNotMoved() {
        val sheet = Sheet()
        val tasks = TaskRepository(sheet.api, 2026)
        refused(sheet) { tasks.save(dec30, "Review", null, DayStatus.Past, "") }
        // Moving them reaches days other than today.
        refused(sheet) { tasks.moveNoWork() }
    }

    @Test
    fun anExpenseOfALockedDayIsNeitherAddedNorChanged() {
        val sheet = Sheet()
        val expenses = ExpenseRepository(sheet.api, 2026)
        val old = Transaction(5, dec30, LocalTime.of(9, 0), "Cash", false, 120.0, "Food", false, "Lunch", "", null)
        val today = old.copy(row = 9, date = dec31)
        refused(sheet) { expenses.add(old, emptyList(), emptyList()) }
        refused(sheet) { expenses.update(old, old.copy(remarks = "Dinner")) }
        // Nor can today's entry be moved into a locked day.
        refused(sheet) { expenses.update(today, today.copy(date = dec30)) }
    }

    @Test
    fun newClothesStayOffALockedYearsDropdownLists() {
        val sheet = Sheet()
        refused(sheet) { ClothesList(sheet.api, 2026).add(GarmentKind.SHIRT, listOf("Blue check")) }
    }
}

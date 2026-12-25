package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The "incomplete days" marker on Daily entry. */
class RecentDaysTest {

    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth)

    private val games = listOf("1st floor - Lunch", "Video Games - Break")

    /** Every progress field of [date] filled. */
    private fun complete(date: LocalDate): DayEntry =
        DayEntry.progressFields(date).fold(DayEntry()) { entry, field ->
            if (field.kind == FieldKind.TIME) entry.withTime(field, LocalTime.of(9, 0)) else entry.withText(field, "x")
        }

    @Test
    fun windowIsTheSevenDaysBeforeToday() {
        assertEquals((22..28).map { day(11, it) }, RecentDays.window(day(11, 29)))
        // Early January only goes back to 1 Jan.
        assertEquals(listOf(day(1, 1), day(1, 2)), RecentDays.window(day(1, 3)))
    }

    @Test
    fun findsDaysWithMissingProgressEntries() {
        val window = RecentDays.window(day(11, 29)) // Sun 22 to Sat 28 Nov
        val entries = window.associateWith(::complete).toMutableMap()
        // Tuesday: office out missing. Saturday: only wake-up.
        entries[day(11, 24)] = complete(day(11, 24)).withTime(RoutineField.OFFICE_OUT, null)
        entries[day(11, 28)] = DayEntry().withTime(RoutineField.WAKE_UP, LocalTime.of(7, 0))
        // Wednesday has no row in the sheet: left out, since the app can't fill it.
        entries.remove(day(11, 25))

        assertEquals(
            listOf(IncompleteDay(day(11, 24), 13, 14), IncompleteDay(day(11, 28), 1, 4)),
            RecentDays.incomplete(entries, window, games),
        )
    }

    @Test
    fun weekendNeedsWakeUpHomeOutfitAndSleep() {
        val sunday = day(11, 22)
        val entry = DayEntry().withTime(RoutineField.WAKE_UP, LocalTime.of(8, 0)).withTime(RoutineField.SLEEP, LocalTime.of(23, 0))
        // Without the T-shirt and shorts the day isn't complete.
        assertEquals(listOf(IncompleteDay(sunday, 2, 4)), RecentDays.incomplete(mapOf(sunday to entry), listOf(sunday), games))
        val dressed = entry.withText(RoutineField.T_SHIRT, "Orange").withText(RoutineField.SHORTS, "Grey - Checked")
        assertEquals(emptyList<IncompleteDay>(), RecentDays.incomplete(mapOf(sunday to dressed), listOf(sunday), games))
    }

    @Test
    fun aWeekdayHolidayNeedsOnlyTheWeekendEntries() {
        val tuesday = day(11, 17)
        val holiday = DayEntry()
            .withText(RoutineField.GAME, "Passport application - Casual leave")
            .withTime(RoutineField.WAKE_UP, LocalTime.of(7, 30))
            .withTime(RoutineField.SLEEP, LocalTime.of(0, 45))
        assertEquals(listOf(IncompleteDay(tuesday, 2, 4)), RecentDays.incomplete(mapOf(tuesday to holiday), listOf(tuesday), games))
        val dressed = holiday.withText(RoutineField.T_SHIRT, "Orange").withText(RoutineField.SHORTS, "Grey - Checked")
        assertEquals(emptyList<IncompleteDay>(), RecentDays.incomplete(mapOf(tuesday to dressed), listOf(tuesday), games))
    }
}

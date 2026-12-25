package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** A weekday holiday: its reason is typed in Game, and it counts like a weekend. */
class HolidayTest {

    // The sheet's dropdown: some choices have leading spaces.
    private val games = listOf("  1st floor - Lunch", "Play area - Eve", "Chess", "Video Games - Break")
    private val friday = LocalDate.of(2026, 12, 25)
    private val dayOff = listOf(RoutineField.WAKE_UP, RoutineField.T_SHIRT, RoutineField.SHORTS, RoutineField.SLEEP)

    private fun game(text: String) = DayEntry().withText(RoutineField.GAME, text)

    @Test
    fun aReasonInGameMakesAWeekdayCountLikeAWeekend() {
        val christmas = game("Christmas - Holiday")
        assertEquals("Christmas - Holiday", christmas.holidayReason(games))
        assertEquals(dayOff, christmas.progressFields(friday, games))
        // A comma in the reason doesn't matter.
        assertEquals("Sick leave, fever", game("Sick leave, fever").holidayReason(games))
    }

    @Test
    fun aGameFromTheDropdownIsAWorkingDay() {
        assertNull(game("Video Games - Break").holidayReason(games))
        assertNull(game("1st floor - lunch, Play area - Eve").holidayReason(games))
        assertNull(game("Carrom, Chess").holidayReason(games))
        assertNull(game("").holidayReason(games))
        assertEquals(14, game("Chess").progressFields(friday, games).size)
    }

    @Test
    fun aDayWithOfficeTimesIsAWorkingDay() {
        val halfDay = game("Half day - Sick leave").withTime(RoutineField.OFFICE_IN, LocalTime.of(9, 30))
        assertNull(halfDay.holidayReason(games))
        assertEquals(14, halfDay.progressFields(friday, games).size)
    }

    @Test
    fun withoutTheDropdownNothingIsCalledAHoliday() {
        assertNull(game("Video Games - Break").holidayReason(emptyList()))
    }

    @Test
    fun removingTheReasonBringsTheWorkingDayBack() {
        // The holiday's own chips are shown without the game choices.
        val cleared = MultiChoice.toggle("Christmas - Holiday", "Christmas - Holiday", emptyList())
        assertEquals("", cleared)
        assertEquals(14, game(cleared).progressFields(friday, games).size)
    }

    @Test
    fun weekendsStayTheSame() {
        assertEquals(dayOff, game("WEEKEND").progressFields(LocalDate.of(2026, 12, 26), games))
        assertEquals(dayOff, DayEntry().progressFields(LocalDate.of(2026, 12, 27), games))
    }
}

package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * Each year has its own tabs ("DR 2026", "DR 2027" …): a day is read from and written to its
 * year's, in that year's columns. From 2027 the DR tab is laid out differently: see [DayLayout].
 */
class NewYearTest {
    @get:Rule
    val openYear = open2026()

    private val dec31 = LocalDate.of(2026, 12, 31)
    private val jan1 = LocalDate.of(2027, 1, 1)

    private fun serial(date: LocalDate): Long = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)
    private fun index(letters: String): Int = letters.fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1

    /** A stand-in for the Daily Routines sheet. Each tab: its year, and a row of cells for each date (from row 2). */
    private inner class Sheet(private val tabs: Map<Int, Map<LocalDate, Map<RoutineField, Any>>>) {
        val asked = mutableListOf<String>()
        val written = mutableMapOf<String, Any>()

        private fun year(range: String): Int? = range.substringBefore('!').trim('\'').removePrefix("DR ").toIntOrNull()?.takeIf { it in tabs }

        /** The tab's cells: the headings, then a row for each date. */
        private fun grid(year: Int): List<List<Any>> {
            val layout = DayLayout.of(year)
            val width = index(layout.topAppsColumn) + 1
            val headings = MutableList<Any>(width) { "" }.also { row ->
                row[0] = "Date"
                layout.fields.forEach { row[layout.columnIndex(it)] = it.header }
                row[width - 1] = ScreenTime.HEADER
            }
            return listOf(headings) + tabs.getValue(year).map { (date, cells) ->
                MutableList<Any>(width) { "" }.also { row ->
                    row[0] = serial(date)
                    cells.forEach { (field, value) -> row[layout.columnIndex(field)] = value }
                }
            }
        }

        val api = SheetsApi("token", "sheet") { _, url, query, body ->
            val ranges = query.filter { it.first == "ranges" }.map { it.second }
            asked += ranges
            ranges.firstOrNull { year(it) == null }?.let { throw SheetsApiException(400, "Unable to parse range: $it") }
            val byColumn = ("majorDimension" to "COLUMNS") in query
            when {
                url.endsWith("values:batchGet") -> JSONObject().put("valueRanges", JSONArray(ranges.map { JSONObject().put("values", values(it, byColumn)) }))
                url.endsWith("values:batchUpdate") -> JSONObject().also {
                    val data = body!!.getJSONArray("data")
                    (0 until data.length()).map { data.getJSONObject(it) }.forEach { written[it.getString("range")] = it.getJSONArray("values").getJSONArray(0).get(0) }
                }
                else -> JSONObject() // cell details: nothing to find
            }
        }

        /** The cells of "A:A", "A1:AB1" or "A3:AB3", the way the API lays them out. */
        private fun values(range: String, byColumn: Boolean): JSONArray {
            val grid = grid(year(range)!!)
            val (from, to) = range.substringAfter('!').split(':')
            val columns = index(from.filter(Char::isLetter))..index(to.filter(Char::isLetter))
            val first = from.filter(Char::isDigit).toIntOrNull() ?: 1
            val last = to.filter(Char::isDigit).toIntOrNull() ?: grid.size
            val rows = (first..minOf(last, grid.size)).map { r -> columns.map { c -> grid[r - 1].getOrElse(c) { "" } } }
            return if (byColumn) JSONArray((0 until columns.count()).map { c -> JSONArray(rows.map { it[c] }) }) else JSONArray(rows.map { JSONArray(it) })
        }
    }

    private val sixAm = mapOf<RoutineField, Any>(RoutineField.WAKE_UP to 0.25)

    @Test
    fun theDaysBeforeNewYearComeFromTheOldTabAndTheNewDayFromTheNewOne() = runBlocking {
        val sheet = Sheet(mapOf(2026 to mapOf(dec31.minusDays(1) to sixAm, dec31 to sixAm), 2027 to mapOf(jan1 to sixAm)))
        val entries = RoutineRepository(sheet.api).loadEntries(listOf(dec31, jan1))
        assertEquals(setOf(dec31, jan1), entries.keys)
        assertEquals(LocalTime.of(6, 0), entries.getValue(jan1).time(RoutineField.WAKE_UP))
        // 2026's days end in column AD, 2027's in Z.
        assertTrue(sheet.asked.toString(), "'DR 2026'!A3:AD3" in sheet.asked && "'DR 2027'!A2:Z2" in sheet.asked)
    }

    /** Early in January, before you've added the new year's tab. */
    @Test
    fun withoutTheNewTabTheOldDaysStillShowAndTheNewDaySaysWhatsMissing() = runBlocking {
        val sheet = Sheet(mapOf(2026 to mapOf(dec31 to sixAm)))
        assertEquals(setOf(dec31), RoutineRepository(sheet.api).loadEntries(listOf(dec31, jan1)).keys)
        try {
            RoutineRepository(sheet.api).load(jan1)
            error("There's no DR 2027")
        } catch (e: SheetsApiException) {
            assertEquals("Your sheet has no tab named 'DR 2027'. Add it, laid out like last year's tab.", friendlyMessage(e, "lipin"))
        }
    }

    @Test
    fun aDayIsSavedInItsOwnYearsTabAndColumns() = runBlocking {
        val sheet = Sheet(mapOf(2026 to mapOf(dec31 to sixAm), 2027 to mapOf(jan1 to sixAm, jan1.plusDays(1) to sixAm)))
        val repository = RoutineRepository(sheet.api)
        repository.save(jan1.plusDays(1), DayEntry().withText(RoutineField.REMARKS, "New year"), listOf(RoutineField.REMARKS))
        repository.save(dec31, DayEntry().withText(RoutineField.REMARKS, "Old year"), listOf(RoutineField.REMARKS))
        assertEquals(mapOf<String, Any>("'DR 2027'!X3" to "New year", "'DR 2026'!AB2" to "Old year"), sheet.written)
    }

    @Test
    fun topAppsGoToEachDaysOwnTab() = runBlocking {
        val sheet = Sheet(mapOf(2026 to mapOf(dec31 to sixAm), 2027 to mapOf(jan1 to sixAm)))
        RoutineRepository(sheet.api).saveTopApps(mapOf(jan1 to "Chrome 5m", dec31 to "Maps 9m"))
        assertEquals(mapOf<String, Any>("'DR 2026'!AE2" to "Maps 9m", "'DR 2027'!AA2" to "Chrome 5m"), sheet.written)
    }

    /** 2026 ticks 🚲 and Book in their own columns; 2027 picks them in the one Hobbies column. */
    @Test
    fun hobbiesAreReadAndSavedTheWayEachYearKeepsThem() = runBlocking {
        val sheet = Sheet(
            mapOf(
                2026 to mapOf(dec31 to mapOf<RoutineField, Any>(RoutineField.CYCLING to true, RoutineField.BOOK to false)),
                2027 to mapOf(jan1 to mapOf<RoutineField, Any>(RoutineField.HOBBIES to "Cycling, Reading"), jan1.plusDays(1) to mapOf<RoutineField, Any>(RoutineField.HOBBIES to "Reading")),
            ),
        )
        val repository = RoutineRepository(sheet.api)
        val entries = repository.loadEntries(listOf(dec31, jan1))
        assertTrue(entries.getValue(dec31).isChecked(RoutineField.CYCLING))
        assertEquals("", entries.getValue(dec31).text(RoutineField.HOBBIES))
        assertEquals("Cycling, Reading", entries.getValue(jan1).text(RoutineField.HOBBIES))
        assertFalse(entries.getValue(jan1).isChecked(RoutineField.CYCLING)) // 2027 has no 🚲 column to tick

        // Analytics counts cycling and book days the same in both years.
        assertEquals(listOf(true to false), repository.loadYear(2026).map { it.cycling to it.book })
        assertEquals(listOf(true to true, false to true), repository.loadYear(2027).map { it.cycling to it.book })

        // Saved to the Hobbies column; the old tick boxes have no column to go to in 2027.
        val picked = DayEntry().withText(RoutineField.HOBBIES, "Cycling").withCheck(RoutineField.CYCLING, true)
        repository.save(jan1, picked, listOf(RoutineField.HOBBIES, RoutineField.CYCLING))
        assertEquals(mapOf<String, Any>("'DR 2027'!S2" to "Cycling"), sheet.written)
    }

    @Test
    fun expensesAndTasksReadTheirYearsTab() = runBlocking {
        val asked = mutableListOf<String>()
        val api = SheetsApi("token", "sheet") { _, _, query, _ ->
            asked += query.filter { it.first == "ranges" }.map { it.second }
            throw SheetsApiException(400, "Unable to parse range: ${asked.last()}")
        }
        runCatching { ExpenseRepository(api, 2027).load() }
        runCatching { TaskRepository(api, 2027).load() }
        assertEquals(listOf("'DE 2027'!A1:L1", "'DE 2027'!B2:K", "'Daily Tasks 2027'!A1:G1", "'Daily Tasks 2027'!C2:G"), asked)
    }

    /** "Days without ⏳" counts within the year, so January starts a new count. */
    @Test
    fun theStreakCountsFromTheNewYearsFirstDay() {
        assertEquals(LnsStreak(current = 3, longest = 0), LnsStreak.of(setOf(LocalDate.of(2026, 12, 30)), LocalDate.of(2027, 1, 3)))
        assertEquals(LnsStreak(current = 1, longest = 2), LnsStreak.of(setOf(LocalDate.of(2027, 1, 3)), LocalDate.of(2027, 1, 4)))
    }
}

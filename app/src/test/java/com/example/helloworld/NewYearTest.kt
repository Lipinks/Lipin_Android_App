package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Each year has its own tabs ("DR 2026", "DR 2027" …): a day is read from and written to its year's. */
class NewYearTest {
    private val dec31 = LocalDate.of(2026, 12, 31)
    private val jan1 = LocalDate.of(2027, 1, 1)

    private fun serial(date: LocalDate): Long = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)

    /** The headings of a DR tab, A onwards, with "Top Apps" in AE. */
    private val headings: List<String> = MutableList(31) { "" }.also { row ->
        row[0] = "Date"
        RoutineField.entries.forEach { row[it.columnIndex] = it.header }
        row[30] = ScreenTime.HEADER
    }

    /** A stand-in for the Daily Routines sheet: each tab's dates (from row 2) and their wake-up times. */
    private inner class Sheet(private val tabs: Map<String, List<LocalDate>>) {
        val asked = mutableListOf<String>()
        val written = mutableMapOf<String, Any>()

        val api = SheetsApi("token", "sheet") { _, url, query, body ->
            val ranges = query.filter { it.first == "ranges" }.map { it.second }
            asked += ranges
            ranges.firstOrNull { it.substringBefore('!').trim('\'') !in tabs }?.let { throw SheetsApiException(400, "Unable to parse range: $it") }
            val columns = query.any { it == "majorDimension" to "COLUMNS" }
            when {
                url.endsWith("values:batchGet") -> JSONObject().put("valueRanges", JSONArray(ranges.map { JSONObject().put("values", values(it, columns)) }))
                url.endsWith("values:batchUpdate") -> JSONObject().also {
                    val data = body!!.getJSONArray("data")
                    (0 until data.length()).map { data.getJSONObject(it) }.forEach { written[it.getString("range")] = it.getJSONArray("values").getJSONArray(0).get(0) }
                }
                else -> JSONObject() // cell details: nothing to find
            }
        }

        private fun values(range: String, columns: Boolean): JSONArray {
            val dates = tabs.getValue(range.substringBefore('!').trim('\''))
            val cells = range.substringAfter('!')
            fun row(date: LocalDate): List<Any> = MutableList<Any>(31) { "" }.also { it[0] = serial(date); it[RoutineField.WAKE_UP.columnIndex] = 0.25 }
            val one = Regex("""A(\d+):AD\1""").matchEntire(cells)
            return when {
                cells == "A:A" -> JSONArray().put(JSONArray(listOf<Any>("Date") + dates.map(::serial)))
                cells == "AE:AE" -> JSONArray().put(JSONArray(listOf(ScreenTime.HEADER)))
                cells == "A1:AD1" && columns -> JSONArray(headings.take(30).map { JSONArray().put(it) })
                one != null -> JSONArray().put(JSONArray(row(dates[one.groupValues[1].toInt() - 2])))
                else -> error("Unexpected range $range")
            }
        }
    }

    @Test
    fun theDaysBeforeNewYearComeFromTheOldTabAndTheNewDayFromTheNewOne() = runBlocking {
        val sheet = Sheet(mapOf("DR 2026" to listOf(dec31.minusDays(1), dec31), "DR 2027" to listOf(jan1)))
        val entries = RoutineRepository(sheet.api).loadEntries(listOf(dec31, jan1))
        assertEquals(setOf(dec31, jan1), entries.keys)
        assertEquals(LocalTime.of(6, 0), entries.getValue(jan1).time(RoutineField.WAKE_UP))
        assertTrue(sheet.asked.toString(), "'DR 2026'!A3:AD3" in sheet.asked && "'DR 2027'!A2:AD2" in sheet.asked)
    }

    /** Early in January, before you've added the new year's tab. */
    @Test
    fun withoutTheNewTabTheOldDaysStillShowAndTheNewDaySaysWhatsMissing() = runBlocking {
        val sheet = Sheet(mapOf("DR 2026" to listOf(dec31)))
        assertEquals(setOf(dec31), RoutineRepository(sheet.api).loadEntries(listOf(dec31, jan1)).keys)
        try {
            RoutineRepository(sheet.api).load(jan1)
            error("There's no DR 2027")
        } catch (e: SheetsApiException) {
            assertEquals("Your sheet has no tab named 'DR 2027'. Add it, laid out like last year's tab.", friendlyMessage(e, "lipin"))
        }
    }

    @Test
    fun aDayIsSavedInItsOwnYearsTab() = runBlocking {
        val sheet = Sheet(mapOf("DR 2026" to listOf(dec31), "DR 2027" to listOf(jan1, jan1.plusDays(1))))
        val repository = RoutineRepository(sheet.api)
        repository.save(jan1.plusDays(1), DayEntry().withText(RoutineField.REMARKS, "New year"), listOf(RoutineField.REMARKS))
        repository.save(dec31, DayEntry().withText(RoutineField.REMARKS, "Old year"), listOf(RoutineField.REMARKS))
        assertEquals(mapOf<String, Any>("'DR 2027'!AB3" to "New year", "'DR 2026'!AB2" to "Old year"), sheet.written)
    }

    @Test
    fun topAppsGoToEachDaysOwnTab() = runBlocking {
        val sheet = Sheet(mapOf("DR 2026" to listOf(dec31), "DR 2027" to listOf(jan1)))
        RoutineRepository(sheet.api).saveTopApps(mapOf(jan1 to "Chrome 5m", dec31 to "Maps 9m"))
        assertEquals(mapOf<String, Any>("'DR 2026'!AE2" to "Maps 9m", "'DR 2027'!AE2" to "Chrome 5m"), sheet.written)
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

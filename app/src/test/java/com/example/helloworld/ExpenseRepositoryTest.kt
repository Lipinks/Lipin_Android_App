package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Rule
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Reading, adding and changing rows of the expenses tab, against a stand-in for the sheet. */
class ExpenseRepositoryTest {
    @get:Rule
    val openYear = open2026()

    private val headings = listOf("Mth.", "Date", "Time", "Mode", "Income", "Expense", "Catagorey", "Fam.", "Remarks", "Associates", "Associated ₹", "Balance")

    /** Rows 2 onwards, columns B to K, the way the sheet hands them over unformatted. */
    private var rows: List<List<Any>> = emptyList()

    /** Each range written, with its values. */
    private val written = mutableListOf<Pair<String, List<Any>>>()

    private val api = SheetsApi("token", "sheet") { method, url, query, body ->
        when {
            url.endsWith("values:batchGet") ->
                JSONObject().put("valueRanges", JSONArray(query.filter { it.first == "ranges" }.map { JSONObject().put("values", values(it.second)) }))
            url.endsWith("values:batchUpdate") -> JSONObject().also {
                val data = body!!.getJSONArray("data")
                assertEquals("RAW", body.getString("valueInputOption"))
                (0 until data.length()).map { data.getJSONObject(it) }.forEach { range ->
                    val cells = range.getJSONArray("values").getJSONArray(0)
                    written += range.getString("range").substringAfter('!') to (0 until cells.length()).map { cells.get(it) }
                }
            }
            // The dropdown lists and a new row's formats: nothing to find here.
            else -> JSONObject()
        }
    }
    private val repository = ExpenseRepository(api, 2026)

    private fun values(range: String): JSONArray {
        val cells = range.substringAfter('!')
        val one = Regex("""B(\d+):K\1""").matchEntire(cells)
        return when {
            cells == "A1:L1" -> JSONArray().put(JSONArray(headings))
            cells == "B:K" -> JSONArray((listOf(headings.subList(1, 11)) + rows).map { JSONArray(it) })
            cells == "B2:K" -> JSONArray(rows.map { JSONArray(it) })
            one != null -> JSONArray(listOfNotNull(rows.getOrNull(one.groupValues[1].toInt() - 2)).map { JSONArray(it) })
            else -> error("Unexpected range $range")
        }
    }

    private fun day(date: LocalDate): Long = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)
    private val dec30 = LocalDate.of(2026, 12, 30)
    private val bikeStand = listOf<Any>(day(dec30), 0.40625, "Cash", "", 10, "Transport", false, "Bike stand")
    private val new = Transaction(0, LocalDate.of(2026, 12, 31), LocalTime.of(9, 0), "Cash", false, 120.0, "Food", false, "Lunch", "", null)

    @Test
    fun aNewEntryGoesBelowEverythingTypedNotJustBelowTheLastDate() = runBlocking {
        rows = listOf(
            bikeStand,
            listOf("30th Dec", "", "Cash", "", 450, "Food"), // a date Sheets kept as text
            listOf("", "", "", "", 99),                       // an amount, its date still to come
            listOf("", "", "", "", "", "", false),            // made ready ahead: only an unticked box
        )
        assertEquals(5, repository.add(new, emptyList(), emptyList()))
        assertEquals("B5:K5", written.single().first)
        assertEquals(listOf<Any>(day(new.date), 0.375, "Cash", "", 120.0, "Food", false, "Lunch", "", ""), written.single().second)
    }

    @Test
    fun theFirstEntryGoesUnderTheHeadings() = runBlocking {
        assertEquals(2, repository.add(new, emptyList(), emptyList()))
        assertEquals("B2:K2", written.single().first)
    }

    @Test
    fun rowsWithoutAReadableDateAreNamedNotDropped() = runBlocking {
        rows = listOf(bikeStand, listOf("30th Dec", "", "Cash", "", 450, "Food"), listOf("31/12/2026", "", "Cash", "", 20, "Food"), emptyList(), listOf("", "", "", "", "", "", false))
        val data = repository.load()
        assertEquals(listOf(2 to dec30, 4 to LocalDate.of(2026, 12, 31)), data.transactions.map { it.row to it.date })
        assertEquals(listOf(3), data.unreadable)
        assertEquals("Row 3 of DE 2026 has no date Lipin can read, so it isn't listed. Fix the date in the sheet.", unreadableRows(data.unreadable, ExpenseConfig.tabName(2026)))
    }

    /** What the app only read stays as it is: here a time typed as text, which the app can't read. */
    @Test
    fun anEditWritesOnlyTheCellsThatChanged() = runBlocking {
        rows = listOf(listOf(day(dec30), "9.30 pm", "Cash", "", 10, "Transport", false, "Bike stand"))
        val original = repository.load().transactions.single()
        assertNull(original.time)

        repository.update(original, original.copy(remarks = "Bike stand, 2 days", amount = 20.0))
        assertEquals(listOf("F2" to listOf<Any>(20.0), "I2" to listOf<Any>("Bike stand, 2 days")), written.toList())

        written.clear()
        repository.update(original, original.copy(isIncome = true))
        assertEquals(listOf("E2" to listOf<Any>(10.0), "F2" to listOf<Any>("")), written.toList())

        written.clear()
        repository.update(original, original)
        assertTrue(written.isEmpty())
    }

    @Test
    fun anEntryChangedInTheSheetIsntWrittenOver() = runBlocking {
        rows = listOf(bikeStand)
        val original = repository.load().transactions.single()
        rows = listOf(bikeStand.toMutableList().also { it[4] = 15 })
        try {
            repository.update(original, original.copy(remarks = "Mine"))
            fail("It was written over")
        } catch (e: EntryChangedException) {
            assertTrue(written.isEmpty())
        }
    }
}

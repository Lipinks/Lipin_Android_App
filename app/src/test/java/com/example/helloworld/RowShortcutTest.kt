package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Opening a day again takes one request, and never shows another day's row. */
class RowShortcutTest {

    /** A small DR 2026 tab: the headings, then one row per date with its wake-up time. */
    private class FakeSheet(var rows: List<Pair<LocalDate, LocalTime>>) {
        var requests = 0
        private val layout = DayLayout.of(2026)

        val api = SheetsApi("token", "sheet") { _, url, query, _ ->
            requests++
            val ranges = query.filter { it.first == "ranges" }.map { it.second }
            if (url.endsWith("values:batchGet")) dates() else cells(ranges)
        }

        private fun serial(date: LocalDate) = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)

        /** The date column and the headings, by column. */
        private fun dates() = JSONObject().put(
            "valueRanges",
            JSONArray()
                .put(JSONObject().put("values", JSONArray().put(JSONArray().put("Date").also { c -> rows.forEach { c.put(serial(it.first)) } })))
                .put(JSONObject().put("values", JSONArray().also { all -> headings().forEach { all.put(JSONArray().put(it)) } })),
        )

        private fun headings(): List<String> {
            val last = layout.fields.maxOf(layout::columnIndex)
            return (0..last).map { i -> layout.fields.firstOrNull { layout.columnIndex(it) == i }?.header ?: "Date" }
        }

        private fun cells(ranges: List<String>): JSONObject {
            val data = JSONArray()
            for (range in ranges) {
                val row = range.substringAfter("!A").substringBefore(":").toInt()
                if (row > rows.size + 1) throw SheetsApiException(400, "Range exceeds grid limits")
                val values = if (row == 1) headings().map { JSONObject().put("formattedValue", it) } else {
                    val (date, wakeUp) = rows[row - 2]
                    headings().indices.map { i ->
                        when (i) {
                            0 -> number(serial(date).toDouble())
                            layout.columnIndex(RoutineField.WAKE_UP) -> number(wakeUp.toSecondOfDay() / 86_400.0)
                            else -> JSONObject()
                        }
                    }
                }
                data.put(JSONObject().put("rowData", JSONArray().put(JSONObject().put("values", JSONArray(values)))))
            }
            return JSONObject().put("sheets", JSONArray().put(JSONObject().put("data", data)))
        }

        private fun number(value: Double) = JSONObject().put("effectiveValue", JSONObject().put("numberValue", value))
    }

    // Weekends, so the Game dropdown isn't looked for elsewhere.
    private val saturday = LocalDate.of(2026, 1, 3)
    private val sunday = LocalDate.of(2026, 1, 4)
    private val seven = LocalTime.of(7, 0)
    private val eight = LocalTime.of(8, 0)

    private fun FakeSheet.wakeUp(date: LocalDate) = runBlocking { RoutineRepository(api).load(date) }?.entry?.time(RoutineField.WAKE_UP)

    @Test
    fun openingADayAgainTakesOneRequest() {
        val sheet = FakeSheet(listOf(saturday to seven, sunday to eight))
        sheet.wakeUp(saturday)
        sheet.requests = 0
        assertEquals(seven, sheet.wakeUp(saturday))
        // Its neighbour was seen in the same look-up.
        assertEquals(eight, sheet.wakeUp(sunday))
        assertEquals(2, sheet.requests)
    }

    @Test
    fun aRowThatMovedIsFoundAgain() {
        val sheet = FakeSheet(listOf(saturday to seven, sunday to eight))
        sheet.wakeUp(saturday)
        sheet.rows = listOf(LocalDate.of(2026, 1, 1) to LocalTime.of(5, 0), saturday to seven, sunday to eight)
        assertEquals(seven, sheet.wakeUp(saturday))
        assertEquals(eight, sheet.wakeUp(sunday))
    }

    @Test
    fun deletedRowsDontBreakLoading() {
        val sheet = FakeSheet(listOf(LocalDate.of(2026, 1, 1) to seven, saturday to seven, sunday to eight))
        assertEquals(eight, sheet.wakeUp(sunday))
        sheet.rows = listOf(sunday to eight)
        assertEquals(eight, sheet.wakeUp(sunday))
        assertNull(sheet.wakeUp(saturday))
    }
}

package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule

/** Adding a new cloth's name to its dropdown in the Daily Routines tab, colours and all. */
class ClothesListTest {
    @get:Rule
    val openYear = open2026()


    private fun colour(red: Double) = JSONObject().put("backgroundColorStyle", JSONObject().put("rgbColor", JSONObject().put("red", red)))

    private fun list(vararg names: String, mode: String? = "CHIP", colours: Boolean = true) = JSONObject()
        .put(
            "condition",
            JSONObject().put("type", "ONE_OF_LIST").put(
                "values",
                JSONArray(names.mapIndexed { i, name -> JSONObject().put("userEnteredValue", name).also { if (colours) it.put("dropdownStyle", colour(0.25 * i)) } }),
            ),
        )
        .put("strict", true)
        .put("showCustomUi", true)
        .also { if (mode != null) it.put("customUiMode", mode) }

    /** The Shirt column: its heading, then each row's dropdown (null for a week's separator row). */
    private class FakeColumn(val rules: List<JSONObject?>, val heading: String = "Shirt") {
        val sent = mutableListOf<JSONObject>()
        val api = SheetsApi("token", "sheet") { method, _, query, body ->
            if (method == "POST") {
                sent += body!!
                JSONObject()
            } else {
                val range = query.first { it.first == "ranges" }.second.substringAfter('!')
                val whole = query.first { it.first == "fields" }.second.contains("values(dataValidation)")
                val cells = if (':' in range) {
                    listOf(JSONObject().put("formattedValue", heading)) + rules.map { rule -> JSONObject().also { if (rule != null) it.put("dataValidation", rule) } }
                } else {
                    assertTrue(whole)
                    listOf(JSONObject().put("dataValidation", rules[range.drop(1).toInt() - 2]))
                }
                val data = JSONObject().put("rowData", JSONArray(cells.map { JSONObject().put("values", JSONArray().put(it)) }))
                JSONObject().put("sheets", JSONArray().put(JSONObject().put("properties", JSONObject().put("sheetId", 7)).put("data", JSONArray().put(data))))
            }
        }
    }

    private fun add(column: FakeColumn, vararg names: String) = runBlocking { ClothesList(column.api, 2026).add(GarmentKind.SHIRT, names.toList()) }

    @Test
    fun theNameGoesOnEveryDayAndNothingElseChanges() {
        val rule = list("Blue Plain - Lucido", "  Orange")
        val column = FakeColumn(listOf(rule, rule, null, rule, rule, rule))
        add(column, " Red checked - HM ")
        val requests = column.sent.single().getJSONArray("requests")
        val changes = (0 until requests.length()).map { requests.getJSONObject(it).getJSONObject("setDataValidation") }
        // Rows 2-3 and 5-7: the separator in row 4 doesn't get a dropdown.
        assertEquals(listOf(1 to 3, 4 to 7), changes.map { it.getJSONObject("range").let { r -> r.getInt("startRowIndex") to r.getInt("endRowIndex") } })
        val range = changes[0].getJSONObject("range")
        assertEquals(listOf(7, 22, 23), listOf("sheetId", "startColumnIndex", "endColumnIndex").map(range::getInt)) // column W
        changes.forEach { change ->
            val written = JSONObject(change.getJSONObject("rule").toString())
            val values = written.getJSONObject("condition").getJSONArray("values")
            assertEquals("Red checked - HM", values.getJSONObject(2).getString("userEnteredValue"))
            values.remove(2)
            assertEquals(rule.toString(), written.toString())
        }
    }

    @Test
    fun aNameThatsAlreadyThereChangesNothing() {
        val column = FakeColumn(List(3) { list("Blue Plain - Lucido") })
        add(column, "blue plain - lucido")
        assertTrue(column.sent.isEmpty())
    }

    @Test
    fun onlyDaysWithoutTheNameAreChanged() {
        val column = FakeColumn(listOf(list("Orange", "Red"), list("Orange"), list("Orange")))
        add(column, "Red")
        val change = column.sent.single().getJSONArray("requests").getJSONObject(0).getJSONObject("setDataValidation")
        assertEquals(2, change.getJSONObject("range").getInt("startRowIndex"))
        assertEquals(1, column.sent.single().getJSONArray("requests").length())
    }

    @Test
    fun aListIsLeftAloneWhenItsColoursAreMissing() {
        listOf(list("Orange", colours = false), list("Orange", mode = null), list("Orange", mode = "ARROW")).forEach { rule ->
            val column = FakeColumn(listOf(rule))
            assertThrows(ClothesListException::class.java) { add(column, "Red") }
            assertTrue(column.sent.isEmpty())
        }
    }

    @Test
    fun aMovedColumnIsLeftAlone() {
        val column = FakeColumn(listOf(list("Orange")), heading = "Pant")
        assertThrows(ClothesListException::class.java) { add(column, "Red") }
        assertTrue(column.sent.isEmpty())
    }
}

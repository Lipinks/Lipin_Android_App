package com.example.helloworld

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Checks the exact sheet changes a Tasks save sends, using the rows around your Friday entry. */
class TaskSaveRequestsTest {

    private val webColor = Color(0xFFFCE5CD)
    private val webserverNov = TaskBlock(305, 310, "Webserver", webColor)
    private val logAgent = TaskBlock(302, 304, "LogAgent upgrade in Log360 cloud", Color(0xFFD9EAD3))

    private val data = TaskData(
        sheetId = 0,
        rows = (302..320).map { row ->
            val count = when (row) {
                in 302..304 -> row - 301
                in 305..310 -> 105 + (row - 305)
                else -> null
            }
            TaskRow(row, LocalDate.of(2026, 10, 28).plusDays((row - 302).toLong()), if (row <= 310) "work" else "", count)
        },
        blocks = listOf(logAgent, webserverNov),
        formats = mapOf(305 to JSONObject().put("wrapStrategy", "WRAP")),
    )

    /** The updateCells request for [column] (E = 4, F = 5, G = 6), or null. */
    private fun cellUpdate(requests: List<JSONObject>, column: Int): JSONObject? = requests
        .mapNotNull { it.optJSONObject("updateCells") }
        .firstOrNull { it.getJSONObject("range").getInt("startColumnIndex") == column }

    private fun cellOf(update: JSONObject): JSONObject =
        update.getJSONArray("rows").getJSONObject(0).getJSONArray("values").getJSONObject(0)

    private fun fillOf(update: JSONObject): Color? {
        val rgb = cellOf(update).optJSONObject("userEnteredFormat")
            ?.optJSONObject("backgroundColorStyle")?.optJSONObject("rgbColor") ?: return null
        return Color(rgb.getDouble("red").toFloat(), rgb.getDouble("green").toFloat(), rgb.getDouble("blue").toFloat())
    }

    private fun list(result: SaveRequests) = (0 until result.requests.length()).map { result.requests.getJSONObject(it) }

    private fun assertSameColor(expected: Color, actual: Color?) {
        assertNotNull(actual)
        assertEquals(expected.red, actual!!.red, 0.01f)
        assertEquals(expected.green, actual.green, 0.01f)
        assertEquals(expected.blue, actual.blue, 0.01f)
    }

    @Test
    fun continuingWebserverMergesAndColoursRemarksAndCount() {
        val result = buildSaveRequests(data, 311, DayStatus.New, "Http server AI review", TaskChoice.Existing("Webserver"))
        val requests = list(result)

        // E305:E310 is unmerged and merged again as E305:E311 (0-based rows 304..311).
        val unmerge = requests.first { it.has("unmergeCells") }.getJSONObject("unmergeCells").getJSONObject("range")
        assertEquals(304, unmerge.getInt("startRowIndex"))
        assertEquals(310, unmerge.getInt("endRowIndex"))
        val merge = requests.first { it.has("mergeCells") }.getJSONObject("mergeCells").getJSONObject("range")
        assertEquals(304, merge.getInt("startRowIndex"))
        assertEquals(311, merge.getInt("endRowIndex"))
        assertEquals(4, merge.getInt("startColumnIndex"))

        val remarks = cellUpdate(requests, 5)!!
        assertEquals("Http server AI review", cellOf(remarks).getJSONObject("userEnteredValue").getString("stringValue"))
        assertSameColor(webColor, fillOf(remarks))

        val count = cellUpdate(requests, 6)!!
        assertEquals(111, cellOf(count).getJSONObject("userEnteredValue").getInt("numberValue"))
        assertSameColor(webColor, fillOf(count))
        assertTrue(count.getString("fields").contains("userEnteredFormat.backgroundColorStyle"))
    }

    @Test
    fun newTaskColoursTaskRemarksAndCountInTheChosenColour() {
        val pink = Color(0xFFEAD1DC)
        val requests = list(buildSaveRequests(data, 311, DayStatus.New, "Kickoff", TaskChoice.New("Http server", pink)))

        assertTrue(requests.none { it.has("mergeCells") })
        val task = cellUpdate(requests, 4)!!
        assertEquals("Http server", cellOf(task).getJSONObject("userEnteredValue").getString("stringValue"))
        assertEquals("WRAP", cellOf(task).getJSONObject("userEnteredFormat").getString("wrapStrategy")) // copied style
        assertSameColor(pink, fillOf(task))
        assertSameColor(pink, fillOf(cellUpdate(requests, 5)!!))
        assertSameColor(pink, fillOf(cellUpdate(requests, 6)!!))
        assertEquals(1, cellOf(cellUpdate(requests, 6)!!).getJSONObject("userEnteredValue").getInt("numberValue"))
    }

    @Test
    fun remarksOnlyEditLeavesColoursAlone() {
        val result = buildSaveRequests(data, 309, DayStatus.Past, "New laptop setup", TaskChoice.Existing("Webserver"))
        val requests = list(result)
        assertEquals(null, result.plan)
        assertEquals(1, requests.size)
        val remarks = cellUpdate(requests, 5)!!
        assertEquals("userEnteredValue", remarks.getString("fields"))
        assertFalse(cellOf(remarks).has("userEnteredFormat"))
    }
}

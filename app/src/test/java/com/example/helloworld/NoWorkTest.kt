package com.example.helloworld

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Moving "No work" days to their own task, on the layout the Daily Tasks 2026 tab had on 27 December 2026. */
class NoWorkTest {
    @get:Rule
    val openYear = open2026()


    /** Each merged Task cell: its last row and its task (the first starts at row 2). */
    private val layout = listOf(
        4 to "ADMP", 21 to "Taskengine", 33 to "Hacksaw", 37 to "Taskengine", 38 to "Vertx", 39 to "ADMP", 40 to "Vertx", 67 to "Support",
        103 to "Webserver", 168 to "Observability", 178 to "Webserver", 181 to "Karaf", 182 to "Webserver", 205 to "Observability",
        226 to "Webserver", 243 to "Observability", 253 to "Webserver", 256 to "Observability", 257 to "Webserver", 260 to "Observability",
        261 to "Webserver", 266 to "Observability", 268 to "Webserver", 270 to "Observability", 271 to "Webserver", 277 to "Observability",
        278 to "Webserver", 281 to "Observability", 301 to "Webserver", 304 to "LogAgent", 316 to "Webserver", 318 to "Observability",
        320 to "Webserver", 321 to "LogAgent", 322 to "Webserver", 323 to "Observability", 356 to "Webserver", 361 to "Observability",
    )
    private val noWorkRows = listOf(
        11..12, 21..21, 25..26, 31..33, 95..95, 122..123, 144..144, 165..166, 168..168, 180..180, 194..194, 208..208, 214..215, 221..221,
        228..228, 234..235, 237..237, 285..285, 296..296, 306..306, 322..322, 324..356, 358..361,
    ).flatten()

    private val line = JSONObject().put("style", "SOLID")
    private val fill = Color(0xFFFCE5CD)

    private fun data(noWork: Collection<Int> = noWorkRows, layout: List<Pair<Int, String>> = this.layout): TaskData {
        var start = 2
        val blocks = layout.map { (end, task) -> TaskBlock(start, end, task, fill).also { start = end + 1 } }
        val counts = mutableMapOf<String, Int>()
        val rows = (2..366).map { row ->
            val task = blocks.firstOrNull { row in it.start..it.end }?.task
            val count = task?.let { counts.merge(it, 1, Int::plus) }
            TaskRow(row, LocalDate.of(2026, 1, 1).plusDays(row - 2L), if (row in noWork) "No work - trip" else if (task != null) "Reviewed" else "", count)
        }
        val format = JSONObject().put("wrapStrategy", "WRAP").put("borders", JSONObject().put("bottom", line)).put("backgroundColor", colorJson(fill))
        return TaskData(7, rows, blocks, blocks.associate { it.start to format })
    }

    /** Does what the Sheets API does with the requests, then reads the tab back. */
    private fun apply(data: TaskData, requests: JSONArray): TaskData {
        val task = data.blocks.associate { it.start to it.task }.toMutableMap()
        val merges = data.blocks.filter { it.start < it.end }.map { it.start..it.end }.toMutableSet()
        val counts = data.rows.associate { it.row to it.count }.toMutableMap()
        val formats = data.formats.toMutableMap()
        shaded.clear()
        for (i in 0 until requests.length()) {
            val request = requests.getJSONObject(i)
            val type = request.keys().next()
            val body = request.getJSONObject(type)
            val range = body.getJSONObject("range")
            assertEquals(7, range.getInt("sheetId"))
            val rows = range.getInt("startRowIndex") + 1..range.getInt("endRowIndex")
            val column = range.getInt("startColumnIndex")
            when (type) {
                "unmergeCells" -> assertTrue("$rows wasn't merged", merges.remove(rows))
                "mergeCells" -> {
                    assertTrue("$rows overlaps", merges.none { it.first <= rows.last && rows.first <= it.last })
                    assertTrue("$rows has a name inside", rows.drop(1).none { it in task })
                    merges += rows
                }
                "repeatCell" -> {
                    assertEquals(5 to 7, column to range.getInt("endColumnIndex"))
                    assertFalse(body.getString("fields").contains("userEnteredValue")) // remarks are never written
                    shaded += rows
                }
                "updateCells" -> rows.forEachIndexed { n, row ->
                    val cell = body.getJSONArray("rows").getJSONObject(n).getJSONArray("values").getJSONObject(0)
                    val value = cell.optJSONObject("userEnteredValue")
                    if (column == 6) counts[row] = value!!.getInt("numberValue") else {
                        assertEquals(4, column)
                        assertTrue("$row is inside a merged cell", merges.none { row in it })
                        if (value != null) task[row] = value.getString("stringValue") else task.remove(row)
                        formats[row] = cell.getJSONObject("userEnteredFormat")
                    }
                }
                else -> error("Unexpected $type")
            }
        }
        val blocks = task.toSortedMap().map { (row, name) ->
            val rgb = formats[row]!!.getJSONObject("backgroundColor")
            TaskBlock(row, merges.firstOrNull { it.first == row }?.last ?: row, name, Color(rgb.getDouble("red").toFloat(), rgb.getDouble("green").toFloat(), rgb.getDouble("blue").toFloat()))
        }
        return TaskData(7, data.rows.map { it.copy(count = counts[it.row]) }, blocks, formats)
    }

    private val shaded = mutableListOf<Int>()

    @Test
    fun everyNoWorkDayMovesAndNothingElseChangesTask() {
        val before = data()
        assertEquals(66, before.misplacedNoWork.size)
        val after = apply(before, buildNoWorkRequests(before))

        for (row in 2..361) assertEquals("row $row", if (row in noWorkRows) "No work" else before.blockAt(row)!!.task, after.blockAt(row)!!.task)
        assertEquals((2..361).toList(), after.blocks.flatMap { it.start..it.end }) // no gaps or overlaps
        assertEquals(null, after.blockAt(362))
        assertEquals(noWorkRows, shaded)
        assertEquals(before.rows.map { it.remarks }, after.rows.map { it.remarks })

        // Days in a row share one cell.
        assertEquals(23, after.blocks.count { it.task == "No work" })
        assertTrue(after.blocks.any { it.start == 324 && it.end == 356 })
        assertTrue(after.blocks.filter { it.task == "No work" }.all { it.color == NoWork.COLOR })
        assertTrue(after.blocks.filter { it.task != "No work" }.all { it.color == fill })
    }

    /** "Leave" is remembered as a day: nothing up to it is moved later, when another day turns up. */
    @Test
    fun daysYouChoseToLeaveStayWhereTheyAre() {
        val before = data()
        val left = before.row(296)!!.date.toEpochDay()
        val days = before.misplacedNoWork(left)
        assertEquals(noWorkRows.filter { it > 296 }, days.map { it.row })

        val requests = buildNoWorkRequests(before, days)
        val firstRows = (0 until requests.length()).map { i ->
            val request = requests.getJSONObject(i)
            request.getJSONObject(request.keys().next()).getJSONObject("range").getInt("startRowIndex") + 1
        }
        // Row 306 is the first to move, in the block that starts at row 305.
        assertEquals(305, firstRows.min())
        val after = apply(before, requests)
        for (row in 2..361) assertEquals("row $row", if (row in noWorkRows && row > 296) "No work" else before.blockAt(row)!!.task, after.blockAt(row)!!.task)
        for (row in 2..304) assertEquals("row $row", before.row(row)!!.count, after.row(row)!!.count)
        assertEquals(emptyList<TaskRow>(), before.misplacedNoWork(before.row(361)!!.date.toEpochDay()))
    }

    @Test
    fun everyTaskCountsItsOwnDays() {
        val before = data()
        val after = apply(before, buildNoWorkRequests(before))
        val counted = mutableMapOf<String, Int>()
        for (row in 2..361) assertEquals("row $row", counted.merge(after.blockAt(row)!!.task, 1, Int::plus), after.row(row)!!.count)
        assertEquals(
            mapOf("No work" to 66, "Webserver" to 110, "Observability" to 120, "Hacksaw" to 7, "Taskengine" to 18, "Karaf" to 2),
            counted.filterKeys { it !in setOf("ADMP", "Vertx", "Support", "LogAgent") },
        )
        assertEquals(66, TaskStats(after, null).totals.first { it.task == "No work" }.days)
    }

    @Test
    fun movingAgainDoesNothing() {
        val before = data()
        val after = apply(before, buildNoWorkRequests(before))
        assertEquals(emptyList<TaskRow>(), after.misplacedNoWork)
        assertEquals(0, buildNoWorkRequests(after).length())
    }

    @Test
    fun daysAddedLaterJoinTheOnesAlreadyMoved() {
        val short = listOf(4 to "Webserver", 6 to "No work", 9 to "Webserver")
        val before = data(noWork = listOf(4, 5, 6, 7), layout = short)
        val after = apply(before, buildNoWorkRequests(before))
        assertEquals(listOf("Webserver" to 2..3, "No work" to 4..7, "Webserver" to 8..9), after.blocks.map { it.task to it.start..it.end })
        assertEquals(listOf(1, 2, 1, 2, 3, 4, 3, 4), (2..9).map { after.row(it)!!.count })
    }

    @Test
    fun aDayCountYouSetYourselfKeepsItsOffset() {
        val before = data(noWork = listOf(3), layout = listOf(5 to "Webserver"))
        val offset = TaskData(7, before.rows.map { it.copy(count = it.count?.plus(100)) }, before.blocks, before.formats)
        val after = apply(offset, buildNoWorkRequests(offset))
        assertEquals(listOf(101, 1, 102, 103), (2..5).map { after.row(it)!!.count })
    }

    @Test
    fun newCellsKeepTheStyleAndGetALineOnEverySide() {
        val requests = buildNoWorkRequests(data())
        val cells = (0 until requests.length()).mapNotNull { requests.getJSONObject(it).optJSONObject("updateCells") }
            .filter { it.getJSONObject("range").getInt("startColumnIndex") == 4 }
        assertTrue(cells.isNotEmpty())
        for (cell in cells) {
            val rows = cell.getJSONArray("rows")
            val format = rows.getJSONObject(rows.length() - 1).getJSONArray("values").getJSONObject(0).getJSONObject("userEnteredFormat")
            assertEquals("WRAP", format.getString("wrapStrategy"))
            assertEquals(4, format.getJSONObject("borders").length())
        }
    }

    @Test
    fun whatCountsAsNoWork() {
        for (text in listOf("No work", "no work.", "Sick leave - No work", "Testing [No Work]", "Arrived home + No work + Sent doc", "No-work", "Nowork")) assertTrue(text, NoWork.isMentionedIn(text))
        for (text in listOf("", "ADMP not working", "No working build", "No review, only work", "Piano work")) assertFalse(text, NoWork.isMentionedIn(text))
    }

    /** From reading the tab to the one request that's sent, through the app's own code. */
    @Test
    fun theWholeMoveIsOneRequest() = runBlocking {
        var tab = data()
        val sent = mutableListOf<JSONArray>()
        fun cell(value: Any?) = value ?: ""
        val api = SheetsApi("token", "sheet") { _, url, _, body ->
            when {
                url.endsWith("values:batchGet") -> {
                    val header = JSONArray(listOf("Month", "Week no.", "Date", "Day", "Task", "Remarks", "Is worth it?"))
                    val rows = tab.rows.map { row ->
                        val name = tab.blocks.firstOrNull { it.start == row.row }?.task
                        JSONArray(listOf(ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), row.date), "Day", cell(name), row.remarks, cell(row.count)))
                    }
                    JSONObject().put("valueRanges", JSONArray().put(JSONObject().put("values", JSONArray().put(header))).put(JSONObject().put("values", JSONArray(rows))))
                }
                url.endsWith(":batchUpdate") -> JSONObject().also {
                    sent += body!!.getJSONArray("requests")
                    tab = apply(tab, sent.last())
                }
                else -> {
                    val merges = tab.blocks.filter { it.start < it.end }.map { grid(7, it.start, it.end, 4) }
                    val formats = tab.rows.map { row ->
                        val value = JSONObject().apply { tab.formats[row.row]?.let { put("userEnteredFormat", it) } }
                        JSONObject().put("values", JSONArray().put(value))
                    }
                    val sheet = JSONObject().put("properties", JSONObject().put("sheetId", 7)).put("merges", JSONArray(merges))
                        .put("data", JSONArray().put(JSONObject().put("rowData", JSONArray(formats))))
                    JSONObject().put("sheets", JSONArray().put(sheet))
                }
            }
        }
        val repository = TaskRepository(api, 2026)
        assertEquals(66, repository.moveNoWork())
        assertEquals(1, sent.size)
        assertEquals(66, repository.load().blocks.filter { it.task == "No work" }.sumOf { it.end - it.start + 1 })
        assertEquals(0, repository.moveNoWork())
        assertEquals(1, sent.size) // nothing left, so nothing is sent
    }
}

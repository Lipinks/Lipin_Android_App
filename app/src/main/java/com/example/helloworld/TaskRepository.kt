package com.example.helloworld

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.floor

/**
 * Reads and writes one year's Daily Tasks tab: Task (E, merged per run of days), Remarks (F)
 * and "Is worth it?" (G, the task's running day count). Month, Week no., Date and Day are
 * never touched.
 */
class TaskRepository(private val api: SheetsApi, private val year: Int = SheetConfig.thisYear) {

    private val tab = TaskConfig.tabName(year)
    private val quotedTab = "'" + tab.replace("'", "''") + "'"

    suspend fun load(): TaskData {
        val reply = api.batchGetValues(
            listOf("$quotedTab!A1:G1", "$quotedTab!C2:G"),
            "majorDimension" to "ROWS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(ranges?.optJSONObject(0)?.optJSONArray("values")?.optJSONArray(0))

        val values = ranges?.optJSONObject(1)?.optJSONArray("values")
        val count = values?.length() ?: 0
        val rows = mutableListOf<TaskRow>()
        val taskAt = mutableMapOf<Int, String>()
        for (i in 0 until count) {
            val cells = values?.optJSONArray(i) ?: continue
            val row = i + 2
            val serial = cells.opt(0) as? Number ?: continue // C Date
            text(cells.opt(2)).trim().takeIf { it.isNotEmpty() }?.let { taskAt[row] = it } // E Task
            rows += TaskRow(
                row = row,
                date = SHEETS_DAY_ZERO.plusDays(floor(serial.toDouble()).toLong()),
                remarks = text(cells.opt(3)), // F Remarks
                count = (cells.opt(4) as? Number)?.toInt(), // G Is worth it?
            )
        }

        // Merges and cell formats of the Task column.
        val meta = api.getCells(
            range = "$quotedTab!E2:E${maxOf(count + 1, 2)}",
            fields = "sheets(properties(sheetId),merges,data(rowData(values(userEnteredFormat))))",
        )
        val sheet = meta.optJSONArray("sheets")?.optJSONObject(0)
        val sheetId = sheet?.optJSONObject("properties")?.optInt("sheetId", 0) ?: 0
        val formats = mutableMapOf<Int, JSONObject>()
        val rowData = sheet?.optJSONArray("data")?.optJSONObject(0)?.optJSONArray("rowData")
        for (i in 0 until (rowData?.length() ?: 0)) {
            rowData?.optJSONObject(i)?.optJSONArray("values")?.optJSONObject(0)
                ?.optJSONObject("userEnteredFormat")?.let { formats[i + 2] = it }
        }

        val blocks = mutableListOf<TaskBlock>()
        val covered = mutableSetOf<Int>()
        val merges = sheet?.optJSONArray("merges")
        for (i in 0 until (merges?.length() ?: 0)) {
            val m = merges?.optJSONObject(i) ?: continue
            if (m.optInt("startColumnIndex") != COL_E || m.optInt("endColumnIndex") != COL_E + 1) continue
            val start = m.optInt("startRowIndex") + 1
            val end = m.optInt("endRowIndex")
            val name = taskAt[start] ?: continue
            blocks += TaskBlock(start, end, name, colorOf(formats[start]))
            covered += start..end
        }
        for ((row, name) in taskAt) {
            if (row !in covered) blocks += TaskBlock(row, row, name, colorOf(formats[row]))
        }
        return TaskData(sheetId, rows, blocks.sortedBy { it.start }, formats)
    }

    /**
     * Saves [remarks] and, when [choice] is given and allowed, the task for [date]. Everything goes
     * in one request, so the sheet is never left half-updated. Returns what was done with the task.
     *
     * [expectedStatus] and [originalRemarks] are what the screen showed; if the sheet changed since,
     * nothing is written.
     */
    suspend fun save(
        date: LocalDate,
        remarks: String,
        choice: TaskChoice?,
        expectedStatus: DayStatus,
        originalRemarks: String,
    ): TaskPlan? {
        YearLock.check(date)
        val data = load() // fresh, so merges and counts are worked out from the sheet as it is now
        val day = data.row(date)
            ?: throw RowMissingException("The row for this date is not present in the '$tab' tab.")
        val status = data.status(date)
        if (status != expectedStatus || day.remarks != originalRemarks) {
            throw EntryChangedException("This day was changed in the sheet after the app loaded it. Tap refresh and try again.")
        }
        val update = buildSaveRequests(data, day.row, status, remarks, choice)
        api.batchUpdate(JSONObject().put("requests", update.requests))
        return update.plan
    }

    /**
     * Moves the days whose remarks say "No work" to that task, all in one request. Days up to
     * [leftUntil] (an epoch day) are ones you chose to leave, so they stay. Returns how many days moved.
     */
    suspend fun moveNoWork(leftUntil: Long = Long.MIN_VALUE): Int {
        YearLock.checkYear(year)
        val data = load() // fresh, for the same reason as in save
        val days = data.misplacedNoWork(leftUntil)
        val requests = buildNoWorkRequests(data, days)
        if (requests.length() > 0) api.batchUpdate(JSONObject().put("requests", requests))
        return days.size
    }

    private fun checkHeaders(header: JSONArray?) {
        for ((column, expected) in HEADERS) {
            val actual = header?.opt(column - 'A')?.toString()?.trim().orEmpty()
            if (!actual.equals(expected, ignoreCase = true)) {
                throw SheetLayoutException(
                    "Column $column in the '$tab' tab is headed \"$actual\", but the app expects " +
                        "\"$expected\". Nothing was read or changed."
                )
            }
        }
    }

    private fun text(raw: Any?): String = when (raw) {
        null -> ""
        is Number -> if (raw.toDouble() % 1.0 == 0.0) raw.toLong().toString() else raw.toString()
        else -> raw.toString()
    }

    private fun colorOf(format: JSONObject?): Color? {
        val rgb = format?.optJSONObject("backgroundColorStyle")?.optJSONObject("rgbColor")
            ?: format?.optJSONObject("backgroundColor")
            ?: return null
        val r = rgb.optDouble("red", 0.0).toFloat()
        val g = rgb.optDouble("green", 0.0).toFloat()
        val b = rgb.optDouble("blue", 0.0).toFloat()
        if (r > 0.99f && g > 0.99f && b > 0.99f) return null // white = no colour
        return Color(r, g, b)
    }

    private companion object {
        val SHEETS_DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)
        val HEADERS = linkedMapOf('C' to "Date", 'D' to "Day", 'E' to "Task", 'F' to "Remarks", 'G' to "Is worth it?")
    }
}

internal const val COL_E = 4
internal const val COL_F = 5
internal const val COL_G = 6

/** The requests for one save, and what was done with the task (null when only the remarks changed). */
class SaveRequests(val requests: JSONArray, val plan: TaskPlan?)

/**
 * Builds the single batchUpdate for saving [remarks] (and, when allowed, [choice]) on [row].
 *
 * When the task is set or changed, the Remarks (F) and "Is worth it?" (G) cells get the task's
 * colour, like the rest of your sheet. A remarks-only edit leaves all colours alone, so any
 * highlight you added by hand stays.
 */
internal fun buildSaveRequests(
    data: TaskData,
    row: Int,
    status: DayStatus,
    remarks: String,
    choice: TaskChoice?,
): SaveRequests {
    val sheetId = data.sheetId
    val own = data.blockAt(row)
    val changeTask = choice != null && when (status) {
        DayStatus.New -> true
        DayStatus.Latest -> choice.name != own?.task
        else -> false
    }
    val requests = JSONArray()
    val remarksCell = JSONObject().put("userEnteredValue", JSONObject().put("stringValue", remarks))
    if (!changeTask) {
        requests.put(updateCell(sheetId, row, COL_F, remarksCell, "userEnteredValue"))
        return SaveRequests(requests, null)
    }

    val plan = data.plan(row, choice)
    // Changing the latest day's task: take the day out of its current block first.
    if (own != null && own.start < own.end) {
        requests.put(unmerge(sheetId, own.start, own.end))
        if (own.end - 1 > own.start) requests.put(merge(sheetId, own.start, own.end - 1))
    }
    val taskColor: Color? = when (plan) {
        is TaskPlan.Continue -> {
            // Clear this day's Task cell and merge it into the day before's block.
            requests.put(updateCell(sheetId, row, COL_E, JSONObject(), "userEnteredValue"))
            if (plan.block.start < plan.block.end) requests.put(unmerge(sheetId, plan.block.start, plan.block.end))
            requests.put(merge(sheetId, plan.block.start, row))
            plan.block.color
        }
        is TaskPlan.Resume -> {
            val format = plan.formatFrom?.let { data.formats[it.start] }
            requests.put(taskCell(sheetId, row, plan.name, format))
            plan.formatFrom?.color
        }
        is TaskPlan.Start -> {
            val format = JSONObject((plan.formatFrom?.let { data.formats[it.start] } ?: JSONObject()).toString())
            format.put("backgroundColor", colorJson(plan.color))
            format.put("backgroundColorStyle", JSONObject().put("rgbColor", colorJson(plan.color)))
            requests.put(taskCell(sheetId, row, plan.name, format))
            plan.color
        }
    }
    // Remarks and day count in the task's colour (or no fill, if the task has none).
    requests.put(updateCell(sheetId, row, COL_F, withFill(remarksCell, taskColor), FILL_FIELDS))
    val countCell = JSONObject().put("userEnteredValue", JSONObject().put("numberValue", plan.count))
    requests.put(updateCell(sheetId, row, COL_G, withFill(countCell, taskColor), FILL_FIELDS))
    return SaveRequests(requests, plan)
}

private const val FILL_FIELDS =
    "userEnteredValue,userEnteredFormat.backgroundColor,userEnteredFormat.backgroundColorStyle"

/** Adds a background colour to [cell]; with no colour, the fields mask clears any old fill. */
internal fun withFill(cell: JSONObject, color: Color?): JSONObject {
    if (color != null) {
        cell.put(
            "userEnteredFormat",
            JSONObject()
                .put("backgroundColor", colorJson(color))
                .put("backgroundColorStyle", JSONObject().put("rgbColor", colorJson(color))),
        )
    }
    return cell
}

/** The Task cell for a new block: the name, plus the formatting (colour, font, alignment). */
private fun taskCell(sheetId: Int, row: Int, name: String, format: JSONObject?): JSONObject {
    val cell = JSONObject().put("userEnteredValue", JSONObject().put("stringValue", name))
    if (format != null) cell.put("userEnteredFormat", format)
    return updateCell(sheetId, row, COL_E, cell, if (format != null) "userEnteredValue,userEnteredFormat" else "userEnteredValue")
}

private fun updateCell(sheetId: Int, row: Int, column: Int, cell: JSONObject, fields: String): JSONObject =
    updateColumn(sheetId, row, column, listOf(cell), fields)

/** Writes [cells] below each other, from [row] down. */
internal fun updateColumn(sheetId: Int, row: Int, column: Int, cells: List<JSONObject>, fields: String): JSONObject =
    JSONObject().put(
        "updateCells",
        JSONObject()
            .put("range", grid(sheetId, row, row + cells.size - 1, column))
            .put("rows", JSONArray(cells.map { JSONObject().put("values", JSONArray().put(it)) }))
            .put("fields", fields),
    )

internal fun merge(sheetId: Int, start: Int, end: Int): JSONObject = JSONObject().put(
    "mergeCells",
    JSONObject().put("range", grid(sheetId, start, end, COL_E)).put("mergeType", "MERGE_ALL"),
)

internal fun unmerge(sheetId: Int, start: Int, end: Int): JSONObject =
    JSONObject().put("unmergeCells", JSONObject().put("range", grid(sheetId, start, end, COL_E)))

/** Rows [startRow]..[endRow] (1-based, inclusive) of one column. */
internal fun grid(sheetId: Int, startRow: Int, endRow: Int, column: Int): JSONObject = JSONObject()
    .put("sheetId", sheetId)
    .put("startRowIndex", startRow - 1)
    .put("endRowIndex", endRow)
    .put("startColumnIndex", column)
    .put("endColumnIndex", column + 1)

internal fun colorJson(color: Color): JSONObject = JSONObject()
    .put("red", color.red.toDouble())
    .put("green", color.green.toDouble())
    .put("blue", color.blue.toDouble())

package com.example.helloworld

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

/** The task for days without work: any day whose remarks say "No work" belongs to it. */
object NoWork {
    const val TASK = "No work"

    /** Google Sheets' "light grey 1". */
    val COLOR = Color(0xFFD9D9D9)

    private val MENTION = Regex("""\bno[\s-]*work\b""", RegexOption.IGNORE_CASE)

    fun isTask(name: String?): Boolean = name?.trim().equals(TASK, ignoreCase = true)
    fun isMentionedIn(remarks: String): Boolean = MENTION.containsMatchIn(remarks)
}

/** The [misplacedNoWork] days after [leftUntil] (an epoch day): the ones you haven't chosen to leave where they are. */
fun TaskData.misplacedNoWork(leftUntil: Long): List<TaskRow> = misplacedNoWork.filter { it.date.toEpochDay() > leftUntil }

/** Days whose remarks say "No work" but that belong to another task, oldest first. */
val TaskData.misplacedNoWork: List<TaskRow>
    get() = blocks.filterNot { NoWork.isTask(it.task) }
        .flatMap { block -> (block.start..block.end).mapNotNull(::row) }
        .filter { NoWork.isMentionedIn(it.remarks) }
        .sortedBy { it.row }

/** What choosing "No work" for a day means: the task you already have, or a new grey one. */
fun TaskData.noWorkChoice(): TaskChoice =
    tasks.firstOrNull { NoWork.isTask(it.task) }?.let { TaskChoice.Existing(it.task) } ?: TaskChoice.New(NoWork.TASK, NoWork.COLOR)

/**
 * The single batchUpdate that moves [days] (every [misplacedNoWork] day, unless told otherwise) to the task "No work". The merged
 * Task cells around those days are split, days in a row share one cell, and their Remarks and
 * "Is worth it?" cells turn the task's colour. The other tasks' day counts drop by the days they
 * lost. Remarks and everything else stay as they are. Empty when there's nothing to move.
 */
internal fun buildNoWorkRequests(data: TaskData, days: List<TaskRow> = data.misplacedNoWork): JSONArray {
    val requests = JSONArray()
    val moving = days.map { it.row }.toSet()
    if (moving.isEmpty()) return requests
    val sheetId = data.sheetId
    val known = data.tasks.firstOrNull { NoWork.isTask(it.task) }
    val name = known?.task ?: NoWork.TASK
    val color = known?.color ?: NoWork.COLOR

    /** A Task cell as it will be: rows [start]..[end], made from the block [from]. */
    class Piece(val start: Int, var end: Int, val task: String, val from: TaskBlock)

    val pieces = mutableListOf<Piece>()
    for (block in data.blocks.sortedBy { it.start }) {
        for (row in block.start..block.end) {
            val task = if (row in moving) name else block.task
            val last = pieces.lastOrNull()
            if (last != null && last.end == row - 1 && last.task == task && (last.from == block || NoWork.isTask(task))) {
                last.end = row
            } else {
                pieces += Piece(row, row, task, block)
            }
        }
    }
    fun Piece.isUnchanged() = start == from.start && end == from.end && task == from.task

    val kept = pieces.filter { it.isUnchanged() }.map { it.from }.toSet()
    data.blocks.filter { it !in kept && it.start < it.end }.forEach { requests.put(unmerge(sheetId, it.start, it.end)) }
    for (piece in pieces.filterNot { it.isUnchanged() }) {
        val base = data.formats[piece.from.start]
        val format = JSONObject((base ?: JSONObject()).toString())
        // A line on every side, so each new cell is closed off like the merged one was.
        format.optJSONObject("borders")?.let { borders ->
            val line = SIDES.firstNotNullOfOrNull { borders.optJSONObject(it) }
            if (line != null) SIDES.forEach { borders.put(it, line) }
        }
        if (piece.task == name) {
            format.put("backgroundColor", colorJson(color))
            format.put("backgroundColorStyle", JSONObject().put("rgbColor", colorJson(color)))
        }
        val cells = (piece.start..piece.end).map { row ->
            JSONObject().put("userEnteredFormat", format).apply {
                if (row == piece.start) put("userEnteredValue", JSONObject().put("stringValue", piece.task))
            }
        }
        requests.put(updateColumn(sheetId, piece.start, COL_E, cells, "userEnteredValue,userEnteredFormat"))
        if (piece.start < piece.end) requests.put(merge(sheetId, piece.start, piece.end))
    }

    for (run in runsOf(moving.sorted())) {
        val fill = withFill(JSONObject(), color)
        requests.put(
            JSONObject().put(
                "repeatCell",
                JSONObject()
                    .put("range", grid(sheetId, run.first, run.last, COL_F).put("endColumnIndex", COL_G + 1))
                    .put("cell", fill)
                    .put("fields", "userEnteredFormat.backgroundColor,userEnteredFormat.backgroundColorStyle"),
            ),
        )
    }

    val counts = newCounts(data, moving)
    for (run in runsOf(counts.keys.sorted())) {
        val cells = run.map { JSONObject().put("userEnteredValue", JSONObject().put("numberValue", counts.getValue(it))) }
        requests.put(updateColumn(sheetId, run.first, COL_G, cells, "userEnteredValue"))
    }
    return requests
}

private val SIDES = listOf("bottom", "top", "right", "left")

/** The day counts that change, by row: "No work" counts from 1, other tasks lose the days that move. */
private fun newCounts(data: TaskData, moving: Set<Int>): Map<Int, Int> {
    val lost = mutableMapOf<String, Int>()
    var noWork = 0
    val changed = mutableMapOf<Int, Int>()
    for (block in data.blocks.sortedBy { it.start }) {
        for (number in block.start..block.end) {
            val row = data.row(number) ?: continue
            if (number in moving) lost[block.task] = (lost[block.task] ?: 0) + 1
            val count = if (number in moving || NoWork.isTask(block.task)) ++noWork else row.count?.minus(lost[block.task] ?: 0)
            if (count != null && count != row.count) changed[number] = count
        }
    }
    return changed
}

/** Splits sorted row numbers into unbroken runs. */
private fun runsOf(rows: List<Int>): List<IntRange> {
    val runs = mutableListOf<IntRange>()
    for (row in rows) {
        val last = runs.lastOrNull()
        if (last != null && last.last == row - 1) runs[runs.lastIndex] = last.first..row else runs += row..row
    }
    return runs
}

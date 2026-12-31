package com.example.helloworld

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import java.time.LocalDate

/** A run of days on one task: the merged Task cell E[start]..E[end] (a single cell when start == end). */
data class TaskBlock(val start: Int, val end: Int, val task: String, val color: Color?)

/** One date row of the tab: its remarks (F) and "Is worth it?" day count (G). */
data class TaskRow(val row: Int, val date: LocalDate, val remarks: String, val count: Int?)

/** What you picked for a day's task. */
sealed interface TaskChoice {
    val name: String
    data class Existing(override val name: String) : TaskChoice
    data class New(override val name: String, val color: Color) : TaskChoice
}

/** What saving a task for a day will do in the sheet. */
sealed interface TaskPlan {
    val name: String
    val count: Int

    /** Same task as the day before: the Task cell merges into that block. */
    data class Continue(val block: TaskBlock, override val count: Int) : TaskPlan {
        override val name: String get() = block.task
    }

    /** A task you worked on before, after a break: a new block in its colour; the count carries on. */
    data class Resume(override val name: String, val formatFrom: TaskBlock?, override val count: Int) : TaskPlan

    /** A brand-new task: a new block in the colour you chose, starting at day 1. */
    data class Start(override val name: String, val color: Color, val formatFrom: TaskBlock?) : TaskPlan {
        override val count: Int get() = 1
    }
}

/** Where a date stands, which decides what the screen lets you do. */
sealed interface DayStatus {
    /** The tab has no row for this date. */
    data object Missing : DayStatus

    /** An earlier day is still empty; fill [firstEmpty] first so merges and counts stay right. */
    data class Blocked(val firstEmpty: LocalDate) : DayStatus

    /** Empty, but later days are already filled; set this one in the sheet itself. */
    data object GapInPast : DayStatus

    /** The next day to fill. */
    data object New : DayStatus

    /** Your most recent filled day: remarks and task can both change. */
    data object Latest : DayStatus

    /** An older filled day: only the remarks can change. */
    data object Past : DayStatus
}

/** Everything read from the Daily Tasks 2026 tab. [formats] holds each block's first-cell format. */
class TaskData(
    val sheetId: Int,
    val rows: List<TaskRow>,
    val blocks: List<TaskBlock>,
    val formats: Map<Int, JSONObject>,
) {
    private val byDate = rows.associateBy { it.date }
    private val byRow = rows.associateBy { it.row }

    /** The year this tab is for: the year of its dates. Null for a tab without any. */
    val year: Int? = rows.firstOrNull()?.date?.year

    fun row(date: LocalDate): TaskRow? = byDate[date]
    fun row(number: Int): TaskRow? = byRow[number]
    fun blockAt(row: Int): TaskBlock? = blocks.firstOrNull { row in it.start..it.end }

    /** The last row that belongs to a task. */
    val lastFilledRow: Int? = blocks.maxOfOrNull { it.end }

    /** Every task name, most recently used first. */
    val tasks: List<TaskBlock> = blocks
        .groupBy { it.task }
        .map { (_, group) -> group.maxBy { it.end } }
        .sortedByDescending { it.end }

    fun status(date: LocalDate): DayStatus {
        val row = row(date)?.row ?: return DayStatus.Missing
        val last = lastFilledRow
        val filled = blockAt(row) != null
        return when {
            filled && row == last -> DayStatus.Latest
            filled -> DayStatus.Past
            last == null || row == last + 1 -> DayStatus.New
            row > last + 1 -> DayStatus.Blocked(row(last + 1)?.date ?: date)
            else -> DayStatus.GapInPast
        }
    }

    /** The highest day count [task] reached before [row]. */
    fun lastCount(task: String, row: Int): Int = blocks
        .filter { it.task == task && it.start < row }
        .flatMap { it.start..minOf(it.end, row - 1) }
        .mapNotNull { byRow[it]?.count }
        .maxOrNull() ?: 0

    /** What choosing [choice] for [row] would write, as if [row] weren't part of any task yet. */
    fun plan(row: Int, choice: TaskChoice): TaskPlan {
        val own = blockAt(row)
        // The day before's block, with this row taken out of it if they're the same block.
        val previous = blockAt(row - 1)?.let { if (it == own) it.copy(end = row - 1) else it }
        return when (choice) {
            is TaskChoice.Existing ->
                if (previous != null && previous.task == choice.name) {
                    val before = byRow[row - 1]?.count ?: lastCount(choice.name, row)
                    TaskPlan.Continue(previous, before + 1)
                } else {
                    val latest = blocks.filter { it.task == choice.name && it.start < row && it != own }.maxByOrNull { it.end }
                    TaskPlan.Resume(choice.name, latest, lastCount(choice.name, row) + 1)
                }
            is TaskChoice.New -> TaskPlan.Start(
                name = choice.name,
                color = choice.color,
                formatFrom = previous ?: blocks.lastOrNull { it.start < row && it != own },
            )
        }
    }
}

/** Google Sheets' light colours, for new tasks. */
val TASK_COLORS = listOf(
    Color(0xFFF4CCCC), Color(0xFFFCE5CD), Color(0xFFFFF2CC), Color(0xFFD9EAD3), Color(0xFFD0E0E3),
    Color(0xFFC9DAF8), Color(0xFFCFE2F3), Color(0xFFD9D2E9), Color(0xFFEAD1DC),
    Color(0xFFEA9999), Color(0xFFF9CB9C), Color(0xFFFFE599), Color(0xFFB6D7A8), Color(0xFFA2C4C9),
    Color(0xFFA4C2F4), Color(0xFF9FC5E8), Color(0xFFB4A7D6), Color(0xFFD5A6BD),
)

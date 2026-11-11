package com.example.helloworld

import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import java.time.YearMonth

/**
 * Days spent on one task in a period. Every day the task's cell covers counts, weekends too, the
 * same way the sheet's "Is worth it?" column (G) counts them.
 */
data class TaskTotal(
    val task: String,
    val color: Color?,
    val days: Int,
    /** How many separate stretches of days in a row. */
    val stretches: Int,
    val longest: DayRun,
    val lastDay: LocalDate,
)

/** The task of the last filled day, and how long you've been on it. */
data class CurrentTask(
    val task: String,
    val color: Color?,
    val since: LocalDate,
    val daysInARow: Int,
    /** All of 2026, like the sheet's day count. */
    val totalDays: Int,
)

/** Days per task in [month], or in the whole year when [month] is null. Read-only. */
class TaskStats(data: TaskData, val month: YearMonth?) {

    /** A run of days on one task, with the date of each day. */
    private class Stretch(val task: String, val dates: List<LocalDate>)

    private val stretches: List<Stretch> = run {
        // Touching blocks of the same task (cells typed again instead of merged) are one stretch.
        val joined = mutableListOf<TaskBlock>()
        for (block in data.blocks.sortedBy { it.start }) {
            val previous = joined.lastOrNull()
            if (previous != null && previous.task == block.task && previous.end + 1 == block.start) {
                joined[joined.lastIndex] = previous.copy(end = block.end)
            } else {
                joined += block
            }
        }
        joined.map { block -> Stretch(block.task, (block.start..block.end).mapNotNull { data.row(it)?.date }) }
            .filter { it.dates.isNotEmpty() }
    }

    /** Each task's colour is the colour of its latest block. */
    private val colors: Map<String, Color?> = data.tasks.associate { it.task to it.color }

    /** Most days first; equal days, the more recent task first. */
    val totals: List<TaskTotal> = stretches
        .map { stretch -> stretch.task to stretch.dates.filter { month == null || YearMonth.from(it) == month } }
        .filter { (_, dates) -> dates.isNotEmpty() }
        .groupBy({ it.first }, { it.second })
        .map { (task, runs) ->
            val longest = runs.maxBy { it.size } // ties keep the earliest
            TaskTotal(
                task = task,
                color = colors[task],
                days = runs.sumOf { it.size },
                stretches = runs.size,
                longest = DayRun(longest.first(), longest.last()),
                lastDay = runs.last().last(),
            )
        }
        .sortedWith(compareByDescending<TaskTotal> { it.days }.thenByDescending { it.lastDay })

    val daysLogged: Int = totals.sumOf { it.days }

    val current: CurrentTask? = stretches.lastOrNull()?.let { last ->
        CurrentTask(
            task = last.task,
            color = colors[last.task],
            since = last.dates.first(),
            daysInARow = last.dates.size,
            totalDays = stretches.filter { it.task == last.task }.sumOf { it.dates.size },
        )
    }
}

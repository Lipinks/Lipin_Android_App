package com.example.helloworld

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * Checks what the Tasks screen would write, using the real layout of rows 279–320 of
 * "Daily Tasks 2026" (Observability, Webserver, LogAgent, Webserver, then empty days).
 */
class TaskPlanTest {

    private val webColor = Color(0xFFFCE5CD)
    private val obsColor = Color(0xFFCFE2F3)
    private val logColor = Color(0xFFD9EAD3)

    private val observability = TaskBlock(279, 281, "Observability", obsColor)
    private val webserverOct = TaskBlock(282, 301, "Webserver", webColor)
    private val logAgent = TaskBlock(302, 304, "LogAgent upgrade in Log360 cloud", logColor)
    private val webserverNov = TaskBlock(305, 310, "Webserver", webColor)

    // Row 279 is 5 Oct 2026; one row per day. Counts as in the sheet; rows 311+ are empty.
    private val counts: Map<Int, Int> =
        (279..281).associateWith { 125 + (it - 279) } +
            (282..301).associateWith { 85 + (it - 282) } +
            (302..304).associateWith { 1 + (it - 302) } +
            (305..310).associateWith { 105 + (it - 305) }

    private val data = TaskData(
        sheetId = 0,
        rows = (279..320).map { row ->
            TaskRow(row, LocalDate.of(2026, 10, 5).plusDays((row - 279).toLong()), if (row <= 310) "work" else "", counts[row])
        },
        blocks = listOf(observability, webserverOct, logAgent, webserverNov),
        formats = emptyMap(),
    )

    private fun date(row: Int): LocalDate = LocalDate.of(2026, 10, 5).plusDays((row - 279).toLong())

    @Test
    fun statusFollowsTheOrderOfDays() {
        assertEquals(LocalDate.of(2026, 11, 6), date(311))
        assertEquals(DayStatus.New, data.status(date(311)))
        assertEquals(DayStatus.Blocked(date(311)), data.status(date(312)))
        assertEquals(DayStatus.Latest, data.status(date(310)))
        assertEquals(DayStatus.Past, data.status(date(309)))
        assertEquals(DayStatus.Missing, data.status(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun sameTaskAsDayBeforeMergesAndCountsOn() {
        // Your example: Friday 6 Nov (row 311), Webserver → merge E305:E311, "Is worth it?" 111.
        assertEquals(TaskPlan.Continue(webserverNov, 111), data.plan(311, TaskChoice.Existing("Webserver")))
    }

    @Test
    fun earlierTaskAfterABreakStartsANewBlockAndKeepsItsCount() {
        assertEquals(
            TaskPlan.Resume("Observability", observability, 128),
            data.plan(311, TaskChoice.Existing("Observability")),
        )
        assertEquals(
            TaskPlan.Resume("LogAgent upgrade in Log360 cloud", logAgent, 4),
            data.plan(311, TaskChoice.Existing("LogAgent upgrade in Log360 cloud")),
        )
    }

    @Test
    fun newTaskStartsAtDayOne() {
        val plan = data.plan(311, TaskChoice.New("Http server", Color(0xFFF4CCCC)))
        assertEquals(TaskPlan.Start("Http server", Color(0xFFF4CCCC), webserverNov), plan)
        assertEquals(1, plan.count)
    }

    @Test
    fun changingTheLatestDayTakesItOutOfItsBlockFirst() {
        // Row 310 is the last Webserver day; switching it to LogAgent resumes LogAgent at day 4.
        assertEquals(
            TaskPlan.Resume("LogAgent upgrade in Log360 cloud", logAgent, 4),
            data.plan(310, TaskChoice.Existing("LogAgent upgrade in Log360 cloud")),
        )
        // Keeping Webserver on row 310 means continuing the block up to 309: still day 110.
        assertEquals(
            TaskPlan.Continue(webserverNov.copy(end = 309), 110),
            data.plan(310, TaskChoice.Existing("Webserver")),
        )
    }
}

package com.example.helloworld

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * Days per task, checked against the Daily Tasks 2026 blocks up to 5 Nov (rows 2–310, one row per
 * day from 1 Jan). The sheet's own day counts (G) agree: Webserver reached 110, Observability 127.
 */
class TaskStatsTest {

    private val web = Color(0xFFFCE5CD)
    private val obs = Color(0xFFCFE2F3)

    private val blocks = listOf(
        TaskBlock(2, 4, "ADMP CSP Compatability in ADSF", Color(0xFFFFF2CC)),
        TaskBlock(5, 21, "Taskengine task distribution", obs),
        TaskBlock(22, 33, "Hacksaw violations fixing", Color(0xFFF9CB9C)),
        TaskBlock(34, 37, "Taskengine task distribution", obs),
        TaskBlock(38, 38, "Vertx analysis", Color(0xFFD9EAD3)),
        TaskBlock(39, 39, "ADMP CSP Compatability in ADSF", Color(0xFFFFF2CC)),
        TaskBlock(40, 40, "Vertx analysis", Color(0xFFD9EAD3)),
        TaskBlock(41, 67, "Support", Color(0xFFEAD1DC)),
        TaskBlock(68, 103, "Webserver", web),
        TaskBlock(104, 168, "Observability", obs),
        TaskBlock(169, 178, "Webserver", web),
        TaskBlock(179, 181, "Application Container - Karaf", Color(0xFFD9EAD3)),
        TaskBlock(182, 182, "Webserver", web),
        TaskBlock(183, 205, "Observability", obs),
        TaskBlock(206, 226, "Webserver", web),
        TaskBlock(227, 243, "Observability", obs),
        TaskBlock(244, 253, "Webserver", web),
        TaskBlock(254, 256, "Observability", obs),
        TaskBlock(257, 257, "Webserver", web),
        TaskBlock(258, 260, "Observability", obs),
        TaskBlock(261, 261, "Webserver", web),
        TaskBlock(262, 266, "Observability", obs),
        TaskBlock(267, 268, "Webserver", web),
        TaskBlock(269, 270, "Observability", obs),
        TaskBlock(271, 271, "Webserver", web),
        TaskBlock(272, 277, "Observability", obs),
        TaskBlock(278, 278, "Webserver", web),
        TaskBlock(279, 281, "Observability", obs),
        TaskBlock(282, 301, "Webserver", web),
        TaskBlock(302, 304, "LogAgent upgrade in Log360 cloud", Color(0xFFD9EAD3)),
        TaskBlock(305, 310, "Webserver", web),
    )

    /** Rows 2–320 hold 1 Jan to 15 Nov; the last ten days have no task yet. */
    private val data = TaskData(
        sheetId = 0,
        rows = (2..320).map { row -> TaskRow(row, LocalDate.of(2026, 1, 1).plusDays(row - 2L), "", null) },
        blocks = blocks,
        formats = emptyMap(),
    )

    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth)

    @Test
    fun wholeYearMatchesTheSheetsDayCounts() {
        val stats = TaskStats(data, month = null)
        assertEquals(
            listOf(
                "Observability" to 127,
                "Webserver" to 110,
                "Support" to 27,
                "Taskengine task distribution" to 21,
                "Hacksaw violations fixing" to 12,
                "ADMP CSP Compatability in ADSF" to 4,
                // Three days each: the more recent one first.
                "LogAgent upgrade in Log360 cloud" to 3,
                "Application Container - Karaf" to 3,
                "Vertx analysis" to 2,
            ),
            stats.totals.map { it.task to it.days },
        )
        assertEquals(309, stats.daysLogged)

        val webserver = stats.totals.first { it.task == "Webserver" }
        assertEquals(12, webserver.stretches)
        assertEquals(DayRun(day(3, 8), day(4, 12)), webserver.longest)
        assertEquals(36, webserver.longest.days)
        assertEquals(web, webserver.color)
        assertEquals(65, stats.totals.first().longest.days)
    }

    @Test
    fun oneMonthOnlyCountsItsOwnDays() {
        val october = TaskStats(data, YearMonth.of(2026, 10))
        assertEquals(
            listOf("Webserver" to 22, "Observability" to 6, "LogAgent upgrade in Log360 cloud" to 3),
            october.totals.map { it.task to it.days },
        )
        assertEquals(31, october.daysLogged)
        val webserver = october.totals.first()
        // 4 Oct, 8–27 Oct, and 31 Oct (that stretch carries on into November).
        assertEquals(3, webserver.stretches)
        assertEquals(DayRun(day(10, 8), day(10, 27)), webserver.longest)
        assertEquals(emptyList<TaskTotal>(), TaskStats(data, YearMonth.of(2026, 12)).totals)
    }

    @Test
    fun currentTaskIsTheLastFilledDay() {
        val current = TaskStats(data, YearMonth.of(2026, 3)).current
        assertEquals(CurrentTask("Webserver", web, since = day(10, 31), daysInARow = 6, totalDays = 110), current)
        assertEquals(null, TaskStats(TaskData(0, data.rows, emptyList(), emptyMap()), null).current)
    }

    @Test
    fun touchingCellsOfTheSameTaskAreOneStretch() {
        // Two unmerged cells typed with the same task, then a merged block straight after.
        val typed = TaskData(
            0, data.rows,
            listOf(TaskBlock(2, 2, "Support", null), TaskBlock(3, 3, "Support", null), TaskBlock(4, 9, "Support", null)),
            emptyMap(),
        )
        val support = TaskStats(typed, null).totals.single()
        assertEquals(8, support.days)
        assertEquals(1, support.stretches)
        assertEquals(DayRun(day(1, 1), day(1, 8)), support.longest)
    }
}

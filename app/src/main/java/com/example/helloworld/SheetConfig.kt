package com.example.helloworld

import java.time.LocalDate
import java.time.LocalDateTime

/** Your expenses sheet ("Lipin's Expenses"). */
object ExpenseConfig {
    /**
     * The long code in the expenses sheet's address:
     * https://docs.google.com/spreadsheets/d/<SPREADSHEET_ID>/edit
     */
    const val SPREADSHEET_ID = "1_u4_oU-J7m4UKe4qG28udfKkYJwl-xQJzgnOoiJgCwM"

    /** The tab the app reads and writes for a year: "DE 2026", "DE 2027" and so on. You add each new year's tab yourself. */
    fun tabName(year: Int): String = "DE $year"

    val isConfigured: Boolean get() = !SPREADSHEET_ID.startsWith("PASTE_")
}

/** Your Tasks sheet. */
object TaskConfig {
    /** The long code in the Tasks sheet's address. */
    const val SPREADSHEET_ID = "17cpjSko2sxtqHkXh6ggjxHghK-Dj8niSPNvJh6CnGPM"

    /** The tab the app reads and writes for a year: "Daily Tasks 2026", "Daily Tasks 2027" and so on. */
    fun tabName(year: Int): String = "Daily Tasks $year"
}

/** Which Google Sheet the app works with, and a few rules about it. */
object SheetConfig {
    /**
     * The long code in your sheet's address:
     * https://docs.google.com/spreadsheets/d/<SPREADSHEET_ID>/edit
     */
    const val SPREADSHEET_ID = "1mat-8kSpNP6JY3QnVLCT8WdcDL3IIGn6f863GLDRUOg"

    /** The first year whose tabs are laid out the way the app expects. */
    const val FIRST_YEAR = 2026

    /**
     * The tab with a year's days: "DR 2026", "DR 2027" and so on. You add each new year's tab to the
     * sheet yourself, laid out like the year before; the app finds it by this name.
     */
    fun tabName(year: Int): String = "DR $year"

    /** The first and last dates the app can open: from the first year's start to the end of this year. */
    val FIRST_DAY: LocalDate = LocalDate.of(FIRST_YEAR, 1, 1)
    val LAST_DAY: LocalDate get() = lastDay(logicalDate())

    /** The end of [today]'s year. */
    fun lastDay(today: LocalDate): LocalDate = LocalDate.of(maxOf(today.year, FIRST_YEAR), 12, 31)

    /** This year, for the pages that show one year at a time. */
    val thisYear: Int get() = logicalToday().year

    fun isInRange(date: LocalDate): Boolean = !date.isBefore(FIRST_DAY) && !date.isAfter(LAST_DAY)

    /** Moves a date the app can't open to the nearest one it can. */
    fun clamp(date: LocalDate): LocalDate {
        val last = LAST_DAY
        return when {
            date.isBefore(FIRST_DAY) -> FIRST_DAY
            date.isAfter(last) -> last
            else -> date
        }
    }

    /**
     * Before this hour the app still opens on yesterday, so a bedtime entered after
     * midnight lands in the right day's row.
     */
    const val DAY_STARTS_AT_HOUR = 4

    /** What time it is. Tests put their own here. */
    internal var clock: () -> LocalDateTime = { LocalDateTime.now() }

    /** The date on the calendar, which changes at midnight. */
    fun calendarToday(): LocalDate = clock().toLocalDate()

    /** The routine day [now] belongs to: before 4 AM it's still the day before. Not limited to the dates the app can open. */
    fun logicalDate(now: LocalDateTime = clock()): LocalDate =
        if (now.hour < DAY_STARTS_AT_HOUR) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** The day the app opens on (kept within the dates it can open). */
    fun logicalToday(): LocalDate = clamp(logicalDate())
}

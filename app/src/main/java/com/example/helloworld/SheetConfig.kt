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

    /** The tab the app reads and writes. */
    const val TAB_NAME = "DE 2026"

    val isConfigured: Boolean get() = !SPREADSHEET_ID.startsWith("PASTE_")
}

/** Your Tasks sheet. */
object TaskConfig {
    /** The long code in the Tasks sheet's address. */
    const val SPREADSHEET_ID = "17cpjSko2sxtqHkXh6ggjxHghK-Dj8niSPNvJh6CnGPM"

    /** The tab the app reads and writes. */
    const val TAB_NAME = "Daily Tasks 2026"
}

/** Which Google Sheet the app works with, and a few rules about it. */
object SheetConfig {
    /**
     * The long code in your sheet's address:
     * https://docs.google.com/spreadsheets/d/<SPREADSHEET_ID>/edit
     */
    const val SPREADSHEET_ID = "1mat-8kSpNP6JY3QnVLCT8WdcDL3IIGn6f863GLDRUOg"

    /** The tab the app reads and writes. The app only works with 2026. */
    const val TAB_NAME = "DR 2026"

    /** The first and last dates the app can open. */
    val FIRST_DAY: LocalDate = LocalDate.of(2026, 1, 1)
    val LAST_DAY: LocalDate = LocalDate.of(2026, 12, 31)

    fun isInRange(date: LocalDate): Boolean = !date.isBefore(FIRST_DAY) && !date.isAfter(LAST_DAY)

    /** Moves a date outside 2026 to the nearest 2026 date. */
    fun clamp(date: LocalDate): LocalDate = when {
        date.isBefore(FIRST_DAY) -> FIRST_DAY
        date.isAfter(LAST_DAY) -> LAST_DAY
        else -> date
    }

    /**
     * Whether Daily entry shows the SE day tick (column AE). Hidden for now; set this to true to
     * bring it back. The sheet's column and its analytics stay as they are either way.
     */
    const val SHOW_SE_DAY = false

    /**
     * Before this hour the app still opens on yesterday, so a bedtime entered after
     * midnight lands in the right day's row.
     */
    const val DAY_STARTS_AT_HOUR = 4

    /** The routine day [now] belongs to: before 4 AM it's still the day before. Not limited to 2026. */
    fun logicalDate(now: LocalDateTime = LocalDateTime.now()): LocalDate =
        if (now.hour < DAY_STARTS_AT_HOUR) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** The day the app opens on (kept within 2026). */
    fun logicalToday(): LocalDate = clamp(logicalDate())
}

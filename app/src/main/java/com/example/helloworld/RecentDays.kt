package com.example.helloworld

import java.time.LocalDate

/** A recent day whose progress bar isn't full, like 9 / 12. */
data class IncompleteDay(val date: LocalDate, val filled: Int, val total: Int)

/** The "incomplete days" marker: which of the last 7 days still have progress entries missing. */
object RecentDays {
    const val COUNT = 7

    /** The 7 days before [today], oldest first, leaving out any before or after 2026. */
    fun window(today: LocalDate): List<LocalDate> =
        (COUNT downTo 1).map { today.minusDays(it.toLong()) }.filter { SheetConfig.isInRange(it) }

    /**
     * The days in [dates] whose progress fields (14 on weekdays; wake up, T-shirt, shorts and sleep
     * on weekends and holidays) aren't all filled. [games] are the Game dropdown's choices, which
     * tell a holiday's reason from a game. Days without a row in the sheet are left out.
     */
    fun incomplete(entries: Map<LocalDate, DayEntry>, dates: List<LocalDate>, games: List<String>): List<IncompleteDay> =
        dates.mapNotNull { date ->
            val entry = entries[date] ?: return@mapNotNull null
            val fields = entry.progressFields(date, games)
            val filled = entry.filledCount(fields)
            if (filled < fields.size) IncompleteDay(date, filled, fields.size) else null
        }
}

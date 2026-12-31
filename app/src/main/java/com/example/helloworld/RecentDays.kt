package com.example.helloworld

import java.time.LocalDate

/** How far a day's progress bar has got, like 9 / 12. */
data class DayProgress(val date: LocalDate, val filled: Int, val total: Int) {
    val isComplete: Boolean get() = filled >= total
}

/** The days strip: how complete each of the last 7 days is, so unfinished ones stand out. */
object RecentDays {
    const val COUNT = 7

    /** The 7 days before [today], oldest first, leaving out any the app has no sheet for. */
    fun window(today: LocalDate): List<LocalDate> =
        (COUNT downTo 1).map { today.minusDays(it.toLong()) }.filter { SheetConfig.isInRange(it) }

    /**
     * How many of each day's progress fields (14 on weekdays; wake up, T-shirt, shorts and sleep
     * on weekends and holidays) are filled. [games] are the Game dropdown's choices, which tell a
     * holiday's reason from a game. Days without a row in the sheet are left out.
     */
    fun progress(entries: Map<LocalDate, DayEntry>, dates: List<LocalDate>, games: List<String>): List<DayProgress> =
        dates.mapNotNull { date ->
            val entry = entries[date] ?: return@mapNotNull null
            val fields = entry.progressFields(date, games)
            DayProgress(date, entry.filledCount(fields), fields.size)
        }

    /** The days in [dates] with something still missing. */
    fun incomplete(entries: Map<LocalDate, DayEntry>, dates: List<LocalDate>, games: List<String>): List<DayProgress> =
        progress(entries, dates, games).filterNot { it.isComplete }
}

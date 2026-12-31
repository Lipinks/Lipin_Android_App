package com.example.helloworld

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/** The values analytics needs from one day's row. */
data class DayRecord(
    val date: LocalDate,
    val wakeUp: LocalTime?,
    val sleep: LocalTime?,
    val officeIn: LocalTime?,
    val officeOut: LocalTime?,
    val lunchFrom: LocalTime?,
    val lunchTo: LocalTime?,
    val snacksFrom: LocalTime?,
    val snacksTo: LocalTime?,
    val cycling: Boolean,
    val book: Boolean,
    /** Column AD ("LNS") is ticked. */
    val lns: Boolean,
)

/** Days in a row, [start] to [end] inclusive. */
data class DayRun(val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt()
    val dates: List<LocalDate> get() = (0L until days).map(start::plusDays)
}

/**
 * The widget's "Days without ⏳" bar. [current] is today's run of days without ⏳, counting
 * today until it's ticked (the same number as "days since last ⏳" in Analytics). [longest] is the
 * longest run of the year that ended before the current one started, so the current run can beat it.
 */
data class LnsStreak(val current: Int, val longest: Int) {
    /** The current run is longer than every earlier run this year. */
    val isRecord: Boolean get() = current > longest

    /** The current run is exactly as long as the longest earlier run. */
    val isTie: Boolean get() = current > 0 && current == longest

    /** How full the bar is, from 0 to 1. */
    val progress: Float get() = when {
        isRecord -> 1f
        longest == 0 -> 0f
        else -> current.toFloat() / longest
    }

    /**
     * This run as it would be on [day], if it was worked out on [computedFor]: each day in
     * between adds one, since no ⏳ can be ticked there without the app refreshing the widget.
     * It stops at the end of its year, where the next year's count begins.
     */
    fun on(computedFor: LocalDate, day: LocalDate): LnsStreak {
        val days = ChronoUnit.DAYS.between(computedFor, minOf(day, LocalDate.of(computedFor.year, 12, 31)))
        return if (days > 0) copy(current = current + days.toInt()) else this
    }

    companion object {
        /** Works the runs out from the days of [today]'s year whose ⏳ is ticked, up to [today]. */
        fun of(lnsDates: Set<LocalDate>, today: LocalDate): LnsStreak {
            var run = 0
            var longest = 0
            var day = LocalDate.of(today.year, 1, 1)
            while (!day.isAfter(today)) {
                if (day in lnsDates) {
                    longest = maxOf(longest, run)
                    run = 0
                } else {
                    run++
                }
                day = day.plusDays(1)
            }
            return LnsStreak(current = run, longest = longest)
        }
    }
}

/** One point on a time chart. [minutes] is minutes after midnight (bedtimes can go past 1440). */
data class ChartPoint(val date: LocalDate, val minutes: Int)

/** Everything the Analytics screen shows for one month. */
class MonthStats(val month: YearMonth, records: List<DayRecord>, today: LocalDate) {

    /** The month's days, in date order. */
    val days: List<DayRecord> = records.filter { YearMonth.from(it.date) == month }.sortedBy { it.date }

    private val byDate: Map<LocalDate, DayRecord> = records.associateBy { it.date }

    val lnsDays: Int = days.count { it.lns }

    /** The longest run of days in a row without LNS in this month, up to today. */
    val longestWithoutLnsInMonth: DayRun? = longestRunWithoutLns(
        from = month.atDay(1),
        to = month.atEndOfMonth().let { if (it.isAfter(today)) today else it },
    )

    /** The same for the whole of the month's year, up to today. */
    val longestWithoutLnsInYear: DayRun? = longestRunWithoutLns(
        from = LocalDate.of(month.year, 1, 1),
        to = LocalDate.of(month.year, 12, 31).let { if (it.isAfter(today)) today else it },
    )

    /** The most recent LNS day up to today, in any month. */
    val lastLnsDay: LocalDate? = records
        .filter { it.lns && !it.date.isAfter(today) }
        .maxByOrNull { it.date.toEpochDay() }
        ?.date

    val daysSinceLastLns: Long? = lastLnsDay?.let { ChronoUnit.DAYS.between(it, today) }

    val cyclingDays: Int = days.count { it.cycling }
    val bookDays: Int = days.count { it.book }

    val wakeUp: List<ChartPoint> = points { it.wakeUp?.let(::minutesOfDay) }
    val sleep: List<ChartPoint> = points { it.sleep?.let(::bedtimeMinutes) }
    val officeIn: List<ChartPoint> = points { it.officeIn?.let(::minutesOfDay) }
    val officeOut: List<ChartPoint> = points { it.officeOut?.let(::minutesOfDay) }

    /**
     * Hours slept, like column AA of your sheet: this morning's wake-up minus last night's
     * bedtime (the Sleep time in the day before's row).
     */
    val sleepHours: List<ChartPoint> = days.mapNotNull { day ->
        val wake = day.wakeUp ?: return@mapNotNull null
        val bedtime = byDate[day.date.minusDays(1)]?.sleep ?: return@mapNotNull null
        minutesBetween(bedtime, wake)?.let { ChartPoint(day.date, it) }
    }

    val averageLunchMinutes: Int? = days.mapNotNull { minutesBetween(it.lunchFrom, it.lunchTo) }.averageOrNull()
    val averageSnacksMinutes: Int? = days.mapNotNull { minutesBetween(it.snacksFrom, it.snacksTo) }.averageOrNull()
    val averageOfficeMinutes: Int? = days.mapNotNull { minutesBetween(it.officeIn, it.officeOut) }.averageOrNull()

    /** Like column U ("Actual W.Hrs"): time in office minus lunch and snacks. */
    val averageActualWorkMinutes: Int? = days.mapNotNull { day ->
        val office = minutesBetween(day.officeIn, day.officeOut) ?: return@mapNotNull null
        val lunch = minutesBetween(day.lunchFrom, day.lunchTo) ?: 0
        val snacks = minutesBetween(day.snacksFrom, day.snacksTo) ?: 0
        (office - lunch - snacks).takeIf { it > 0 }
    }.averageOrNull()

    /** Longest stretch of days from [from] to [to] where LNS isn't ticked. Ties keep the earliest. */
    private fun longestRunWithoutLns(from: LocalDate, to: LocalDate): DayRun? {
        var best: DayRun? = null
        var runStart: LocalDate? = null
        var day = from
        while (!day.isAfter(to)) {
            if (byDate[day]?.lns == true) {
                runStart = null
            } else {
                val start = runStart ?: day
                runStart = start
                val run = DayRun(start, day)
                if (best == null || run.days > best.days) best = run
            }
            day = day.plusDays(1)
        }
        return best
    }

    private fun points(value: (DayRecord) -> Int?): List<ChartPoint> =
        days.mapNotNull { day -> value(day)?.let { ChartPoint(day.date, it) } }
}

fun List<ChartPoint>.averageMinutes(): Int? = map { it.minutes }.averageOrNull()

private fun List<Int>.averageOrNull(): Int? = if (isEmpty()) null else average().roundToInt()

private fun minutesOfDay(time: LocalTime): Int = time.hour * 60 + time.minute

/**
 * Bedtimes before noon count as the next morning, so 12:30 AM sits after 11 PM on the
 * chart and in the average, instead of at the bottom.
 */
private fun bedtimeMinutes(time: LocalTime): Int = minutesOfDay(time).let { if (it < 12 * 60) it + 1440 else it }

private fun minutesBetween(from: LocalTime?, to: LocalTime?): Int? {
    if (from == null || to == null) return null
    var minutes = minutesOfDay(to) - minutesOfDay(from)
    if (minutes < 0) minutes += 1440
    return minutes.takeIf { it > 0 }
}

private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val HOUR = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
private val HALF_HOUR = DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH)

private fun timeOfMinutes(minutes: Int): LocalTime {
    val m = ((minutes % 1440) + 1440) % 1440
    return LocalTime.of(m / 60, m % 60)
}

/** 445 → "7:25 AM". Works for bedtimes past midnight too. */
fun formatClock(minutes: Int): String = timeOfMinutes(minutes).format(CLOCK)

/** Short label for a chart axis: "7 AM" on the hour, "7:30" otherwise. */
fun formatAxisClock(minutes: Int): String {
    val time = timeOfMinutes(minutes)
    return time.format(if (time.minute == 0) HOUR else HALF_HOUR)
}

/** Short label for a duration axis: 420 → "7h", 450 → "7h30". */
fun formatHoursAxis(minutes: Int): String =
    if (minutes % 60 == 0) "${minutes / 60}h" else "${minutes / 60}h${"%02d".format(minutes % 60)}"

/** "Mon, 28 Dec" */
val SHORT_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

private val RUN_DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "12–20 Jan", or "28 Sep – 9 Oct" across months, or "3 Nov" for a single day. */
fun formatRun(run: DayRun): String = when {
    run.start == run.end -> run.start.format(RUN_DAY)
    run.start.month == run.end.month -> "${run.start.dayOfMonth}–${run.end.format(RUN_DAY)}"
    else -> "${run.start.format(RUN_DAY)} – ${run.end.format(RUN_DAY)}"
}

/** 567 → "9h 27m", short enough for three to a row. */
fun Int?.asDuration(): String = when {
    this == null -> "–"
    this < 60 -> "${this}m"
    else -> "${this / 60}h ${"%02d".format(this % 60)}m"
}

/** 50 → "50 min", 485 → "8 h 05 min". */
fun formatDuration(minutes: Int): String =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${"%02d".format(minutes % 60)} min"

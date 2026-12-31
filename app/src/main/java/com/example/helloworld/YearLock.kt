package com.example.helloworld

import java.time.LocalDate

/** Thrown when something would change a day that can only be viewed. Nothing was written. */
class ReadOnlyException(message: String) : Exception(message)

/**
 * Which days the app may still change. A year that's over is final. So is a year whose tabs are
 * locked in the sheets, except for the day it is now: that one can still be filled in.
 */
object YearLock {
    /** The last year whose tabs are locked in the sheets. Tests put their own here. */
    internal var lockedThrough = 2026

    /** Whether [date] can only be viewed. [today] is the routine day it is now. */
    fun isReadOnly(date: LocalDate, today: LocalDate = SheetConfig.logicalDate()): Boolean =
        date.year < today.year || (date.year <= lockedThrough && date != today)

    /** Whether [year]'s tab takes nothing but the day it is now: no change that reaches other days. */
    fun isClosed(year: Int, today: LocalDate = SheetConfig.logicalDate()): Boolean =
        year < today.year || year <= lockedThrough

    /**
     * A day's top apps are only known once it's over, so they may still be written the day after,
     * also into a locked year.
     */
    fun takesTopApps(date: LocalDate, today: LocalDate = SheetConfig.logicalDate()): Boolean =
        !isReadOnly(date, today) || date == today.minusDays(1)

    /** The days a new entry can be dated, up to the end of the year. */
    fun openDays(today: LocalDate = SheetConfig.logicalDate()): ClosedRange<LocalDate> {
        val first = if (isClosed(today.year, today)) today else LocalDate.of(today.year, 1, 1)
        return maxOf(first, SheetConfig.FIRST_DAY)..maxOf(SheetConfig.lastDay(today), first)
    }

    /** What the app says about a locked year. */
    fun notice(year: Int, today: LocalDate = SheetConfig.logicalDate()): String =
        if (year < today.year) "$year is locked. You can look at it, but not change it."
        else "$year is locked. Only today can still be changed."

    /** Stops a change to a day that can only be viewed. */
    fun check(date: LocalDate, today: LocalDate = SheetConfig.logicalDate()) {
        if (isReadOnly(date, today)) throw ReadOnlyException(notice(date.year, today))
    }

    /** Stops a change that reaches more than one day of a locked year. */
    fun checkYear(year: Int, today: LocalDate = SheetConfig.logicalDate()) {
        if (isClosed(year, today)) throw ReadOnlyException(notice(year, today))
    }
}

/** Says a locked year's notice when something in it is tapped, but not on every tap. */
class LockNotice(private val show: (String) -> Unit) {
    private var saidAt = 0L

    fun say(year: Int) {
        val now = System.currentTimeMillis()
        if (now - saidAt < EVERY_MS) return
        saidAt = now
        show(YearLock.notice(year))
    }

    private companion object {
        const val EVERY_MS = 4_000L
    }
}

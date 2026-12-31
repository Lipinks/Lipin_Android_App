package com.example.helloworld

import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.LocalDateTime

/** Runs [block] with the app taking [now] for the current time, then puts the clock back. */
fun <T> at(now: LocalDateTime, block: () -> T): T {
    val before = SheetConfig.clock
    SheetConfig.clock = { now }
    try {
        return block()
    } finally {
        SheetConfig.clock = before
    }
}

/** Runs [block] with the years up to [through] locked, then puts the lock back. */
fun <T> lockedThrough(through: Int, block: () -> T): T {
    val before = YearLock.lockedThrough
    YearLock.lockedThrough = through
    try {
        return block()
    } finally {
        YearLock.lockedThrough = before
    }
}

/**
 * For a test class that writes to a stand-in sheet: the years up to [through] are locked and,
 * when [now] is given, that's the time. Both go back to what they were after each test, so the
 * tests come out the same whatever day they run on.
 */
class Locked(private val through: Int, private val now: LocalDateTime? = null) : TestWatcher() {
    private var clock = SheetConfig.clock
    private var lock = YearLock.lockedThrough

    override fun starting(description: Description) {
        clock = SheetConfig.clock
        lock = YearLock.lockedThrough
        if (now != null) SheetConfig.clock = { now }
        YearLock.lockedThrough = through
    }

    override fun finished(description: Description) {
        SheetConfig.clock = clock
        YearLock.lockedThrough = lock
    }
}

/** It's the last morning of 2026 and that year isn't locked: any of its days can be changed. */
fun open2026() = Locked(through = 2025, now = LocalDateTime.of(2026, 12, 31, 10, 0))

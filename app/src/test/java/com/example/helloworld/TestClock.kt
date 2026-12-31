package com.example.helloworld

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

package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ticking and unticking several Game chips, the way the sheet's multi-select dropdown stores them. */
class MultiChoiceTest {

    // The sheet's option text: one has leading spaces.
    private val options = listOf("  1st floor - Lunch", "1st floor - Eve", "Play area - Lunch", "Play area - Eve", "Video Games - Break")

    private fun tap(cell: String, vararg items: String) = items.fold(cell) { value, item -> MultiChoice.toggle(value, item, options) }

    @Test
    fun tickSeveralThenUntickInAnyOrder() {
        val three = tap("", "Play area - Lunch", "Play area - Eve", "Video Games - Break")
        assertEquals("Play area - Lunch, Play area - Eve, Video Games - Break", three)
        assertEquals("Play area - Lunch, Video Games - Break", tap(three, "Play area - Eve"))
        assertEquals("Play area - Eve", tap(three, "Video Games - Break", "Play area - Lunch"))
        assertEquals("", tap(three, "Play area - Eve", "Play area - Lunch", "Video Games - Break"))
    }

    @Test
    fun tickingTwiceUndoes() {
        assertEquals("Play area - Lunch", tap("Play area - Lunch", "Video Games - Break", "Video Games - Break"))
    }

    @Test
    fun valuesWithOddSpacingOrCaseStillUntick() {
        // Written by the sheet with the option's leading spaces kept.
        assertEquals("1st floor - Eve", tap("1st floor - Eve,   1st floor - Lunch", "1st floor - Lunch"))
        assertEquals("", tap("video games - break", "Video Games - Break"))
        // A repeated value comes out completely, not one copy at a time.
        assertEquals("Play area - Eve", tap("Play area - Lunch, Play area - Eve, Play area - Lunch", "Play area - Lunch"))
    }

    @Test
    fun picksUseTheSheetsOwnOptionText() {
        assertEquals("Video Games - Break,   1st floor - Lunch", tap("Video Games - Break", "1st floor - Lunch"))
    }

    @Test
    fun valuesNotInTheDropdownAreKept() {
        assertEquals("Sick leave, Play area - Lunch", tap("Sick leave", "Play area - Lunch"))
        assertEquals("", tap("Sick leave", "Sick leave"))
        assertTrue(MultiChoice.contains("Sick leave, Play area - Lunch", " play area - lunch "))
        assertFalse(MultiChoice.contains("Play area - Lunch", "Play area"))
    }
}

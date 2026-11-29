package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The outfit queue in Daily entry, worked out from the Shirt and Pant columns. */
class WardrobeTest {

    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth)

    private val blueChinos = Outfit("a", "a.webp", "Blue check", "Grey chinos", addedAt = 1)
    private val whiteJeans = Outfit("b", "b.webp", "White linen", "Blue jeans", addedAt = 2)
    private val blackChinos = Outfit("c", "c.webp", "Black polo", "Grey chinos", addedAt = 3)
    private val newOne = Outfit("d", "d.webp", "Green tee", "Black jeans", addedAt = 4)
    private val unlinked = Outfit("e", "e.webp", addedAt = 5)

    private val history = mapOf(
        day(11, 20) to Worn("White linen", "Blue jeans"),
        day(11, 24) to Worn("blue check ", "GREY CHINOS"), // matched without case or spaces
        day(11, 26) to Worn("White linen", "Blue jeans"),
        day(11, 27) to Worn("Black polo", "Grey chinos"),
        day(11, 28) to Worn("Blue check", "Blue jeans"), // a mix that isn't one of the outfits
    )

    @Test
    fun neverWornFirstThenLongestSinceWorn() {
        val queue = WardrobeQueue.order(listOf(blueChinos, whiteJeans, blackChinos, newOne, unlinked), history)
        assertEquals(listOf("d", "a", "b", "c"), queue.map { it.outfit.id })
        assertEquals(listOf(null, day(11, 24), day(11, 26), day(11, 27)), queue.map { it.lastWorn })
        assertEquals(listOf(0, 1, 2, 1), queue.map { it.timesWorn })
    }

    @Test
    fun wearingOneTodayMovesItToTheEnd() {
        val worn = history + (day(11, 29) to Worn("Green tee", "Black jeans"))
        val queue = WardrobeQueue.order(listOf(blueChinos, whiteJeans, blackChinos, newOne), worn)
        assertEquals(listOf("a", "b", "c", "d"), queue.map { it.outfit.id })
        assertEquals("Today", WardrobeQueue.lastWornLabel(queue.last().lastWorn, day(11, 29)))
    }

    @Test
    fun neverWornKeepTheOrderTheyWereAdded() {
        val queue = WardrobeQueue.order(listOf(newOne.copy(addedAt = 9), blueChinos, whiteJeans), emptyMap())
        assertEquals(listOf("a", "b", "d"), queue.map { it.outfit.id })
    }

    @Test
    fun labels() {
        val today = day(11, 29)
        assertEquals("Never", WardrobeQueue.lastWornLabel(null, today))
        assertEquals("Yesterday", WardrobeQueue.lastWornLabel(day(11, 28), today))
        assertEquals("41 days ago", WardrobeQueue.lastWornLabel(day(10, 19), today))
    }

    @Test
    fun outfitListSurvivesSavingAndLoading() {
        val outfits = listOf(blueChinos.copy(driveId = "drive123", driveName = "Blue check + Grey chinos.webp"), unlinked)
        val saved = WardrobeJson.decode(WardrobeJson.encode(outfits, pendingDeletes = listOf("old1")))
        assertEquals(outfits, saved.outfits)
        assertEquals(listOf("old1"), saved.pendingDeletes)
        assertEquals(emptyList<Outfit>(), WardrobeJson.decode("not json").outfits)
        assertTrue(blueChinos.isLinked)
        assertFalse(unlinked.isLinked)
    }

    @Test
    fun drivePhotoNamesFollowShirtAndPant() {
        assertEquals("Blue check + Grey chinos.webp", WardrobeBackup.driveName(blueChinos))
        assertEquals("Outfit 1a2b3c4d.webp", WardrobeBackup.driveName(Outfit("1a2b3c4d-ffff", "x.webp")))
        // A slash would look like a folder in the name.
        assertEquals("Navy-blue tee + Jeans.webp", WardrobeBackup.driveName(Outfit("z", "z.webp", "Navy/blue tee", "Jeans")))
    }
}

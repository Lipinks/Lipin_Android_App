package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The shirt and pant queues in Daily entry, worked out from the Shirt and Pant columns. */
class WardrobeTest {

    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth)

    private val blueCheck = Garment("a", "a.webp", GarmentKind.SHIRT, "Blue check", addedAt = 1)
    private val whiteLinen = Garment("b", "b.webp", GarmentKind.SHIRT, "White linen", addedAt = 2)
    private val greenTee = Garment("c", "c.webp", GarmentKind.SHIRT, "Green tee", addedAt = 3)
    private val greyChinos = Garment("d", "d.webp", GarmentKind.PANT, "Grey chinos", addedAt = 4)
    private val blueJeans = Garment("e", "e.webp", GarmentKind.PANT, "Blue jeans", addedAt = 5)
    private val unsorted = Garment("f", "f.webp", addedAt = 6)
    private val all = listOf(blueCheck, whiteLinen, greenTee, greyChinos, blueJeans, unsorted)

    private val history = mapOf(
        day(11, 20) to Worn("White linen", "Blue jeans"),
        day(11, 24) to Worn("blue check ", "GREY CHINOS"), // matched without case or spaces
        day(11, 26) to Worn("White linen", "Grey chinos"),
        day(11, 27) to Worn("", "Blue jeans"),
    )

    @Test
    fun shirtsAndPantsQueueSeparately() {
        val shirts = WardrobeQueue.order(all, history, GarmentKind.SHIRT)
        assertEquals(listOf("c", "a", "b"), shirts.map { it.garment.id }) // never, 24 Nov, 26 Nov
        assertEquals(listOf(0, 1, 2), shirts.map { it.timesWorn })

        val pants = WardrobeQueue.order(all, history, GarmentKind.PANT)
        assertEquals(listOf("d", "e"), pants.map { it.garment.id }) // 26 Nov, 27 Nov
        assertEquals(listOf(day(11, 26), day(11, 27)), pants.map { it.lastWorn })
    }

    @Test
    fun wearingAShirtTodayMovesOnlyItToTheEnd() {
        val worn = history + (day(11, 29) to Worn("Green tee", "Grey chinos"))
        assertEquals(listOf("a", "b", "c"), WardrobeQueue.order(all, worn, GarmentKind.SHIRT).map { it.garment.id })
        assertEquals(listOf("e", "d"), WardrobeQueue.order(all, worn, GarmentKind.PANT).map { it.garment.id })
    }

    @Test
    fun neverWornKeepTheOrderTheyWereAdded() {
        val queue = WardrobeQueue.order(listOf(greenTee.copy(addedAt = 9), blueCheck, whiteLinen), emptyMap(), GarmentKind.SHIRT)
        assertEquals(listOf("a", "b", "c"), queue.map { it.garment.id })
    }

    @Test
    fun labels() {
        val today = day(11, 29)
        assertEquals("Never", WardrobeQueue.lastWornLabel(null, today))
        assertEquals("Yesterday", WardrobeQueue.lastWornLabel(day(11, 28), today))
        assertEquals("41 days ago", WardrobeQueue.lastWornLabel(day(10, 19), today))
    }

    @Test
    fun listSurvivesSavingAndLoading() {
        val garments = listOf(blueCheck.copy(driveId = "drive123", driveName = "Shirt - Blue check.webp"), unsorted)
        val saved = WardrobeJson.decode(WardrobeJson.encode(garments, pendingDeletes = listOf("old1")))
        assertEquals(garments, saved.garments)
        assertEquals(listOf("old1"), saved.pendingDeletes)
        assertEquals(emptyList<Garment>(), WardrobeJson.decode("not json").garments)
        assertTrue(blueCheck.isLinked)
        assertFalse(unsorted.isLinked)
    }

    @Test
    fun firstVersionOutfitsAreKeptWhereTheyCanBe() {
        val v1 = """{"version":1,"outfits":[
            {"id":"1","photo":"1.webp","shirt":"Blue check","pant":"","driveId":"x"},
            {"id":"2","photo":"2.webp","shirt":"","pant":"Grey chinos"},
            {"id":"3","photo":"3.webp","shirt":"Blue check","pant":"Grey chinos"}]}"""
        val garments = WardrobeJson.decode(v1).garments
        assertEquals(listOf(GarmentKind.SHIRT, GarmentKind.PANT, null), garments.map { it.kind })
        assertEquals(listOf("Blue check", "Grey chinos", ""), garments.map { it.name })
        assertEquals("x", garments.first().driveId)
    }

    @Test
    fun drivePhotoNames() {
        assertEquals("Shirt - Blue check.webp", WardrobeBackup.driveName(blueCheck))
        assertEquals("Pant - Grey chinos.webp", WardrobeBackup.driveName(greyChinos))
        assertEquals("Photo 1a2b3c4d.webp", WardrobeBackup.driveName(Garment("1a2b3c4d-ffff", "x.webp")))
        // A slash would look like a folder in the name.
        assertEquals("Shirt - Navy-blue tee.webp", WardrobeBackup.driveName(Garment("z", "z.webp", GarmentKind.SHIRT, "Navy/blue tee")))
    }
}

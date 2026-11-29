package com.example.helloworld

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** The Outfit Tracker tab: its rows, and how the phone and the sheet stay in step. */
class OutfitTrackerTest {

    private val india = ZoneId.of("Asia/Kolkata")

    private val shirt = Garment("s1", "s1.webp", GarmentKind.SHIRT, "Green Desigh - HS", "d1", "Shirt - Green Desigh - HS.webp", 1795936385416)
    private val pant = Garment("p1", "p1.webp", GarmentKind.PANT, "Black - Gman", "d2", "Pant - Black - Gman.webp", 1795938219679)

    private fun sheetRows(vararg garments: Garment): JSONArray {
        val (names, details) = OutfitTracker.cells(garments.toList(), india)
        val rows = JSONArray().put(JSONArray(OutfitTracker.HEADERS))
        for (i in 0 until names.length()) {
            val row = JSONArray()
            val n = names.getJSONArray(i)
            val d = details.getJSONArray(i)
            row.put(n.get(0)).put(n.get(1)).put(0).put("Never").put("Open")
            for (j in 0 until d.length()) row.put(d.get(j))
            rows.put(row)
        }
        return rows
    }

    @Test
    fun rowsSurviveWritingAndReading() {
        val back = OutfitTracker.rowsToGarments(sheetRows(shirt, pant), india)
        assertEquals(listOf(shirt, pant), back)
    }

    @Test
    fun addedIsASheetsDateTime() {
        // 29 Nov 2026, 12:43:05 in India.
        val serial = OutfitTracker.serialOf(1795936385416, india)
        assertEquals(46355.5299, serial, 0.0001)
        assertEquals(1795936385416, OutfitTracker.millisOf(serial, india))
    }

    @Test
    fun rowsWithoutAnIdAreSkippedAndKindsReadLoosely() {
        val rows = JSONArray()
            .put(JSONArray(OutfitTracker.HEADERS))
            .put(JSONArray().put("t-shirt").put("Orange").put("").put("").put("").put("").put("x1"))
            .put(JSONArray().put("Shirt").put("Typed by hand, no ID"))
        val garments = OutfitTracker.rowsToGarments(rows, india)
        assertEquals(1, garments.size)
        assertEquals(GarmentKind.T_SHIRT, garments[0].kind)
        assertEquals("x1.webp", garments[0].photo)
        assertNull(garments[0].driveId)
        assertNull(OutfitTracker.kindOf("Socks"))
    }

    @Test(expected = SheetLayoutException::class)
    fun aDifferentLayoutIsRefused() {
        OutfitTracker.checkHeaders(JSONArray(listOf("Kind", "Name", "Times worn", "Last worn", "Photo", "Added", "ID", "Drive file", "Photo file")))
    }

    @Test
    fun aNameFixedInTheSheetReachesThePhone() {
        val fixed = shirt.copy(name = "Green Design - HS")
        // First sync after the update: nothing synced yet, so the sheet's names win.
        val first = OutfitSync.merge(listOf(shirt, pant), listOf(fixed, pant), emptyMap(), emptyList())
        assertEquals("Green Design - HS", first.garments[0].name)
        assertTrue(first.toDownload.isEmpty())
    }

    @Test
    fun aNameChangedOnThePhoneIsntUndoneByTheSheet() {
        val synced = mapOf(shirt.id to OutfitSync.key(shirt), pant.id to OutfitSync.key(pant))
        val renamedHere = shirt.copy(name = "Green Design - HS")
        val merged = OutfitSync.merge(listOf(renamedHere, pant), listOf(shirt, pant), synced, emptyList())
        assertEquals("Green Design - HS", merged.garments[0].name)
    }

    @Test
    fun photosFromAnotherPhoneAreDownloadedButDeletedOnesStayGone() {
        val synced = mapOf(shirt.id to OutfitSync.key(shirt))
        val fromElsewhere = Garment("n1", "n1.webp", GarmentKind.SHORTS, "Grey", "d9")
        val notBackedUp = Garment("n2", "n2.webp", GarmentKind.SHORTS, "Red")
        val binned = Garment("n3", "n3.webp", GarmentKind.PANT, "Blue Jeans", "d7")
        // The shirt was deleted on this phone after the last sync.
        val merged = OutfitSync.merge(listOf(pant), listOf(shirt, pant, fromElsewhere, notBackedUp, binned), synced, listOf("d7"))
        assertEquals(listOf("n1"), merged.toDownload.map { it.id })
        assertEquals(listOf(pant), merged.garments)
    }

    @Test
    fun theSheetIsOnlyRewrittenWhenARowChanged() {
        val fromSheet = OutfitTracker.rowsToGarments(sheetRows(shirt, pant), india).map { it.copy(addedAt = it.addedAt + 1) }
        assertEquals(false, OutfitSync.rowsDiffer(listOf(shirt, pant), fromSheet))
        assertEquals(true, OutfitSync.rowsDiffer(listOf(shirt.copy(name = "Green Design - HS"), pant), fromSheet))
        assertEquals(true, OutfitSync.rowsDiffer(listOf(pant, shirt), fromSheet))
    }
}

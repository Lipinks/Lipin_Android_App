package com.example.helloworld

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** The Outfit Tracker tab: its rows, and how the phone and the sheet stay in step. */
class OutfitTrackerTest {

    private val india = ZoneId.of("Asia/Kolkata")
    private val headers = OutfitTracker.HEADERS + listOf("Brand", "Color", "Size", "Purchase Date", "Condition")
    private val width = headers.size

    private val shirt = Garment("s1", "s1.webp", GarmentKind.SHIRT, "Green Desigh - HS", "d1", "Shirt - Green Desigh - HS.webp", 1795936385416)
    private val pant = Garment("p1", "p1.webp", GarmentKind.PANT, "Black - Gman", "d2", "Pant - Black - Gman.webp", 1795938219679)
    private val shirtDetails = listOf<Any>("Radian", "Green", 40, 45988, "")
    private val pantDetails = listOf<Any>("", "Black", "", 45585, "Fading")

    /** The tab as the API returns it: headings, then each row with the sheet's own C–E filled in. */
    private fun sheet(vararg rows: TrackerRow): JSONArray {
        val (names, details) = OutfitTracker.cells(rows.toList(), width, india)
        val out = JSONArray().put(JSONArray(headers))
        for (i in 0 until names.length()) {
            val row = JSONArray()
            val n = names.getJSONArray(i)
            val d = details.getJSONArray(i)
            row.put(n.get(0)).put(n.get(1)).put(0).put("Never").put("Open")
            for (j in 0 until d.length()) row.put(d.get(j))
            out.put(row)
        }
        return out
    }

    private fun parse(rows: JSONArray) = OutfitTracker.parseRows(rows, OutfitTracker.widthOf(rows.getJSONArray(0)), india)

    @Test
    fun rowsAndTheirOwnColumnsSurviveWritingAndReading() {
        val rows = listOf(TrackerRow(shirt, shirtDetails), TrackerRow(pant, pantDetails))
        assertEquals(rows, parse(sheet(*rows.toTypedArray())))
        assertEquals(width, OutfitTracker.widthOf(sheet().getJSONArray(0)))
    }

    @Test
    fun addedIsASheetsDateTime() {
        // 29 Nov 2026, 12:43:05 in India.
        val serial = OutfitTracker.serialOf(1795936385416, india)
        assertEquals(46355.5299, serial, 0.0001)
        assertEquals(1795936385416, OutfitTracker.millisOf(serial, india))
    }

    @Test
    fun rowsTypedWithoutAPhotoAreKeptAndKindsReadLoosely() {
        val rows = JSONArray()
            .put(JSONArray(headers))
            .put(JSONArray().put("t-shirt").put("Orange").put("").put("").put("").put("").put("x1"))
            .put(JSONArray().put("Shorts").put("Grey - Checked").put("").put("").put("").put("").put("").put("").put("").put("").put("Ceyal"))
            .put(JSONArray())
        val parsed = parse(rows)
        assertEquals(2, parsed.size)
        assertEquals(GarmentKind.T_SHIRT, parsed[0].garment.kind)
        assertEquals("x1.webp", parsed[0].garment.photo)
        assertNull(parsed[0].garment.driveId)
        assertFalse(parsed[1].hasId)
        assertEquals("Ceyal", parsed[1].extras.first())
        assertNull(OutfitTracker.kindOf("Socks"))
        assertEquals("K", OutfitTracker.columnLetter(10))
        assertEquals("AA", OutfitTracker.columnLetter(26))
    }

    @Test(expected = SheetLayoutException::class)
    fun aDifferentLayoutIsRefused() {
        OutfitTracker.checkHeaders(JSONArray(listOf("Kind", "Name", "Times worn", "Last worn", "Photo", "Added", "ID", "Drive file", "Photo file")))
    }

    @Test
    fun aNameFixedInTheSheetReachesThePhone() {
        val fixed = TrackerRow(shirt.copy(name = "Green Design - HS"), shirtDetails)
        // First sync after the update: nothing synced yet, so the sheet's names win.
        val first = OutfitSync.merge(listOf(shirt, pant), listOf(fixed, TrackerRow(pant)), emptyMap(), emptyList())
        assertEquals("Green Design - HS", first.garments[0].name)
        assertTrue(first.toDownload.isEmpty())
        assertTrue(first.keep.isEmpty())
    }

    @Test
    fun aNameChangedOnThePhoneIsntUndoneByTheSheet() {
        val synced = mapOf(shirt.id to OutfitSync.key(shirt), pant.id to OutfitSync.key(pant))
        val renamedHere = shirt.copy(name = "Green Design - HS")
        val merged = OutfitSync.merge(listOf(renamedHere, pant), listOf(TrackerRow(shirt), TrackerRow(pant)), synced, emptyList())
        assertEquals("Green Design - HS", merged.garments[0].name)
    }

    @Test
    fun eachRowKeepsItsOwnColumnsWhenRowsMove() {
        val sheetRows = listOf(TrackerRow(shirt, shirtDetails), TrackerRow(pant, pantDetails))
        // The shirt was deleted on the phone: the pant moves up a row and takes its details with it.
        val synced = mapOf(shirt.id to OutfitSync.key(shirt), pant.id to OutfitSync.key(pant))
        val merged = OutfitSync.merge(listOf(pant), sheetRows, synced, listOf("d1"))
        assertEquals(listOf(TrackerRow(pant, pantDetails)), OutfitSync.rowsToWrite(merged.garments, sheetRows, merged.keep))
    }

    @Test
    fun aNewPhotoJoinsTheRowListedWithoutAPhoto() {
        val listed = TrackerRow(Garment("", "", GarmentKind.SHORTS, "Grey - Checked"), listOf("", "Grey", "", "", ""))
        val other = TrackerRow(Garment("", "", GarmentKind.SHORTS, "Red - Garcon"), listOf("09 Garcon"))
        val sheetRows = listOf(TrackerRow(pant, pantDetails), listed, other)
        val synced = mapOf(pant.id to OutfitSync.key(pant))
        val newPhoto = Garment("n1", "n1.webp", GarmentKind.SHORTS, "grey - checked ", addedAt = 5)
        val merged = OutfitSync.merge(listOf(pant, newPhoto), sheetRows, synced, emptyList())
        assertEquals(listOf(listed, other), merged.keep)
        val rows = OutfitSync.rowsToWrite(merged.garments, sheetRows, merged.keep)
        assertEquals(listOf(TrackerRow(pant, pantDetails), TrackerRow(newPhoto, listed.extras), other), rows)
    }

    @Test
    fun photosFromAnotherPhoneAreDownloadedButDeletedOnesStayGone() {
        val synced = mapOf(shirt.id to OutfitSync.key(shirt))
        val fromElsewhere = Garment("n1", "n1.webp", GarmentKind.SHORTS, "Grey", "d9")
        val notBackedUp = Garment("n2", "n2.webp", GarmentKind.SHORTS, "Red")
        val binned = Garment("n3", "n3.webp", GarmentKind.PANT, "Blue Jeans", "d7")
        val sheetRows = listOf(shirt, pant, fromElsewhere, notBackedUp, binned).map { TrackerRow(it) }
        // The shirt was deleted on this phone after the last sync.
        val merged = OutfitSync.merge(listOf(pant), sheetRows, synced, listOf("d7"))
        assertEquals(listOf("n1"), merged.toDownload.map { it.id })
        assertEquals(listOf(pant), merged.garments)
        // Rows from the other phone stay in the sheet until they're here.
        assertEquals(listOf("p1", "n1", "n2"), OutfitSync.rowsToWrite(merged.garments, sheetRows, merged.keep).map { it.garment.id })
    }

    @Test
    fun theSheetIsOnlyRewrittenWhenARowChanged() {
        val rows = listOf(TrackerRow(shirt, shirtDetails), TrackerRow(pant, pantDetails))
        val fromSheet = parse(sheet(*rows.toTypedArray())).map { it.copy(garment = it.garment.copy(addedAt = it.garment.addedAt + 1)) }
        assertFalse(OutfitSync.rowsDiffer(rows, fromSheet))
        assertTrue(OutfitSync.rowsDiffer(listOf(rows[0].copy(garment = shirt.copy(name = "Green Design - HS")), rows[1]), fromSheet))
        assertTrue(OutfitSync.rowsDiffer(rows.reversed(), fromSheet))
        assertTrue(OutfitSync.rowsDiffer(listOf(rows[0], rows[1].copy(extras = listOf("Gman"))), fromSheet))
    }
}

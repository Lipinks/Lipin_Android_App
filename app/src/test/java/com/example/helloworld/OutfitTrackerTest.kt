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

    private val shirt = Garment("s1", "s1.webp", GarmentKind.SHIRT, "Green Desigh - HS", "d1", "Shirt - Green Desigh - HS.webp", 1795936385416,
        mapOf(Detail.BRAND to "Radian", Detail.COLOR to "Green", Detail.SIZE to "40", Detail.PURCHASED to "2025-11-27"))
    private val pant = Garment("p1", "p1.webp", GarmentKind.PANT, "Black - Gman", "d2", "Pant - Black - Gman.webp", 1795938219679,
        mapOf(Detail.COLOR to "Black", Detail.PURCHASED to "2024-10-20", Detail.CONDITION to "Fading"))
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
        assertEquals("", parsed[0].garment.photo) // nothing on Drive to fetch
        assertNull(parsed[0].garment.driveId)
        assertFalse(parsed[1].hasId)
        assertEquals("Ceyal", parsed[1].extras.first())
        assertEquals("Ceyal", parsed[1].garment.details[Detail.BRAND])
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

    /** A cell the app only read may hold a formula of yours; sending its value back would replace the formula. */
    @Test
    fun cellsThatAlreadySayTheSameArentWritten() {
        val before = listOf(
            listOf<Any>("Shirt", "Green - HS", 3, "Never", "Open", 46355.5, "s1", "d1", "s1.webp", "Shirt - Green - HS.webp", "Radian", 80),
            listOf<Any>("Pant", "Black - Gman"),
        )
        val names = JSONArray().put(JSONArray().put("Shirt").put("Green Design - HS")).put(JSONArray().put("Pant").put("Black - Gman"))
        assertEquals("""[[null,"Green Design - HS"],[null,null]]""", OutfitTracker.changedOnly(names, before, firstColumn = 0).toString())

        // The time comes back from the sheet a hair off, a number of yours (80, from a formula) exactly.
        val details = JSONArray().put(JSONArray().put(46355.5000001).put("s1").put("d1").put("s1.webp").put("Shirt - Green - HS.webp").put("Radian").put(80))
        assertNull(OutfitTracker.changedOnly(details, before, firstColumn = 5))
        assertEquals("""[[null,null,null,null,null,"Lucido",null]]""", OutfitTracker.changedOnly(JSONArray().put(JSONArray(listOf<Any>(46355.5, "s1", "d1", "s1.webp", "Shirt - Green - HS.webp", "Lucido", 80))), before, 5).toString())

        // A row below what the tab had is written whole, and so is everything without a read to compare with.
        val new = JSONArray().put(JSONArray().put("Shirt").put("Green - HS")).put(JSONArray().put("Pant").put("Black - Gman")).put(JSONArray().put("Shorts").put(""))
        assertEquals("""[[null,null],[null,null],["Shorts",""]]""", OutfitTracker.changedOnly(new, before, 0).toString())
        assertEquals(names.toString(), OutfitTracker.changedOnly(names, emptyList(), 0).toString())
    }

    /** A photo's file name can come from the sheet. */
    @Test
    fun aPhotoNameCantPointOutsideThePhotosFolder() {
        assertEquals("s1.webp", OutfitStore.safeName("s1.webp"))
        assertEquals("lipin_settings.xml", OutfitStore.safeName("../../shared_prefs/lipin_settings.xml"))
        assertEquals("x.webp", OutfitStore.safeName("..\\x.webp"))
        listOf("", ".", "..", "photos/", "../..").forEach { assertEquals(it, "_", OutfitStore.safeName(it)) }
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

    private val columns = OutfitTracker.detailColumns(JSONArray(headers))

    private fun synced(vararg garments: Garment) = garments.associate { it.id to OutfitSync.key(it) }
    private fun syncedDetails(vararg garments: Garment) = garments.associate { it.id to it.details }

    @Test
    fun theFirstSyncBringsInWhatTheSheetAlreadySays() {
        // The phone's list from before the app knew about details.
        val before = shirt.copy(details = emptyMap())
        val rows = listOf(TrackerRow(shirt, shirtDetails))
        val merged = OutfitSync.merge(listOf(before), rows, synced(shirt), emptyList(), emptyMap(), columns.keys)
        assertEquals(listOf(shirt), merged.garments)
        // And nothing in the sheet changes.
        assertFalse(OutfitSync.rowsDiffer(OutfitSync.rowsToWrite(merged.garments, rows, merged.keep, columns), rows))
    }

    @Test
    fun detailsChangedOnBothSidesAreBothKept() {
        val here = pant.copy(details = pant.details + (Detail.CONDITION to "Too short") + (Detail.SIZE to "34") - Detail.COLOR)
        val inSheet = TrackerRow(pant.copy(details = pant.details + (Detail.BRAND to "Gman")), listOf("Gman") + pantDetails.drop(1))
        val merged = OutfitSync.merge(listOf(here), listOf(inSheet), synced(pant), emptyList(), syncedDetails(pant), columns.keys)
        val expected = mapOf(Detail.BRAND to "Gman", Detail.SIZE to "34", Detail.PURCHASED to "2024-10-20", Detail.CONDITION to "Too short")
        assertEquals(expected, merged.garments[0].details)
        // The colour was cleared, the size is a number, and the date cell is the one that was there.
        val row = OutfitSync.rowsToWrite(merged.garments, listOf(inSheet), merged.keep, columns).single()
        assertEquals(listOf<Any>("Gman", "", 34L, 45585, "Too short"), row.extras)
    }

    @Test
    fun newClothesGetTheirOwnRowAtTheEnd() {
        val rows = listOf(TrackerRow(shirt, shirtDetails), TrackerRow(pant, pantDetails))
        val new = Garment("n1", "", GarmentKind.SHIRT, "Blue checked - Lucido", addedAt = 9, details = mapOf(Detail.BRAND to "Lucido", Detail.PURCHASED to "2026-12-27"))
        val merged = OutfitSync.merge(listOf(shirt, pant, new), rows, synced(shirt, pant), emptyList(), syncedDetails(shirt, pant), columns.keys)
        val written = OutfitSync.rowsToWrite(merged.garments, rows, merged.keep, columns)
        assertEquals(rows, written.dropLast(1))
        assertEquals(listOf<Any>("Lucido", "", "", 46383L, ""), written.last().extras)
        assertTrue(OutfitSync.rowsDiffer(written, rows))
        // It comes back the same, still without a photo.
        assertEquals(new.copy(addedAt = 0), parse(sheet(written.last())).single().garment.copy(addedAt = 0))
    }

    @Test
    fun addingClothesYouTypedInTheSheetKeepsWhatYouTyped() {
        val typed = TrackerRow(Garment("", "", GarmentKind.SHORTS, "Grey - Checked", details = mapOf(Detail.BRAND to "Ceyal", Detail.COLOR to "Grey")), listOf("Ceyal", "Grey", "", "", ""))
        val new = Garment("n1", "", GarmentKind.SHORTS, "Grey - checked", details = mapOf(Detail.COLOR to "Dark Grey"))
        val merged = OutfitSync.merge(listOf(new), listOf(typed), emptyMap(), emptyList(), emptyMap(), columns.keys)
        assertEquals(mapOf(Detail.BRAND to "Ceyal", Detail.COLOR to "Dark Grey"), merged.garments.single().details)
        val written = OutfitSync.rowsToWrite(merged.garments, listOf(typed), merged.keep, columns)
        assertEquals(listOf<Any>("Ceyal", "Dark Grey", "", "", ""), written.single().extras)
    }

    @Test
    fun yourOwnColumnsAndAMissingOneAreLeftAlone() {
        // "Shop" is a column the app doesn't know, and there's no Condition or In queue column.
        val header = JSONArray(OutfitTracker.HEADERS + listOf("Shop", "color"))
        val own = OutfitTracker.detailColumns(header)
        assertEquals(mapOf(Detail.COLOR to 1), own)
        val row = TrackerRow(shirt.copy(details = mapOf(Detail.COLOR to "Green")), listOf("Chennai Silks", "Green"))
        val here = shirt.copy(details = mapOf(Detail.COLOR to "Dark Green", Detail.IN_QUEUE to Detail.NO))
        val merged = OutfitSync.merge(listOf(here), listOf(row), synced(shirt), emptyList(), mapOf(shirt.id to row.garment.details), own.keys)
        assertFalse(merged.garments.single().inQueue)
        assertEquals(listOf<Any>("Chennai Silks", "Dark Green"), OutfitSync.rowsToWrite(merged.garments, listOf(row), merged.keep, own).single().extras)
    }

    @Test
    fun clothesWithoutAPhotoReachAnotherPhone() {
        val noPhoto = Garment("n1", "", GarmentKind.SHORTS, "Red - Garcon")
        val merged = OutfitSync.merge(emptyList(), listOf(TrackerRow(noPhoto), TrackerRow(shirt, shirtDetails)), emptyMap(), emptyList())
        assertEquals(listOf(noPhoto), merged.garments)
        assertEquals(listOf(shirt), merged.toDownload)
    }
}

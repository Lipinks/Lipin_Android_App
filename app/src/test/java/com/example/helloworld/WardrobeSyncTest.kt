package com.example.helloworld

import android.app.Application
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Rule
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDateTime

/** Adding, changing and queueing clothes, all the way into (a stand-in for) the sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WardrobeSyncTest {
    @get:Rule
    val openYear = Locked(through = 2025)


    /** The Outfit Tracker tab as rows of cells, and the Shirt column's dropdown in DR 2026. */
    private class FakeSheet {
        var headings = OutfitTracker.HEADERS + listOf("Brand", "Color", "Pattern/Wordings", "Material", "Sleeve", "Size", "Size (Letter)", "Purchase Date", "Condition")
        val tracker = mutableListOf<MutableList<Any>>(
            headings.toMutableList(),
            row("Shirt", "Blue Plain - Lucido", "s1", "Lucido", "Sky Blue", "Plain", "Cotton", "Full", 40, "L", 45914, ""),
        )
        val shirts = mutableListOf("Blue Plain - Lucido", "White - College")
        var offline = false
        var listFails = false

        /** Runs once, while the next write to the tab is on its way. */
        var duringWrite: (() -> Unit)? = null

        /** How many clothes had a row each time the dropdown was changed. */
        val rowsWhenListed = mutableListOf<Int>()

        fun addQueueColumn() {
            headings = headings + "In queue"
            tracker.forEachIndexed { i, row -> row += if (i == 0) "In queue" else "" }
        }

        fun row(kind: String, name: String, id: String, vararg details: Any): MutableList<Any> =
            mutableListOf<Any>(kind, name, 12, 46000, "Open", 46355.5, id, "d-$id", "$id.webp", "$kind - $name.webp").apply { addAll(details) }

        /** A row by its headings, from column K on. */
        fun details(row: Int) = headings.drop(10).zip(tracker[row].drop(10)).filter { it.second != "" }.toMap()

        val api = SheetsApi("token", "sheet") { method, url, query, body ->
            if (offline) throw IOException("offline")
            val range = query.firstOrNull { it.first == "ranges" }?.second.orEmpty()
            when {
                url.endsWith("values:batchGet") && OutfitTracker.TAB in range ->
                    JSONObject().put("valueRanges", JSONArray().put(JSONObject().put("values", JSONArray(tracker.map { JSONArray(it) }))))
                url.endsWith("values:batchGet") -> throw SheetsApiException(500, "no history here")
                url.endsWith("values:batchUpdate") -> JSONObject().also {
                    duringWrite?.let { action -> duringWrite = null; action() }
                    write(body!!.getJSONArray("data"))
                }
                url.endsWith("values:batchClear") -> JSONObject().also { clear(body!!.getJSONArray("ranges").getString(0)) }
                url.endsWith(":batchUpdate") -> JSONObject().also {
                    if (listFails) throw SheetsApiException(503, "busy")
                    val rule = body!!.getJSONArray("requests").getJSONObject(0).getJSONObject("setDataValidation").getJSONObject("rule")
                    val values = rule.getJSONObject("condition").getJSONArray("values")
                    rowsWhenListed += tracker.size - 1
                    shirts.clear()
                    (0 until values.length()).forEach { shirts += values.getJSONObject(it).getString("userEnteredValue") }
                }
                method == "GET" -> dropdowns(whole = "W:W" in range)
                else -> error("Unexpected $method $url")
            }
        }

        private fun write(data: JSONArray) = (0 until data.length()).forEach { d ->
            val cells = data.getJSONObject(d)
            val start = cells.getString("range").substringAfter('!').first() - 'A'
            val rows = cells.getJSONArray("values")
            (0 until rows.length()).forEach { r ->
                while (tracker.size <= r + 1) tracker += MutableList<Any>(headings.size) { "" }
                // A null cell means "leave it as it is".
                (0 until rows.getJSONArray(r).length()).forEach { c ->
                    rows.getJSONArray(r).opt(c)?.takeIf { it != JSONObject.NULL }?.let { tracker[r + 1][start + c] = it }
                }
            }
        }

        private fun clear(range: String) {
            val first = Regex("!A(\\d+)").find(range)!!.groupValues[1].toInt()
            while (tracker.size >= first) tracker.removeAt(tracker.lastIndex)
        }

        private fun dropdowns(whole: Boolean): JSONObject {
            val rule = JSONObject().put("customUiMode", "CHIP").put(
                "condition",
                JSONObject().put("type", "ONE_OF_LIST").put("values", JSONArray(shirts.map { JSONObject().put("userEnteredValue", it).put("dropdownStyle", JSONObject()) })),
            )
            val cell = JSONObject().put("dataValidation", rule)
            val cells = if (whole) listOf(JSONObject().put("formattedValue", "Shirt"), cell, cell) else listOf(cell)
            val data = JSONObject().put("rowData", JSONArray(cells.map { JSONObject().put("values", JSONArray().put(it)) }))
            return JSONObject().put("sheets", JSONArray().put(JSONObject().put("properties", JSONObject().put("sheetId", 1)).put("data", JSONArray().put(data))))
        }
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val sheet = FakeSheet()
    private lateinit var wardrobe: WardrobeViewModel

    /** Lets background work finish, until [done]. */
    private fun waitFor(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done()) {
            assertTrue("Took too long", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** The stand-in sheet is laid out like DR 2026 (Shirt in column W), so these run in 2026. */
    private val realClock = SheetConfig.clock.also { SheetConfig.clock = { LocalDateTime.of(2026, 12, 31, 10, 0) } }

    @After
    fun backToNow() {
        SheetConfig.clock = realClock
    }

    private fun open() {
        wardrobe = WardrobeViewModel(app)
        wardrobe.sheets = { sheet.api }
        waitFor { wardrobe.garments != null && wardrobe.backup !is BackupState.Running }
    }

    @Before
    fun aPhoneWithOneShirtFromBeforeDetails() {
        val shirt = Garment("s1", "s1.webp", GarmentKind.SHIRT, "Blue Plain - Lucido", "d-s1", "Shirt - Blue Plain - Lucido.webp")
        java.io.File(app.filesDir, "wardrobe").mkdirs()
        java.io.File(app.filesDir, "wardrobe/outfits.json")
            .writeText(WardrobeJson.encode(WardrobeJson.Saved(listOf(shirt), synced = mapOf("s1" to OutfitSync.key(shirt)))))
        open()
        wardrobe.refresh()
        waitFor { wardrobe.garments.orEmpty().single().details[Detail.BRAND] == "Lucido" }
    }

    private fun addShirt() {
        wardrobe.startAdding()
        wardrobe.updateDraft {
            it.copy(kind = GarmentKind.SHIRT).with(Detail.COLOR, "Red").with(Detail.PATTERN, "Checked").with(Detail.BRAND, "HM")
                .with(Detail.SIZE, "42").with(Detail.PURCHASED, "2026-12-27").with(Detail.CONDITION, "New")
        }
        wardrobe.saveDraft(emptyMap())
        assertEquals(null, wardrobe.draft)
    }

    @Test
    fun newClothesGetARowAndAPlaceInTheList() {
        addShirt()
        waitFor { sheet.shirts.size == 3 && sheet.tracker.size == 3 }
        assertEquals(listOf("Blue Plain - Lucido", "White - College", "Red checked - HM"), sheet.shirts)
        assertEquals(listOf<Any>("Shirt", "Red checked - HM"), sheet.tracker[2].take(2))
        assertEquals(listOf<Any>("", "", ""), sheet.tracker[2].subList(2, 5)) // the sheet's own formulas fill these
        assertEquals(
            mapOf("Brand" to "HM", "Color" to "Red", "Pattern/Wordings" to "Checked", "Size" to 42L, "Purchase Date" to 46383L, "Condition" to "New"),
            sheet.details(2),
        )
        // The row that was there hasn't changed.
        assertEquals(sheet.row("Shirt", "Blue Plain - Lucido", "s1", "Lucido", "Sky Blue", "Plain", "Cotton", "Full", 40, "L", 45914, "").drop(6), sheet.tracker[1].drop(6))
        assertEquals("Red checked - HM", wardrobe.queue(GarmentKind.SHIRT).first { it.garment.id != "s1" }.garment.name)
    }

    @Test
    fun aChangeReachesOnlyItsCell() {
        val before = sheet.details(1)
        wardrobe.startEditing(wardrobe.garments.orEmpty().single())
        wardrobe.updateDraft { it.with(Detail.CONDITION, "Fading").with(Detail.SIZE_LETTER, "") }
        wardrobe.saveDraft(emptyMap())
        waitFor { sheet.details(1)["Condition"] == "Fading" }
        assertEquals(before - "Size (Letter)" + ("Condition" to "Fading"), sheet.details(1))
        assertEquals(2, sheet.shirts.size)
    }

    @Test
    fun withoutInternetItWaitsAndGoesLater() {
        sheet.offline = true
        addShirt()
        waitFor { wardrobe.garments.orEmpty().size == 2 && wardrobe.backup is BackupState.Failed }
        assertEquals(2, sheet.tracker.size)
        // The app is closed and opened again, now online: both the row and the name go.
        sheet.offline = false
        open()
        wardrobe.refresh()
        waitFor { sheet.shirts.size == 3 }
        assertEquals("Red checked - HM", sheet.tracker[2][1])
    }

    @Test
    fun aListThatFailsIsTriedAgain() {
        sheet.listFails = true
        addShirt()
        waitFor { sheet.tracker.size == 3 && wardrobe.backup !is BackupState.Running }
        assertEquals(2, sheet.shirts.size)
        sheet.listFails = false
        wardrobe.refresh()
        waitFor { sheet.shirts.size == 3 }
        assertEquals(3, sheet.tracker.size) // no second row
    }

    @Test
    fun takingClothesOutOfTheQueueLastsAndLeavesTheSheetAlone() {
        val before = sheet.tracker.map { it.toList() }
        wardrobe.setInQueue("s1", false)
        waitFor { wardrobe.queue(GarmentKind.SHIRT).isEmpty() }
        wardrobe.saveQueue()
        waitFor { wardrobe.backup !is BackupState.Running }
        open()
        wardrobe.refresh()
        waitFor { wardrobe.backup !is BackupState.Running }
        assertFalse(wardrobe.garments.orEmpty().single().inQueue)
        assertEquals("Lucido", wardrobe.garments.orEmpty().single().details[Detail.BRAND])
        assertEquals(before, sheet.tracker.map { it.toList() })
    }

    /** The sync that's running lists the new name; the one after it writes the row. Neither happens twice. */
    @Test
    fun clothesAddedDuringASyncGetBothOnce() {
        sheet.duringWrite = { addShirt() }
        wardrobe.startEditing(wardrobe.garments.orEmpty().single())
        wardrobe.updateDraft { it.with(Detail.CONDITION, "Fading") }
        wardrobe.saveDraft(emptyMap())
        waitFor { sheet.shirts.size == 3 && sheet.tracker.size == 3 && wardrobe.backup !is BackupState.Running }
        assertEquals(listOf(1), sheet.rowsWhenListed)
        assertEquals("Fading", sheet.details(1)["Condition"])
        wardrobe.refresh()
        waitFor { wardrobe.backup !is BackupState.Running }
        assertEquals(listOf("Blue Plain - Lucido", "Red checked - HM"), sheet.tracker.drop(1).map { it[1] })
        assertEquals(3, sheet.shirts.size)
    }

    @Test
    fun anInQueueColumnAddedLaterGetsTheChoicesAlreadyMade() {
        wardrobe.setInQueue("s1", false)
        wardrobe.saveQueue()
        waitFor { !wardrobe.garments.orEmpty().single().inQueue && wardrobe.backup !is BackupState.Running }
        sheet.addQueueColumn()
        wardrobe.refresh()
        waitFor { sheet.details(1)["In queue"] == "No" }
        // Cleared in the sheet: it's back in the queue on the phone.
        waitFor { wardrobe.backup !is BackupState.Running }
        sheet.tracker[1][sheet.headings.indexOf("In queue")] = ""
        wardrobe.refresh()
        waitFor { wardrobe.garments.orEmpty().single().inQueue }
    }
}

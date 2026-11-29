package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * One row of the Outfit Tracker tab: [garment] (its ID is "" for a row typed in the sheet without a
 * photo) and [extras], the row's values from column K on (Brand, Color, Size …), carried along
 * untouched so they stay with their garment.
 */
data class TrackerRow(val garment: Garment, val extras: List<Any> = emptyList()) {
    val hasId: Boolean get() = garment.id.isNotEmpty()
}

/** The tab's rows, and how many columns it has (A–J plus your own columns after them). */
data class TrackerSheet(val rows: List<TrackerRow>, val width: Int)

/**
 * The "Outfit Tracker" tab of the Daily Routines sheet: one row per clothes photo, so the list
 * lives in your sheet (where you can read and fix it) instead of a JSON file in Drive.
 *
 * Columns: Kind, Name, Times worn, Last worn, Photo, Added, ID, Drive file, Photo file, Drive name,
 * then any columns of your own (Brand, Color, Size …). The app writes A–B and F onwards. C–E
 * (Times worn, Last worn, Photo link) are the sheet's own formulas in row 1, so the app never
 * touches them.
 */
class OutfitTracker(private val api: SheetsApi) {

    /** Every row. Fails if the tab is missing or its first ten columns are laid out differently. */
    suspend fun read(zone: ZoneId = ZoneId.systemDefault()): TrackerSheet {
        val reply = try {
            api.batchGetValues(
                listOf("${quote(TAB)}!A1:AZ"),
                "valueRenderOption" to "UNFORMATTED_VALUE",
                "dateTimeRenderOption" to "SERIAL_NUMBER",
            )
        } catch (e: SheetsApiException) {
            // A range in a tab that doesn't exist can't be parsed.
            if (e.httpCode == 400) throw SheetLayoutException("Add a tab named \"$TAB\" to your Daily Routines sheet.")
            throw e
        }
        val rows = reply.optJSONArray("valueRanges")?.optJSONObject(0)?.optJSONArray("values") ?: JSONArray()
        val header = rows.optJSONArray(0)
        checkHeaders(header)
        val width = widthOf(header)
        return TrackerSheet(parseRows(rows, width, zone), width)
    }

    /** Replaces the rows with [rows], in order, and empties any rows left over below them. */
    suspend fun write(rows: List<TrackerRow>, width: Int, zone: ZoneId = ZoneId.systemDefault()) {
        val last = rows.size + 1
        val lastColumn = columnLetter(width - 1)
        if (rows.isNotEmpty()) {
            val (names, details) = cells(rows, width, zone)
            api.batchUpdateValues(
                JSONObject()
                    .put("valueInputOption", "RAW")
                    .put(
                        "data",
                        JSONArray()
                            .put(JSONObject().put("range", "${quote(TAB)}!A2:B$last").put("values", names))
                            .put(JSONObject().put("range", "${quote(TAB)}!F2:$lastColumn$last").put("values", details)),
                    ),
            )
        }
        api.batchClearValues(listOf("${quote(TAB)}!A${last + 1}:B", "${quote(TAB)}!F${last + 1}:$lastColumn"))
    }

    companion object {
        const val TAB = "Outfit Tracker"
        val HEADERS = listOf("Kind", "Name", "Times worn", "Last worn", "Photo", "Added", "ID", "Drive file", "Photo file", "Drive name")

        /** Column K, where your own columns start. */
        private val FIRST_EXTRA = HEADERS.size

        /** Google Sheets counts days from 30 December 1899. */
        private val DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)
        private const val NANOS_PER_DAY = 86_400_000_000_000.0

        private fun quote(tab: String) = "'" + tab.replace("'", "''") + "'"

        internal fun checkHeaders(row: JSONArray?) {
            HEADERS.forEachIndexed { i, expected ->
                val actual = row?.opt(i)?.toString()?.trim().orEmpty()
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw SheetLayoutException(
                        "Column ${columnLetter(i)} of the \"$TAB\" tab is headed \"$actual\", but the app expects \"$expected\". " +
                            "Nothing was read or changed.",
                    )
                }
            }
        }

        /** How many columns have a heading: at least A–J. */
        internal fun widthOf(header: JSONArray?): Int {
            var width = HEADERS.size
            for (i in 0 until (header?.length() ?: 0)) {
                if (header?.opt(i)?.toString()?.isNotBlank() == true) width = maxOf(width, i + 1)
            }
            return width
        }

        /** "A" for 0, "K" for 10, "AA" for 26. */
        fun columnLetter(index: Int): String {
            var n = index + 1
            val letters = StringBuilder()
            while (n > 0) {
                val rem = (n - 1) % 26
                letters.insert(0, 'A' + rem)
                n = (n - 1) / 26
            }
            return letters.toString()
        }

        /** Rows 2 onwards (row 1 is the headings). Empty rows are skipped. */
        internal fun parseRows(rows: JSONArray, width: Int, zone: ZoneId = ZoneId.systemDefault()): List<TrackerRow> =
            (1 until rows.length()).mapNotNull { r ->
                val row = rows.optJSONArray(r) ?: return@mapNotNull null
                fun raw(i: Int): Any = row.opt(i)?.takeIf { it != JSONObject.NULL } ?: ""
                fun text(i: Int) = raw(i).toString().trim()
                val extras = (FIRST_EXTRA until width).map { raw(it) }
                val ownCells = listOf(0, 1, 5, 6, 7, 8, 9).map(::text)
                if (ownCells.all { it.isEmpty() } && extras.all { it.toString().isBlank() }) return@mapNotNull null
                val id = text(6)
                val garment = Garment(
                    id = id,
                    photo = text(8).ifEmpty { if (id.isEmpty()) "" else "$id.webp" },
                    kind = kindOf(text(0)),
                    name = text(1),
                    driveId = text(7).ifEmpty { null },
                    driveName = text(9).ifEmpty { null },
                    addedAt = (raw(5) as? Number)?.let { millisOf(it.toDouble(), zone) } ?: 0,
                )
                TrackerRow(garment, extras)
            }

        /** Columns A–B, and F to the last column, for each row, as the API's lists of rows. */
        internal fun cells(rows: List<TrackerRow>, width: Int, zone: ZoneId = ZoneId.systemDefault()): Pair<JSONArray, JSONArray> {
            val names = JSONArray()
            val details = JSONArray()
            rows.forEach { row ->
                val g = row.garment
                names.put(JSONArray().put(g.kind?.label.orEmpty()).put(g.name))
                val cells = JSONArray()
                    .put(if (g.addedAt > 0) serialOf(g.addedAt, zone) else "")
                    .put(g.id)
                    .put(g.driveId.orEmpty())
                    .put(g.photo)
                    .put(g.driveName.orEmpty())
                (0 until width - FIRST_EXTRA).forEach { i -> cells.put(row.extras.getOrNull(i) ?: "") }
                details.put(cells)
            }
            return names to details
        }

        /** "Shirt", "T-Shirt" … (or the enum's own name), ignoring case; null if it's none of them. */
        fun kindOf(text: String): GarmentKind? =
            GarmentKind.entries.firstOrNull { it.label.equals(text, ignoreCase = true) || it.name.equals(text, ignoreCase = true) }

        /** A moment as a Sheets date-time number in [zone], so the Added column reads as a date. */
        fun serialOf(millis: Long, zone: ZoneId): Double {
            val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
            return ChronoUnit.DAYS.between(DAY_ZERO, time.toLocalDate()) + time.toLocalTime().toNanoOfDay() / NANOS_PER_DAY
        }

        fun millisOf(serial: Double, zone: ZoneId): Long {
            val days = floor(serial).toLong()
            val nanos = ((serial - days) * NANOS_PER_DAY).roundToLong()
            return DAY_ZERO.plusDays(days).atStartOfDay().plusNanos(nanos).atZone(zone).toInstant().toEpochMilli()
        }
    }
}

/** Keeps the phone's clothes list and the Outfit Tracker tab in step. */
object OutfitSync {

    /** What a row says about a garment: its kind and name. */
    fun key(garment: Garment): String = "${garment.kind?.name.orEmpty()}|${garment.name.trim()}"

    /**
     * [garments]: the phone's list with the sheet's changes. [toDownload]: photos listed by another
     * phone. [keep]: rows that aren't on this phone but stay in the sheet (those, and rows you
     * typed without a photo).
     */
    data class Result(val garments: List<Garment>, val toDownload: List<Garment>, val keep: List<TrackerRow>)

    /**
     * Applies the sheet's changes to [local]. [synced] is what the sheet said for each garment
     * last time the two matched, so a kind or name changed in the sheet since then wins, and a
     * change made on the phone since then stays (and is written to the sheet next).
     * Rows only in the sheet that are new to this phone (not in [synced], so not deleted here) and
     * not waiting to be binned ([deletedDriveIds]) are kept; those backed up to Drive come back as
     * [Result.toDownload].
     */
    fun merge(local: List<Garment>, sheet: List<TrackerRow>, synced: Map<String, String>, deletedDriveIds: Collection<String>): Result {
        val sheetById = sheet.filter { it.hasId }.associateBy { it.garment.id }
        val garments = local.map { garment ->
            val row = sheetById[garment.id]?.garment ?: return@map garment
            if (synced[garment.id] != key(row)) garment.copy(kind = row.kind, name = row.name) else garment
        }
        val localIds = local.map { it.id }.toSet()
        val keep = sheet.filter { row ->
            val g = row.garment
            !row.hasId || (g.id !in localIds && g.id !in synced && (g.driveId == null || g.driveId !in deletedDriveIds))
        }
        val toDownload = keep.filter { it.hasId && it.garment.driveId != null }.map { it.garment }
        return Result(garments, toDownload, keep)
    }

    /**
     * The rows to write: the phone's garments, each with its own columns (Brand, Color …) from
     * [sheet], then the [keep] rows that are still not on the phone, in the sheet's order. A photo
     * new to the sheet takes over a row without a photo that has the same kind and name, so a
     * photo you add for clothes already listed joins that row.
     */
    fun rowsToWrite(local: List<Garment>, sheet: List<TrackerRow>, keep: List<TrackerRow>): List<TrackerRow> {
        val extrasById = sheet.filter { it.hasId }.associate { it.garment.id to it.extras }
        val claimed = mutableSetOf<Int>()
        val managed = local.map { g ->
            val extras = extrasById[g.id] ?: keep.indices
                .firstOrNull { i ->
                    val row = keep[i]
                    i !in claimed && !row.hasId && g.isLinked && row.garment.kind == g.kind &&
                        row.garment.name.trim().equals(g.name.trim(), ignoreCase = true)
                }
                ?.let { claimed += it; keep[it].extras }
                .orEmpty()
            TrackerRow(g, extras)
        }
        val localIds = local.map { it.id }.toSet()
        val rest = keep.filterIndexed { i, row -> i !in claimed && !(row.hasId && row.garment.id in localIds) }
        return managed + rest
    }

    /** Whether writing [list] would change the tab's rows (ignoring the Added times, which the sheet rounds). */
    fun rowsDiffer(list: List<TrackerRow>, sheet: List<TrackerRow>): Boolean {
        fun cell(value: Any?): String = (value as? Number)?.toDouble()?.toString() ?: value?.toString()?.trim().orEmpty()
        fun row(r: TrackerRow): List<Any?> {
            val g = r.garment
            return listOf(g.kind?.name, g.name.trim(), g.id, g.driveId, g.photo, g.driveName) + r.extras.map(::cell).dropLastWhile { it.isEmpty() }
        }
        return list.map(::row) != sheet.map(::row)
    }
}

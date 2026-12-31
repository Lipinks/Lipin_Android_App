package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * One row of the Outfit Tracker tab: [garment] (its ID is "" for a row typed in the sheet) and
 * [extras], the row's cells from column K on as they are in the sheet. The columns the app knows
 * ([Detail]) are also in the garment's details; any others just stay with their row.
 */
data class TrackerRow(val garment: Garment, val extras: List<Any> = emptyList()) {
    val hasId: Boolean get() = garment.id.isNotEmpty()
}

/**
 * The tab's rows, how many columns it has (A–J plus your own columns after them), and where among
 * a row's [TrackerRow.extras] each detail is. A detail without a column isn't in [columns].
 */
data class TrackerSheet(
    val rows: List<TrackerRow>,
    val width: Int,
    val columns: Map<Detail, Int> = emptyMap(),
    /** Every cell as it was read, row by row from row 2, so a write can leave alone the ones that already say the same. */
    val cells: List<List<Any>> = emptyList(),
)

/**
 * The "Outfit Tracker" tab of the Daily Routines sheet: one row per piece of clothing, so the
 * list lives in your sheet (where you can read and fix it) instead of a JSON file in Drive.
 *
 * Columns: Kind, Name, Times worn, Last worn, Photo, Added, ID, Drive file, Photo file, Drive name,
 * then the details (Brand, Color, Size …) and any columns of your own. The app writes A–B and F onwards. C–E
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
        val cells = (1 until rows.length()).map { r ->
            val row = rows.optJSONArray(r) ?: JSONArray()
            (0 until row.length()).map { c -> row.opt(c)?.takeIf { it != JSONObject.NULL } ?: "" }
        }
        return TrackerSheet(parseRows(rows, width, zone), width, detailColumns(header), cells)
    }

    /**
     * Makes the tab's rows [rows], in order, and empties any rows left over below them. [before]
     * is [TrackerSheet.cells] from the read this write is based on: a cell that already says the
     * same isn't sent, so a formula of yours in it stays a formula instead of becoming its result.
     */
    suspend fun write(rows: List<TrackerRow>, width: Int, zone: ZoneId = ZoneId.systemDefault(), before: List<List<Any>> = emptyList()) {
        val last = rows.size + 1
        val lastColumn = columnLetter(width - 1)
        if (rows.isNotEmpty()) {
            val (names, details) = cells(rows, width, zone)
            val data = JSONArray()
            changedOnly(names, before, firstColumn = 0)?.let { data.put(JSONObject().put("range", "${quote(TAB)}!A2:B$last").put("values", it)) }
            changedOnly(details, before, firstColumn = FIRST_WRITTEN)?.let { data.put(JSONObject().put("range", "${quote(TAB)}!F2:$lastColumn$last").put("values", it)) }
            if (data.length() > 0) api.batchUpdateValues(JSONObject().put("valueInputOption", "RAW").put("data", data))
        }
        // Without [before] there's no telling whether rows are left over, so they're emptied anyway.
        if (before.isEmpty() || before.size > rows.size) {
            api.batchClearValues(listOf("${quote(TAB)}!A${last + 1}:B", "${quote(TAB)}!F${last + 1}:$lastColumn"))
        }
    }

    companion object {
        const val TAB = "Outfit Tracker"
        val HEADERS = listOf("Kind", "Name", "Times worn", "Last worn", "Photo", "Added", "ID", "Drive file", "Photo file", "Drive name")

        /** Column K, where your own columns start. */
        private val FIRST_EXTRA = HEADERS.size

        /** Column F ("Added"), where the app's second stretch of columns starts; C–E are the sheet's formulas. */
        private const val FIRST_WRITTEN = 5

        /**
         * [grid] (rows of cells starting at column [firstColumn]) with null in place of every cell
         * that [before] already has: the API skips those. Null when nothing is left to write.
         */
        internal fun changedOnly(grid: JSONArray, before: List<List<Any>>, firstColumn: Int): JSONArray? {
            var changed = false
            val result = JSONArray()
            for (r in 0 until grid.length()) {
                val row = grid.getJSONArray(r)
                val old = before.getOrNull(r)
                val cells = JSONArray()
                for (c in 0 until row.length()) {
                    val value = row.get(c)
                    if (old != null && same(old.getOrNull(firstColumn + c), value)) {
                        cells.put(JSONObject.NULL)
                    } else {
                        cells.put(value)
                        changed = true
                    }
                }
                result.put(cells)
            }
            return result.takeIf { changed }
        }

        /** Numbers within a second of each other (a time comes back from the sheet a hair off), otherwise the very same value. */
        private fun same(old: Any?, new: Any): Boolean =
            if (old is Number && new is Number) abs(old.toDouble() - new.toDouble()) < 1e-5 else (old ?: "") == new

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

        /** Where each detail's column is, counted from column K, by its heading. */
        internal fun detailColumns(header: JSONArray?): Map<Detail, Int> {
            val headings = (FIRST_EXTRA until (header?.length() ?: 0)).map { header?.opt(it)?.toString()?.trim().orEmpty() }
            return Detail.entries
                .associateWith { detail -> headings.indexOfFirst { it.equals(detail.heading, ignoreCase = true) } }
                .filterValues { it >= 0 }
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
        internal fun parseRows(rows: JSONArray, width: Int, zone: ZoneId = ZoneId.systemDefault()): List<TrackerRow> {
            val columns = detailColumns(rows.optJSONArray(0))
            return (1 until rows.length()).mapNotNull { r ->
                val row = rows.optJSONArray(r) ?: return@mapNotNull null
                fun raw(i: Int): Any = row.opt(i)?.takeIf { it != JSONObject.NULL } ?: ""
                fun text(i: Int) = raw(i).toString().trim()
                val extras = (FIRST_EXTRA until width).map { raw(it) }
                val ownCells = listOf(0, 1, 5, 6, 7, 8, 9).map(::text)
                if (ownCells.all { it.isEmpty() } && extras.all { it.toString().isBlank() }) return@mapNotNull null
                val id = text(6)
                val garment = Garment(
                    id = id,
                    // Without a photo on Drive there's none to fetch.
                    photo = text(8).ifEmpty { if (id.isEmpty() || text(7).isEmpty()) "" else "$id.webp" },
                    kind = kindOf(text(0)),
                    name = text(1),
                    driveId = text(7).ifEmpty { null },
                    driveName = text(9).ifEmpty { null },
                    addedAt = (raw(5) as? Number)?.let { millisOf(it.toDouble(), zone) } ?: 0,
                    details = columns.mapValues { (detail, i) -> detail.fromCell(extras.getOrNull(i)) }.filterValues { it.isNotEmpty() },
                )
                TrackerRow(garment, extras)
            }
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
     * [garments]: the phone's list with the sheet's changes, and clothes without a photo that
     * another phone added. [toDownload]: photos listed by another phone. [keep]: rows that aren't
     * on this phone but stay in the sheet (those, and rows you typed yourself).
     */
    data class Result(val garments: List<Garment>, val toDownload: List<Garment>, val keep: List<TrackerRow>)

    /**
     * Applies the sheet's changes to [local]. [synced] is what the sheet said for each garment
     * last time the two matched, so a kind or name changed in the sheet since then wins, and a
     * change made on the phone since then stays (and is written to the sheet next).
     * [syncedDetails] is the same for each detail in one of the tab's [columns], one by one, so a
     * brand fixed in the sheet and a condition noted on the phone both stay.
     * Rows only in the sheet that are new to this phone (not in [synced], so not deleted here) and
     * not waiting to be binned ([deletedDriveIds]) are kept; those backed up to Drive come back as
     * [Result.toDownload].
     */
    fun merge(
        local: List<Garment>,
        sheet: List<TrackerRow>,
        synced: Map<String, String>,
        deletedDriveIds: Collection<String>,
        syncedDetails: Map<String, Map<Detail, String>> = emptyMap(),
        columns: Set<Detail> = emptySet(),
    ): Result {
        val sheetById = sheet.filter { it.hasId }.associateBy { it.garment.id }
        val garments = local.map { garment ->
            val row = sheetById[garment.id]?.garment
                // New here, but already typed in the sheet: what that row says fills the gaps.
                ?: return@map typedRow(sheet, garment)?.let { garment.copy(details = it.garment.details + garment.details.filterValues(String::isNotBlank)) } ?: garment
            val named = if (synced[garment.id] != key(row)) garment.copy(kind = row.kind, name = row.name) else garment
            named.copy(details = mergeDetails(garment.details, row.details, syncedDetails[garment.id], columns))
        }
        val localIds = local.map { it.id }.toSet()
        val keep = sheet.filter { row ->
            val g = row.garment
            !row.hasId || (g.id !in localIds && g.id !in synced && (g.driveId == null || g.driveId !in deletedDriveIds))
        }
        val toDownload = keep.filter { it.hasId && it.garment.driveId != null }.map { it.garment }
        val withoutPhoto = keep.filter { it.hasId && it.garment.photo.isEmpty() && it.garment.driveId == null && it.garment.isLinked }.map { it.garment }
        return Result(garments + withoutPhoto, toDownload, keep)
    }

    /** [before] is null until this phone has synced the garment's details once. */
    private fun mergeDetails(
        here: Map<Detail, String>,
        sheet: Map<Detail, String>,
        before: Map<Detail, String>?,
        columns: Set<Detail>,
    ): Map<Detail, String> = Detail.entries.associateWith { detail ->
        val mine = here[detail]
        val theirs = sheet[detail].orEmpty()
        when {
            detail !in columns -> mine.orEmpty()
            before == null -> mine ?: theirs
            theirs != before[detail].orEmpty() -> theirs
            else -> mine.orEmpty()
        }
    }.filterValues { it.isNotBlank() }

    /** The row you typed in the sheet, without an ID, for the same clothes as [garment]. */
    private fun typedRow(sheet: List<TrackerRow>, garment: Garment): TrackerRow? =
        sheet.firstOrNull { !it.hasId && garment.isLinked && sameClothes(it.garment, garment) }

    private fun sameClothes(a: Garment, b: Garment) = a.kind == b.kind && a.name.trim().equals(b.name.trim(), ignoreCase = true)

    /**
     * The rows to write: the phone's garments, each with its details in their [columns] and your
     * other columns from [sheet], then the [keep] rows that are still not on the phone, in the
     * sheet's order. Clothes new to the sheet take over a row you typed with the same kind and name.
     */
    fun rowsToWrite(
        local: List<Garment>,
        sheet: List<TrackerRow>,
        keep: List<TrackerRow>,
        columns: Map<Detail, Int> = emptyMap(),
    ): List<TrackerRow> {
        val extrasById = sheet.filter { it.hasId }.associate { it.garment.id to it.extras }
        val claimed = mutableSetOf<Int>()
        val managed = local.map { g ->
            val extras = extrasById[g.id]
            if (extras != null) return@map TrackerRow(g, withDetails(extras, g.details, columns))
            val typed = keep.indices.firstOrNull { i -> i !in claimed && !keep[i].hasId && g.isLinked && sameClothes(keep[i].garment, g) }
            if (typed == null) return@map TrackerRow(g, withDetails(emptyList(), g.details, columns))
            claimed += typed
            TrackerRow(g, withDetails(keep[typed].extras, keep[typed].garment.details + g.details, columns))
        }
        val localIds = local.map { it.id }.toSet()
        val rest = keep.filterIndexed { i, row -> i !in claimed && !(row.hasId && row.garment.id in localIds) }
        return managed + rest
    }

    /** [cells] with each detail in its column. A cell that already says the same is left exactly as it is. */
    private fun withDetails(cells: List<Any>, details: Map<Detail, String>, columns: Map<Detail, Int>): List<Any> {
        val result = cells.toMutableList()
        columns.forEach { (detail, i) ->
            val text = details[detail].orEmpty().trim()
            while (result.size <= i) result += ""
            if (detail.fromCell(result[i]) != text) result[i] = detail.toCell(text)
        }
        return result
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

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
 * The "Outfit Tracker" tab of the Daily Routines sheet: one row per clothes photo, so the list
 * lives in your sheet (where you can read and fix it) instead of a JSON file in Drive.
 *
 * Columns: Kind, Name, Times worn, Last worn, Photo, Added, ID, Drive file, Photo file, Drive name.
 * The app writes A–B and F–J. C–E (Times worn, Last worn, Photo link) are the sheet's own
 * formulas in row 1, so the app never touches them.
 */
class OutfitTracker(private val api: SheetsApi) {

    /** Every row with an ID, as garments. Fails if the tab is missing or laid out differently. */
    suspend fun read(): List<Garment> {
        val reply = try {
            api.batchGetValues(
                listOf("${quote(TAB)}!A1:J"),
                "valueRenderOption" to "UNFORMATTED_VALUE",
                "dateTimeRenderOption" to "SERIAL_NUMBER",
            )
        } catch (e: SheetsApiException) {
            // A range in a tab that doesn't exist can't be parsed.
            if (e.httpCode == 400) throw SheetLayoutException("Add a tab named \"$TAB\" to your Daily Routines sheet.")
            throw e
        }
        val rows = reply.optJSONArray("valueRanges")?.optJSONObject(0)?.optJSONArray("values") ?: JSONArray()
        checkHeaders(rows.optJSONArray(0))
        return rowsToGarments(rows)
    }

    /** Replaces the rows with [garments], in order, and empties any rows left over below them. */
    suspend fun write(garments: List<Garment>, zone: ZoneId = ZoneId.systemDefault()) {
        val last = garments.size + 1
        if (garments.isNotEmpty()) {
            val (names, details) = cells(garments, zone)
            api.batchUpdateValues(
                JSONObject()
                    .put("valueInputOption", "RAW")
                    .put(
                        "data",
                        JSONArray()
                            .put(JSONObject().put("range", "${quote(TAB)}!A2:B$last").put("values", names))
                            .put(JSONObject().put("range", "${quote(TAB)}!F2:J$last").put("values", details)),
                    ),
            )
        }
        api.batchClearValues(listOf("${quote(TAB)}!A${last + 1}:B", "${quote(TAB)}!F${last + 1}:J"))
    }

    companion object {
        const val TAB = "Outfit Tracker"
        val HEADERS = listOf("Kind", "Name", "Times worn", "Last worn", "Photo", "Added", "ID", "Drive file", "Photo file", "Drive name")

        /** Google Sheets counts days from 30 December 1899. */
        private val DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)
        private const val NANOS_PER_DAY = 86_400_000_000_000.0

        private fun quote(tab: String) = "'" + tab.replace("'", "''") + "'"

        internal fun checkHeaders(row: JSONArray?) {
            HEADERS.forEachIndexed { i, expected ->
                val actual = row?.opt(i)?.toString()?.trim().orEmpty()
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw SheetLayoutException(
                        "Column ${'A' + i} of the \"$TAB\" tab is headed \"$actual\", but the app expects \"$expected\". " +
                            "Nothing was read or changed.",
                    )
                }
            }
        }

        /** Rows 2 onwards (row 1 is the headings) as garments. Rows without an ID are skipped. */
        internal fun rowsToGarments(rows: JSONArray, zone: ZoneId = ZoneId.systemDefault()): List<Garment> =
            (1 until rows.length()).mapNotNull { r ->
                val row = rows.optJSONArray(r) ?: return@mapNotNull null
                fun text(i: Int) = row.opt(i)?.takeIf { it != JSONObject.NULL }?.toString()?.trim().orEmpty()
                val id = text(6).ifEmpty { return@mapNotNull null }
                Garment(
                    id = id,
                    photo = text(8).ifEmpty { "$id.webp" },
                    kind = kindOf(text(0)),
                    name = text(1),
                    driveId = text(7).ifEmpty { null },
                    driveName = text(9).ifEmpty { null },
                    addedAt = (row.opt(5) as? Number)?.let { millisOf(it.toDouble(), zone) } ?: 0,
                )
            }

        /** Columns A–B and F–J for each garment, as the API's lists of rows. */
        internal fun cells(garments: List<Garment>, zone: ZoneId = ZoneId.systemDefault()): Pair<JSONArray, JSONArray> {
            val names = JSONArray()
            val details = JSONArray()
            garments.forEach { g ->
                names.put(JSONArray().put(g.kind?.label.orEmpty()).put(g.name))
                details.put(
                    JSONArray()
                        .put(if (g.addedAt > 0) serialOf(g.addedAt, zone) else "")
                        .put(g.id)
                        .put(g.driveId.orEmpty())
                        .put(g.photo)
                        .put(g.driveName.orEmpty()),
                )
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

    data class Result(val garments: List<Garment>, val toDownload: List<Garment>)

    /** Whether writing [list] would change the tab's rows (ignoring the Added times, which the sheet rounds). */
    fun rowsDiffer(list: List<Garment>, sheet: List<Garment>): Boolean {
        fun row(g: Garment) = listOf(g.kind?.name, g.name.trim(), g.id, g.driveId, g.photo, g.driveName)
        return list.map(::row) != sheet.map(::row)
    }

    /**
     * Applies the sheet's changes to [local]. [synced] is what the sheet said for each garment
     * last time the two matched, so a kind or name changed in the sheet since then wins, and a
     * change made on the phone since then stays (and is written to the sheet next).
     * Rows only in the sheet that are new to this phone (not in [synced], so not deleted here),
     * backed up to Drive and not waiting to be binned ([deletedDriveIds]), come back as
     * [Result.toDownload].
     */
    fun merge(local: List<Garment>, sheet: List<Garment>, synced: Map<String, String>, deletedDriveIds: Collection<String>): Result {
        val sheetById = sheet.associateBy { it.id }
        val garments = local.map { garment ->
            val row = sheetById[garment.id] ?: return@map garment
            if (synced[garment.id] != key(row)) garment.copy(kind = row.kind, name = row.name) else garment
        }
        val localIds = local.map { it.id }.toSet()
        val toDownload = sheet.filter {
            it.id !in localIds && it.id !in synced && it.driveId != null && it.driveId !in deletedDriveIds
        }
        return Result(garments, toDownload)
    }
}

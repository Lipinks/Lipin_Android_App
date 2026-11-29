package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/** A tab's row-1 headings don't match [RoutineField], so the app refuses to touch it. */
class SheetLayoutException(message: String) : Exception(message)

/** The date's row disappeared between loading and saving. */
class RowMissingException(message: String) : Exception(message)

/** One day loaded from the sheet. [options] holds each dropdown column's choices. */
data class LoadedDay(
    val row: Int,
    val entry: DayEntry,
    val options: Map<RoutineField, List<String>>,
)

/** Finds a date's row in the sheet, reads it into a [DayEntry], and writes changes back. */
class RoutineRepository(private val api: SheetsApi) {

    /** Loads [date]'s row, or returns null if the sheet has no row for that date. */
    suspend fun load(date: LocalDate): LoadedDay? {
        val tab = SheetConfig.TAB_NAME
        val row = findRow(tab, date) ?: return null

        val reply = api.getCells(
            range = "${quote(tab)}!A$row:$LAST_COLUMN$row",
            fields = "sheets(data(rowData(values(effectiveValue,formattedValue,dataValidation))))",
        )
        val cells = reply.optJSONArray("sheets")?.optJSONObject(0)
            ?.optJSONArray("data")?.optJSONObject(0)
            ?.optJSONArray("rowData")?.optJSONObject(0)
            ?.optJSONArray("values")

        var entry = DayEntry()
        val options = mutableMapOf<RoutineField, List<String>>()
        for (field in RoutineField.entries) {
            val cell = cells?.optJSONObject(field.columnIndex)
            entry = when (field.kind) {
                FieldKind.TIME -> entry.withTime(field, timeOf(cell))
                FieldKind.CHECK -> entry.withCheck(field, isTrue(cell))
                FieldKind.CHOICE, FieldKind.MULTI_CHOICE, FieldKind.TEXT ->
                    entry.withText(field, cell?.optString("formattedValue").orEmpty())
            }
            if (field.kind == FieldKind.CHOICE || field.kind == FieldKind.MULTI_CHOICE) {
                options[field] = dropdownOptions(cell)
            }
        }

        return LoadedDay(row, entry, options)
    }

    /** Writes the given [fields] of [entry] into [date]'s row. Other cells are left alone. */
    suspend fun save(date: LocalDate, entry: DayEntry, fields: List<RoutineField>) {
        val tab = SheetConfig.TAB_NAME
        // Look the row up again, in case rows were added or removed in the sheet since loading.
        val row = findRow(tab, date)
            ?: throw RowMissingException("The row for this date is no longer in the '$tab' tab.")

        val data = JSONArray()
        for (field in fields) {
            data.put(
                JSONObject()
                    .put("range", "${quote(tab)}!${field.column}$row")
                    .put("values", JSONArray().put(JSONArray().put(sheetValue(entry, field))))
            )
        }
        // RAW stores exactly what we send: text never turns into a formula or a date.
        api.batchUpdateValues(JSONObject().put("valueInputOption", "RAW").put("data", data))
    }

    /**
     * Reads every 2026 day for analytics, in one request: the date column plus the few columns
     * the charts and summaries need. Read-only; nothing in the sheet changes.
     */
    suspend fun loadYear(): List<DayRecord> {
        val tab = SheetConfig.TAB_NAME
        val fields = listOf(
            RoutineField.WAKE_UP, RoutineField.SLEEP, RoutineField.OFFICE_IN, RoutineField.OFFICE_OUT,
            RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO, RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO,
            RoutineField.CYCLING, RoutineField.BOOK, RoutineField.HAPPY, RoutineField.SE,
        )
        val reply = api.batchGetValues(
            listOf("${quote(tab)}!A1:${LAST_COLUMN}1", "${quote(tab)}!A:A") +
                fields.map { "${quote(tab)}!${it.column}:${it.column}" },
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(tab, ranges?.optJSONObject(0)?.optJSONArray("values"))

        fun column(index: Int): JSONArray? = ranges?.optJSONObject(index)?.optJSONArray("values")?.optJSONArray(0)
        val dates = column(1) ?: return emptyList()
        val columns = fields.withIndex().associate { (i, field) -> field to column(i + 2) }

        return (0 until dates.length()).mapNotNull { row ->
            val date = dateOf(dates.opt(row))?.takeIf { SheetConfig.isInRange(it) } ?: return@mapNotNull null
            fun raw(field: RoutineField): Any? = columns[field]?.opt(row)
            DayRecord(
                date = date,
                wakeUp = timeOfValue(raw(RoutineField.WAKE_UP)),
                sleep = timeOfValue(raw(RoutineField.SLEEP)),
                officeIn = timeOfValue(raw(RoutineField.OFFICE_IN)),
                officeOut = timeOfValue(raw(RoutineField.OFFICE_OUT)),
                lunchFrom = timeOfValue(raw(RoutineField.LUNCH_FROM)),
                lunchTo = timeOfValue(raw(RoutineField.LUNCH_TO)),
                snacksFrom = timeOfValue(raw(RoutineField.SNACKS_FROM)),
                snacksTo = timeOfValue(raw(RoutineField.SNACKS_TO)),
                cycling = isTrueValue(raw(RoutineField.CYCLING)),
                book = isTrueValue(raw(RoutineField.BOOK)),
                // Happy and SE days are the ticked days of columns AC ("M") and AD ("SE").
                happy = isTrueValue(raw(RoutineField.HAPPY)),
                se = isTrueValue(raw(RoutineField.SE)),
            )
        }
    }

    /**
     * The entries of [dates], for the "incomplete days" marker. Dates without a row are left out.
     * Two reads: the date column, then just those rows. Read-only.
     */
    suspend fun loadEntries(dates: List<LocalDate>): Map<LocalDate, DayEntry> {
        if (dates.isEmpty()) return emptyMap()
        val tab = SheetConfig.TAB_NAME
        val rows = findRows(tab, dates.toSet()).toList()
        if (rows.isEmpty()) return emptyMap()
        val reply = api.batchGetValues(
            rows.map { (_, row) -> "${quote(tab)}!A$row:$LAST_COLUMN$row" },
            "majorDimension" to "ROWS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        return rows.withIndex().associate { (i, pair) ->
            pair.first to entryOf(ranges?.optJSONObject(i)?.optJSONArray("values")?.optJSONArray(0))
        }
    }

    /** A [DayEntry] from one row's raw values (A onwards). */
    private fun entryOf(cells: JSONArray?): DayEntry {
        var entry = DayEntry()
        for (field in RoutineField.entries) {
            val raw = cells?.opt(field.columnIndex)?.takeIf { it != JSONObject.NULL }
            entry = when (field.kind) {
                FieldKind.TIME -> entry.withTime(field, timeOfValue(raw))
                FieldKind.CHECK -> entry.withCheck(field, isTrueValue(raw))
                FieldKind.CHOICE, FieldKind.MULTI_CHOICE, FieldKind.TEXT -> entry.withText(field, raw?.toString().orEmpty())
            }
        }
        return entry
    }

    /** What you wore each 2026 day: Shirt (W) and Pant (X), for the outfit queue. One read. */
    suspend fun loadOutfitHistory(): Map<LocalDate, Worn> {
        val tab = SheetConfig.TAB_NAME
        val shirt = RoutineField.SHIRT.column
        val pant = RoutineField.PANT.column
        val reply = api.batchGetValues(
            listOf(
                "${quote(tab)}!A1:${LAST_COLUMN}1", "${quote(tab)}!A:A",
                "${quote(tab)}!$shirt:$shirt", "${quote(tab)}!$pant:$pant",
            ),
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(tab, ranges?.optJSONObject(0)?.optJSONArray("values"))

        fun column(index: Int): JSONArray? = ranges?.optJSONObject(index)?.optJSONArray("values")?.optJSONArray(0)
        val dates = column(1) ?: return emptyMap()
        val shirts = column(2)
        val pants = column(3)
        return (0 until dates.length()).mapNotNull { row ->
            val date = dateOf(dates.opt(row))?.takeIf { SheetConfig.isInRange(it) } ?: return@mapNotNull null
            val worn = Worn(shirts?.opt(row)?.toString()?.trim().orEmpty(), pants?.opt(row)?.toString()?.trim().orEmpty())
            if (worn.shirt.isEmpty() && worn.pant.isEmpty()) null else date to worn
        }.toMap()
    }

    /** The 2026 dates whose 😃 (column AC, "M") is ticked, for the widget's bar. One small read. */
    suspend fun loadHappyDates(): Set<LocalDate> {
        val tab = SheetConfig.TAB_NAME
        val happy = RoutineField.HAPPY.column
        val reply = api.batchGetValues(
            listOf("${quote(tab)}!A1:${LAST_COLUMN}1", "${quote(tab)}!A:A", "${quote(tab)}!$happy:$happy"),
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(tab, ranges?.optJSONObject(0)?.optJSONArray("values"))

        fun column(index: Int): JSONArray? = ranges?.optJSONObject(index)?.optJSONArray("values")?.optJSONArray(0)
        val dates = column(1) ?: return emptySet()
        val ticks = column(2)
        return (0 until dates.length()).mapNotNull { row ->
            dateOf(dates.opt(row))?.takeIf { SheetConfig.isInRange(it) && isTrueValue(ticks?.opt(row)) }
        }.toSet()
    }

    /** Returns the 1-based row whose column A holds [date], after checking the tab's headings. */
    private suspend fun findRow(tab: String, date: LocalDate): Int? = findRows(tab, setOf(date))[date]

    /** The 1-based row of each of [dates] that the tab has, after checking its headings. */
    private suspend fun findRows(tab: String, dates: Set<LocalDate>): Map<LocalDate, Int> {
        val reply = api.batchGetValues(
            listOf("${quote(tab)}!A:A", "${quote(tab)}!A1:${LAST_COLUMN}1"),
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(tab, ranges?.optJSONObject(1)?.optJSONArray("values"))

        val column = ranges?.optJSONObject(0)?.optJSONArray("values")?.optJSONArray(0) ?: return emptyMap()
        val found = mutableMapOf<LocalDate, Int>()
        for (i in 0 until column.length()) {
            val date = dateOf(column.opt(i)) ?: continue
            if (date in dates && date !in found) found[date] = i + 1
        }
        return found
    }

    private fun checkHeaders(tab: String, columns: JSONArray?) {
        for (field in RoutineField.entries) {
            val actual = columns?.optJSONArray(field.columnIndex)?.opt(0)?.toString()?.trim().orEmpty()
            if (!actual.equals(field.header, ignoreCase = true)) {
                throw SheetLayoutException(
                    "Column ${field.column} in the '$tab' tab is headed \"$actual\", but the app " +
                        "expects \"${field.header}\" (${field.label}). Nothing was read or changed. " +
                        "Update RoutineFields.kt to match the sheet."
                )
            }
        }
    }

    private fun sheetValue(entry: DayEntry, field: RoutineField): Any = when (field.kind) {
        // Sheets stores a time as a fraction of a day: 6:00 AM = 0.25. An empty string clears the cell.
        FieldKind.TIME -> entry.time(field)?.let { (it.hour * 60 + it.minute) / MINUTES_PER_DAY } ?: ""
        FieldKind.CHECK -> entry.isChecked(field)
        FieldKind.CHOICE, FieldKind.MULTI_CHOICE -> entry.text(field)
        FieldKind.TEXT -> entry.text(field).trim()
    }

    private fun timeOf(cell: JSONObject?): LocalTime? {
        val value = cell?.optJSONObject("effectiveValue") ?: return null
        return timeOfValue(if (value.has("numberValue")) value.getDouble("numberValue") else value.optString("stringValue"))
    }

    /** A time from a raw sheet value: a fraction of a day (0.25 = 6:00 AM) or text like "7:30 AM". */
    private fun timeOfValue(raw: Any?): LocalTime? = when (raw) {
        is Number -> {
            val dayFraction = raw.toDouble().let { it - floor(it) }
            val minutes = (dayFraction * MINUTES_PER_DAY).roundToInt() % 1440
            LocalTime.of(minutes / 60, minutes % 60)
        }
        is String -> raw.trim().takeIf { it.isNotEmpty() }?.let { text ->
            TEXT_TIME_FORMATS.firstNotNullOfOrNull { runCatching { LocalTime.parse(text, it) }.getOrNull() }
        }
        else -> null
    }

    private fun isTrue(cell: JSONObject?): Boolean {
        val value = cell?.optJSONObject("effectiveValue") ?: return false
        return isTrueValue(if (value.has("boolValue")) value.getBoolean("boolValue") else value.optString("stringValue"))
    }

    /** A ticked box: TRUE, the text "TRUE", or 1 (how =TRUE() formulas sometimes come through). */
    private fun isTrueValue(raw: Any?): Boolean =
        raw == true ||
            (raw is String && raw.trim().equals("TRUE", ignoreCase = true)) ||
            (raw is Number && raw.toDouble() == 1.0)

    private fun dropdownOptions(cell: JSONObject?): List<String> {
        val condition = cell?.optJSONObject("dataValidation")?.optJSONObject("condition") ?: return emptyList()
        if (condition.optString("type") != "ONE_OF_LIST") return emptyList()
        val values = condition.optJSONArray("values") ?: return emptyList()
        return (0 until values.length()).mapNotNull { i ->
            values.optJSONObject(i)?.optString("userEnteredValue")?.takeIf { it.isNotBlank() }
        }
    }

    private fun dateOf(cell: Any?): LocalDate? = when (cell) {
        is Number -> SHEETS_DAY_ZERO.plusDays(floor(cell.toDouble()).toLong())
        is String -> cell.trim().takeIf { it.isNotEmpty() }?.let { text ->
            TEXT_DATE_FORMATS.firstNotNullOfOrNull { runCatching { LocalDate.parse(text, it) }.getOrNull() }
        }
        else -> null
    }

    private fun quote(tab: String) = "'" + tab.replace("'", "''") + "'"

    private companion object {
        const val MINUTES_PER_DAY = 1440.0

        /** The right-most column the app reads, for example "AB". */
        val LAST_COLUMN: String = RoutineField.entries.maxBy { it.columnIndex }.column

        /** Google Sheets stores a date as the number of days since 30 December 1899. */
        val SHEETS_DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)

        /** Only used for dates typed as plain text. Day-first formats are tried first. */
        val TEXT_DATE_FORMATS = listOf("d/M/uuuu", "d-M-uuuu", "d.M.uuuu", "uuuu-M-d", "d MMM uuuu", "d-MMM-uuuu")
            .map(::formatter)

        /** Only used for times typed as plain text. */
        val TEXT_TIME_FORMATS = listOf("h:mm a", "h:mma", "H:mm").map(::formatter)

        fun formatter(pattern: String) = DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT)
    }
}

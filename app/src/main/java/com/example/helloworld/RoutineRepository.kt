package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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

    /** A year's tab: its name, and where its columns are. */
    private class Tab(year: Int) {
        val name: String = SheetConfig.tabName(year)
        val layout: DayLayout = DayLayout.of(year)

        /** The name the way a range needs it. */
        val quoted: String = "'" + name.replace("'", "''") + "'"
        val lastColumn: String get() = layout.lastColumn
        fun column(field: RoutineField): String = layout.column(field)
        fun index(field: RoutineField): Int = layout.columnIndex(field)
        override fun toString(): String = name
    }

    /** Loads [date]'s row, or returns null if the sheet has no row for that date. */
    suspend fun load(date: LocalDate): LoadedDay? {
        val tab = Tab(date.year)
        val (row, cells) = rowsSeen[date]?.let { knownRow(tab, date, it) }
            ?: findRow(tab, date)?.let { it to rowCells(tab, it) }
            ?: return null

        var entry = DayEntry()
        val options = mutableMapOf<RoutineField, List<String>>()
        for (field in tab.layout.fields) {
            val cell = cells?.optJSONObject(tab.index(field))
            entry = when (field.kind) {
                FieldKind.TIME -> entry.withTime(field, timeOf(cell))
                FieldKind.CHECK -> entry.withCheck(field, isTrue(cell))
                FieldKind.CHOICE, FieldKind.MULTI_CHOICE, FieldKind.TEXT ->
                    entry.withText(field, cell?.optString("formattedValue").orEmpty())
            }
            if (field == RoutineField.MOVIES) {
                // The text stays as it's typed in the sheet; only the links come along.
                entry = entry.copy(movieLinks = DayEntry().withMovies(MovieCell.read(cell)).movieLinks)
            }
            if (field.kind == FieldKind.CHOICE || field.kind == FieldKind.MULTI_CHOICE) {
                options[field] = dropdownOptions(cell)
            }
        }
        // A holiday's Game cell often has no dropdown, so take the choices from the other days.
        if (options[RoutineField.GAME].isNullOrEmpty() && !DayEntry.isWeekend(date)) {
            options[RoutineField.GAME] = loadGames(date.year)
        }

        return LoadedDay(row, entry, options)
    }

    /**
     * [row]'s cells in one request, if [date] is still in that row and the headings still match.
     * Null when the sheet has moved on, so the row has to be looked up again.
     */
    private suspend fun knownRow(tab: Tab, date: LocalDate, row: Int): Pair<Int, JSONArray?>? {
        val reply = try {
            api.getCells(
                listOf("${tab.quoted}!A1:${tab.lastColumn}1", "${tab.quoted}!A$row:${tab.lastColumn}$row"),
                CELL_FIELDS,
            )
        } catch (e: SheetsApiException) {
            // 400: rows were deleted and the sheet no longer reaches that far.
            if (e.httpCode == 400) return null else throw e
        }
        val data = reply.optJSONArray("sheets")?.optJSONObject(0)?.optJSONArray("data")
        fun cells(part: Int): JSONArray? =
            data?.optJSONObject(part)?.optJSONArray("rowData")?.optJSONObject(0)?.optJSONArray("values")

        val headings = cells(0)
        val same = tab.layout.fields.all { field ->
            headings?.optJSONObject(tab.index(field))?.optString("formattedValue").orEmpty().trim().equals(field.header, ignoreCase = true)
        }
        val value = cells(1)?.optJSONObject(0)?.optJSONObject("effectiveValue")
        val found = dateOf(value?.opt("numberValue") ?: value?.opt("stringValue"))
        return if (same && found == date) row to cells(1) else null
    }

    private suspend fun rowCells(tab: Tab, row: Int): JSONArray? =
        api.getCells("${tab.quoted}!A$row:${tab.lastColumn}$row", CELL_FIELDS).optJSONArray("sheets")?.optJSONObject(0)
            ?.optJSONArray("data")?.optJSONObject(0)
            ?.optJSONArray("rowData")?.optJSONObject(0)
            ?.optJSONArray("values")

    /** The Game column's dropdown choices in [year]'s tab, from the first weeks' rows (every day shares one list). */
    suspend fun loadGames(year: Int): List<String> {
        val tab = Tab(year)
        val column = tab.column(RoutineField.GAME)
        val reply = api.getCells(
            range = "${tab.quoted}!${column}2:$column$GAME_ROWS",
            fields = "sheets(data(rowData(values(dataValidation))))",
        )
        val rows = reply.optJSONArray("sheets")?.optJSONObject(0)
            ?.optJSONArray("data")?.optJSONObject(0)
            ?.optJSONArray("rowData") ?: return emptyList()
        return (0 until rows.length())
            .flatMap { dropdownOptions(rows.optJSONObject(it)?.optJSONArray("values")?.optJSONObject(0)) }
            .distinct()
    }

    /**
     * Writes the given [fields] of [entry] into [date]'s row. Other cells are left alone. A day
     * that can only be viewed is refused; [today] is the day it was when you made the change.
     */
    suspend fun save(date: LocalDate, entry: DayEntry, fields: List<RoutineField>, today: LocalDate = SheetConfig.logicalDate()) {
        YearLock.check(date, today)
        val tab = Tab(date.year)
        // Look the row up again, in case rows were added or removed in the sheet since loading.
        val row = findRow(tab, date)
            ?: throw RowMissingException("The row for this date is no longer in the '$tab' tab.")

        val data = JSONArray()
        // A field the day's tab has no column for can't have changed there.
        for (field in fields.filter(tab.layout::has) - RoutineField.MOVIES) {
            data.put(
                JSONObject()
                    .put("range", "${tab.quoted}!${tab.column(field)}$row")
                    .put("values", JSONArray().put(JSONArray().put(sheetValue(entry, field))))
            )
        }
        // RAW stores exactly what we send: text never turns into a formula or a date.
        if (data.length() > 0) api.batchUpdateValues(JSONObject().put("valueInputOption", "RAW").put("data", data))
        if (RoutineField.MOVIES in fields) saveMovies(tab, row, entry.movies)
    }

    /**
     * Writes the Movies\Series cell with a link on each title. A title that's already in the cell
     * keeps the link it has there, unless you picked another page for it.
     */
    private suspend fun saveMovies(tab: Tab, row: Int, movies: List<Watched>) {
        val field = RoutineField.MOVIES
        val sheet = api.getCells("${tab.quoted}!${tab.column(field)}$row", "sheets(properties(sheetId),data(rowData(values(${MovieCell.FIELDS}))))")
            .optJSONArray("sheets")?.optJSONObject(0)
        val sheetId = sheet?.optJSONObject("properties")?.optInt("sheetId") ?: throw RowMissingException("The '$tab' tab is no longer there.")
        val cell = sheet.optJSONArray("data")?.optJSONObject(0)?.optJSONArray("rowData")?.optJSONObject(0)?.optJSONArray("values")?.optJSONObject(0)
        val links = MovieCell.read(cell).filter { it.link != null }.associate { it.key to it.link }
        val written = MovieCell.write(movies.map { it.copy(link = it.link ?: links[it.key]) })
        val range = JSONObject().put("sheetId", sheetId).put("startRowIndex", row - 1).put("endRowIndex", row)
            .put("startColumnIndex", tab.index(field)).put("endColumnIndex", tab.index(field) + 1)
        val update = JSONObject().put("range", range)
            .put("rows", JSONArray().put(JSONObject().put("values", JSONArray().put(written))))
            // Whatever isn't in the cell is cleared, so an old link can't stay on a new title.
            .put("fields", "userEnteredValue,textFormatRuns,userEnteredFormat.textFormat.link")
        api.batchUpdate(JSONObject().put("requests", JSONArray().put(JSONObject().put("updateCells", update))))
    }

    /** Everything you watched in [year], by day, with the links on the titles. One read; nothing changes. */
    suspend fun loadMovies(year: Int): Map<LocalDate, List<Watched>> {
        val tab = Tab(year)
        val field = RoutineField.MOVIES
        val data = api.getCells(
            listOf("${tab.quoted}!A:A", "${tab.quoted}!${tab.column(field)}:${tab.column(field)}"),
            "sheets(data(rowData(values(effectiveValue,${MovieCell.FIELDS}))))",
        ).optJSONArray("sheets")?.optJSONObject(0)?.optJSONArray("data")
        fun rows(part: Int): JSONArray = data?.optJSONObject(part)?.optJSONArray("rowData") ?: JSONArray()
        fun cell(rows: JSONArray, row: Int): JSONObject? = rows.optJSONObject(row)?.optJSONArray("values")?.optJSONObject(0)

        val dates = rows(0)
        val movies = rows(1)
        val heading = cell(movies, 0)?.optString("formattedValue").orEmpty().trim()
        if (!heading.equals(field.header, ignoreCase = true)) throw wrongHeading(tab, field, heading)
        return (1 until minOf(dates.length(), movies.length())).mapNotNull { row ->
            val value = cell(dates, row)?.optJSONObject("effectiveValue")
            val date = dateOf(value?.opt("numberValue") ?: value?.opt("stringValue"))?.takeIf { it.year == year }
            val watched = MovieCell.read(cell(movies, row))
            if (date == null || watched.isEmpty()) null else date to watched
        }.toMap()
    }

    /**
     * Reads every day of [year] for analytics, in one request: the date column plus the few columns
     * the charts and summaries need. Read-only; nothing in the sheet changes.
     */
    suspend fun loadYear(year: Int): List<DayRecord> {
        val tab = Tab(year)
        val fields = listOf(
            RoutineField.WAKE_UP, RoutineField.SLEEP, RoutineField.OFFICE_IN, RoutineField.OFFICE_OUT,
            RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO, RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO,
            RoutineField.CYCLING, RoutineField.BOOK, RoutineField.HOBBIES, RoutineField.LNS,
        ).filter(tab.layout::has)
        val reply = api.batchGetValues(
            listOf("${tab.quoted}!A1:${tab.lastColumn}1", "${tab.quoted}!A:A") +
                fields.map { "${tab.quoted}!${tab.column(it)}:${tab.column(it)}" },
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
            val date = dateOf(dates.opt(row))?.takeIf { it.year == year } ?: return@mapNotNull null
            fun raw(field: RoutineField): Any? = columns[field]?.opt(row)
            val hobbies = raw(RoutineField.HOBBIES)?.toString().orEmpty()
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
                // Ticked in their own columns in 2026, picked in the Hobbies column since.
                cycling = isTrueValue(raw(RoutineField.CYCLING)) || MultiChoice.contains(hobbies, Hobbies.CYCLING),
                book = isTrueValue(raw(RoutineField.BOOK)) || MultiChoice.contains(hobbies, Hobbies.READING),
                // LNS days are the ticked days of column AD ("LNS").
                lns = isTrueValue(raw(RoutineField.LNS)),
            )
        }
    }

    /**
     * The entries of [dates], for the "incomplete days" marker. Dates without a row are left out,
     * and so is a year whose tab isn't in the sheet yet (the first days of January look back into
     * December's tab). Two reads a year: the date column, then just those rows. Read-only.
     */
    suspend fun loadEntries(dates: List<LocalDate>): Map<LocalDate, DayEntry> {
        val found = mutableMapOf<LocalDate, DayEntry>()
        for ((year, days) in dates.groupBy { it.year }) {
            try {
                found += loadEntries(Tab(year), days)
            } catch (e: SheetsApiException) {
                if (!e.isMissingTab) throw e
            }
        }
        return found
    }

    private suspend fun loadEntries(tab: Tab, dates: List<LocalDate>): Map<LocalDate, DayEntry> {
        val rows = findRows(tab, dates.toSet()).toList()
        if (rows.isEmpty()) return emptyMap()
        val reply = api.batchGetValues(
            rows.map { (_, row) -> "${tab.quoted}!A$row:${tab.lastColumn}$row" },
            "majorDimension" to "ROWS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        return rows.withIndex().associate { (i, pair) ->
            pair.first to entryOf(ranges?.optJSONObject(i)?.optJSONArray("values")?.optJSONArray(0), tab.layout)
        }
    }

    /** A [DayEntry] from one row's raw values (A onwards). */
    private fun entryOf(cells: JSONArray?, layout: DayLayout): DayEntry {
        var entry = DayEntry()
        for (field in layout.fields) {
            val raw = cells?.opt(layout.columnIndex(field))?.takeIf { it != JSONObject.NULL }
            entry = when (field.kind) {
                FieldKind.TIME -> entry.withTime(field, timeOfValue(raw))
                FieldKind.CHECK -> entry.withCheck(field, isTrueValue(raw))
                FieldKind.CHOICE, FieldKind.MULTI_CHOICE, FieldKind.TEXT -> entry.withText(field, raw?.toString().orEmpty())
            }
        }
        return entry
    }

    /** What you wore each day of [year]: Shirt (W), Pant (X), T-Shirt (Y) and Shorts (Z), for the outfit queues. One read. */
    suspend fun loadOutfitHistory(year: Int): Map<LocalDate, Worn> {
        val tab = Tab(year)
        val kinds = GarmentKind.entries
        val reply = api.batchGetValues(
            listOf("${tab.quoted}!A1:${tab.lastColumn}1", "${tab.quoted}!A:A") +
                kinds.map { "${tab.quoted}!${tab.column(it.field)}:${tab.column(it.field)}" },
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(tab, ranges?.optJSONObject(0)?.optJSONArray("values"))

        fun column(index: Int): JSONArray? = ranges?.optJSONObject(index)?.optJSONArray("values")?.optJSONArray(0)
        val dates = column(1) ?: return emptyMap()
        val columns = kinds.mapIndexed { i, kind -> kind to column(2 + i) }
        return (0 until dates.length()).mapNotNull { row ->
            val date = dateOf(dates.opt(row))?.takeIf { it.year == year } ?: return@mapNotNull null
            val worn = Worn(columns.associate { (kind, cells) -> kind to cells?.opt(row)?.toString().orEmpty() })
            if (worn.isEmpty) null else date to worn
        }.toMap()
    }

    /** The dates of [year] whose ⏳ (column AD, "LNS") is ticked, for the widget's bar. One small read. */
    suspend fun loadLnsDates(year: Int): Set<LocalDate> {
        val tab = Tab(year)
        val lns = tab.column(RoutineField.LNS)
        val reply = api.batchGetValues(
            listOf("${tab.quoted}!A1:${tab.lastColumn}1", "${tab.quoted}!A:A", "${tab.quoted}!$lns:$lns"),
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
            dateOf(dates.opt(row))?.takeIf { it.year == year && isTrueValue(ticks?.opt(row)) }
        }.toSet()
    }

    /**
     * Fills in the top apps of [days] in column AE ("Top Apps"). A day that already has something
     * there keeps it, unless the new list is the same one with more apps. A date without a row is
     * skipped, and so is a day of a locked year.
     */
    suspend fun saveTopApps(days: Map<LocalDate, String>) {
        val open = days.filterKeys { YearLock.takesTopApps(it) }
        // Each year's days go to that year's tab, the older year first.
        for ((year, ofYear) in open.entries.groupBy { it.key.year }.toSortedMap()) {
            saveTopApps(Tab(year), ofYear.associate { it.key to it.value })
        }
    }

    private suspend fun saveTopApps(tab: Tab, days: Map<LocalDate, String>) {
        val column = tab.layout.topAppsColumn
        val reply = api.batchGetValues(
            listOf("${tab.quoted}!A:A", "${tab.quoted}!$column:$column"),
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        fun cells(index: Int): JSONArray? = ranges?.optJSONObject(index)?.optJSONArray("values")?.optJSONArray(0)
        val dates = cells(0) ?: return
        val filled = cells(1)
        val heading = filled?.opt(0)?.toString()?.trim().orEmpty()
        if (!heading.equals(ScreenTime.HEADER, ignoreCase = true)) {
            throw wrongHeading(tab, column, heading, ScreenTime.HEADER, "each day's most used apps", "ScreenTime.kt")
        }
        val data = JSONArray()
        for (i in 1 until dates.length()) {
            val apps = days[dateOf(dates.opt(i))] ?: continue
            val old = filled?.opt(i)?.toString()?.trim().orEmpty()
            if (old.isNotEmpty() && !apps.startsWith("$old, ")) continue
            data.put(JSONObject().put("range", "${tab.quoted}!$column${i + 1}").put("values", JSONArray().put(JSONArray().put(apps))))
        }
        if (data.length() > 0) api.batchUpdateValues(JSONObject().put("valueInputOption", "RAW").put("data", data))
    }

    /** Returns the 1-based row whose column A holds [date], after checking the tab's headings. */
    private suspend fun findRow(tab: Tab, date: LocalDate): Int? = findRows(tab, setOf(date))[date]

    /** The 1-based row of each of [dates] that the tab has, after checking its headings. */
    private suspend fun findRows(tab: Tab, dates: Set<LocalDate>): Map<LocalDate, Int> {
        val reply = api.batchGetValues(
            listOf("${tab.quoted}!A:A", "${tab.quoted}!A1:${tab.lastColumn}1"),
            "majorDimension" to "COLUMNS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(tab, ranges?.optJSONObject(1)?.optJSONArray("values"))

        val column = ranges?.optJSONObject(0)?.optJSONArray("values")?.optJSONArray(0) ?: return emptyMap()
        val all = mutableMapOf<LocalDate, Int>()
        for (i in 0 until column.length()) {
            val date = dateOf(column.opt(i)) ?: continue
            if (date !in all) all[date] = i + 1
        }
        rowsSeen.putAll(all)
        return all.filterKeys { it in dates }
    }

    private fun checkHeaders(tab: Tab, columns: JSONArray?) {
        for (field in tab.layout.fields) {
            val actual = columns?.optJSONArray(tab.index(field))?.opt(0)?.toString()?.trim().orEmpty()
            if (!actual.equals(field.header, ignoreCase = true)) {
                throw wrongHeading(tab, field, actual)
            }
        }
    }

    private fun wrongHeading(tab: Tab, field: RoutineField, actual: String) =
        wrongHeading(tab, tab.column(field), actual, field.header, field.label, "RoutineFields.kt")

    private fun wrongHeading(tab: Tab, column: String, actual: String, expected: String, label: String, file: String) =
        SheetLayoutException(
            "Column $column in the '$tab' tab is headed \"$actual\", but the app " +
                "expects \"$expected\" ($label). Nothing was read or changed. " +
                "Update $file to match the sheet."
        )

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


    private companion object {
        const val MINUTES_PER_DAY = 1440.0

        /** What the app reads about a day's cells. */
        const val CELL_FIELDS = "sheets(data(rowData(values(effectiveValue,dataValidation,${MovieCell.FIELDS}))))"

        /** The row each date was last found in. Only a hint for reading: it's checked every time. */
        val rowsSeen = ConcurrentHashMap<LocalDate, Int>()

        /** How far down the Game column to look for its dropdown. */
        const val GAME_ROWS = 40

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

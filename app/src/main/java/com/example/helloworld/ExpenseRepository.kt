package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.roundToInt
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Reads, adds and edits rows of one year's expenses tab ("DE 2026", "DE 2027" …).
 *
 * Columns B–K are the app's: Date, Time, Mode, Income, Expense, Catagorey, Fam., Remarks,
 * Associates, Associated ₹. Column A (the month written down the side) and L (Balance)
 * are never touched.
 */
class ExpenseRepository(private val api: SheetsApi, year: Int = SheetConfig.thisYear) {

    private val tab = ExpenseConfig.tabName(year)
    private val quotedTab = "'" + tab.replace("'", "''") + "'"

    suspend fun load(): ExpenseData {
        val reply = api.batchGetValues(
            listOf("$quotedTab!A1:L1", "$quotedTab!B2:K"),
            *READ_OPTIONS,
        )
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(ranges?.optJSONObject(0)?.optJSONArray("values")?.optJSONArray(0))

        val rows = ranges?.optJSONObject(1)?.optJSONArray("values")
        val transactions = mutableListOf<Transaction>()
        val unreadable = mutableListOf<Int>()
        for (i in 0 until (rows?.length() ?: 0)) {
            val cells = rows?.optJSONArray(i)
            val entry = parseRow(i + 2, cells)
            if (entry != null) transactions += entry else if (isUsed(cells)) unreadable += i + 2
        }

        val (modes, categories) = dropdownLists()
        return ExpenseData(
            transactions = transactions,
            modes = modes.ifEmpty { transactions.map { it.mode }.filter { it.isNotBlank() }.distinct() },
            categories = categories.ifEmpty { transactions.map { it.category }.filter { it.isNotBlank() }.distinct() },
            unreadable = unreadable,
        )
    }

    /** Adds [t] in the first empty row after your last entry. Returns that row number. */
    suspend fun add(t: Transaction, modes: List<String>, categories: List<String>): Int {
        YearLock.check(t.date)
        // Look at the rows now (not when the list was loaded) so nothing gets overwritten. A row is
        // taken when anything is typed in B–K, also without a date the app can read.
        val reply = api.batchGetValues(listOf("$quotedTab!A1:L1", "$quotedTab!B:K"), *READ_OPTIONS)
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(ranges?.optJSONObject(0)?.optJSONArray("values")?.optJSONArray(0))

        val rows = ranges?.optJSONObject(1)?.optJSONArray("values")
        var lastUsedRow = 1 // the heading
        for (i in 1 until (rows?.length() ?: 0)) {
            if (isUsed(rows?.optJSONArray(i))) lastUsedRow = i + 1
        }
        val row = lastUsedRow + 1
        write(row, t)
        // Rows you haven't prepared yet lack the date format, dropdowns and tick box. Best effort:
        // the entry is already saved even if this part fails.
        runCatching { prepareRow(row, modes, categories) }
        return row
    }

    /** Changes [original]'s row into [edited], after checking nobody changed it meanwhile. Cells that stay the same aren't written. */
    suspend fun update(original: Transaction, edited: Transaction) {
        YearLock.check(original.date)
        YearLock.check(edited.date)
        val row = original.row
        val reply = api.batchGetValues(listOf("$quotedTab!A1:L1", "$quotedTab!B$row:K$row"), *READ_OPTIONS)
        val ranges = reply.optJSONArray("valueRanges")
        checkHeaders(ranges?.optJSONObject(0)?.optJSONArray("values")?.optJSONArray(0))

        val current = parseRow(row, ranges?.optJSONObject(1)?.optJSONArray("values")?.optJSONArray(0))
        if (current != original) {
            throw EntryChangedException(
                "This entry was changed in the sheet after the app loaded it, so it wasn't " +
                    "overwritten. Tap refresh and edit it again."
            )
        }
        write(row, edited, before = original)
    }

    /** [t]'s cells B–K, by column, as they go to the sheet. */
    private fun cells(t: Transaction): Map<Char, Any> = linkedMapOf(
        'B' to ChronoUnit.DAYS.between(SHEETS_DAY_ZERO, t.date),                       // Date
        'C' to (t.time?.let { (it.hour * 60 + it.minute) / MINUTES_PER_DAY } ?: ""),  // Time
        'D' to t.mode,                                                                 // Mode
        'E' to (if (t.isIncome) t.amount else ""),                                     // Income
        'F' to (if (t.isIncome) "" else t.amount),                                     // Expense
        'G' to t.category,                                                             // Catagorey
        'H' to t.family,                                                               // Fam.
        'I' to t.remarks,                                                              // Remarks
        'J' to t.associate,                                                            // Associates
        'K' to (t.associatedAmount ?: ""),                                             // Associated ₹
    )

    /**
     * Writes [t] into [row]: the whole of B–K for a new entry, otherwise only the cells that differ
     * from [before]. What the app merely read stays as it is in the sheet: a formula, or a time
     * typed as text that the app couldn't read.
     */
    private suspend fun write(row: Int, t: Transaction, before: Transaction? = null) {
        val all = cells(t)
        val data = JSONArray()
        if (before == null) {
            data.put(JSONObject().put("range", "$quotedTab!B$row:K$row").put("values", JSONArray().put(JSONArray(all.values))))
        } else {
            val old = cells(before)
            all.filter { (column, value) -> old[column] != value }.forEach { (column, value) ->
                data.put(JSONObject().put("range", "$quotedTab!$column$row").put("values", JSONArray().put(JSONArray().put(value))))
            }
        }
        if (data.length() == 0) return
        // RAW stores exactly what we send: remarks never turn into formulas or dates.
        api.batchUpdateValues(JSONObject().put("valueInputOption", "RAW").put("data", data))
    }

    /** Gives a new row the same date/time/₹ formats, dropdowns and tick box as your prepared rows. */
    private suspend fun prepareRow(row: Int, modes: List<String>, categories: List<String>) {
        val reply = api.getCells(
            range = "$quotedTab!B$row:K$row",
            fields = "sheets(properties(sheetId),data(rowData(values(userEnteredFormat(numberFormat),dataValidation))))",
        )
        val sheet = reply.optJSONArray("sheets")?.optJSONObject(0) ?: return
        val sheetId = sheet.optJSONObject("properties")?.optInt("sheetId", 0) ?: 0
        val cells = sheet.optJSONArray("data")?.optJSONObject(0)
            ?.optJSONArray("rowData")?.optJSONObject(0)?.optJSONArray("values")
        fun cell(column: Char): JSONObject? = cells?.optJSONObject(column - 'B')
        fun hasFormat(column: Char) = cell(column)?.optJSONObject("userEnteredFormat")?.has("numberFormat") == true
        fun hasDropdown(column: Char) = cell(column)?.has("dataValidation") == true

        val requests = JSONArray()
        fun format(column: Char, type: String, pattern: String) {
            if (hasFormat(column)) return
            requests.put(
                JSONObject().put(
                    "repeatCell",
                    JSONObject()
                        .put("range", gridRange(sheetId, row, column))
                        .put("cell", JSONObject().put("userEnteredFormat", JSONObject().put("numberFormat", JSONObject().put("type", type).put("pattern", pattern))))
                        .put("fields", "userEnteredFormat.numberFormat"),
                ),
            )
        }
        fun validation(column: Char, condition: JSONObject) {
            if (hasDropdown(column)) return
            requests.put(
                JSONObject().put(
                    "setDataValidation",
                    JSONObject()
                        .put("range", gridRange(sheetId, row, column))
                        .put("rule", JSONObject().put("condition", condition).put("showCustomUi", true).put("strict", false)),
                ),
            )
        }
        fun list(values: List<String>) = JSONObject().put("type", "ONE_OF_LIST").put(
            "values",
            JSONArray().apply { values.forEach { put(JSONObject().put("userEnteredValue", it)) } },
        )

        format('B', "DATE", "dd/mm/yyyy")
        format('C', "TIME", "hh:mm am/pm")
        format('E', "CURRENCY", "[$₹]#,##0.00")
        format('F', "CURRENCY", "[$₹]#,##0.00")
        format('K', "CURRENCY", "[$₹]#,##0.00")
        if (modes.isNotEmpty()) validation('D', list(modes))
        if (categories.isNotEmpty()) validation('G', list(categories))
        validation('H', JSONObject().put("type", "BOOLEAN"))

        if (requests.length() > 0) api.batchUpdate(JSONObject().put("requests", requests))
    }

    private fun gridRange(sheetId: Int, row: Int, column: Char): JSONObject = JSONObject()
        .put("sheetId", sheetId)
        .put("startRowIndex", row - 1)
        .put("endRowIndex", row)
        .put("startColumnIndex", column - 'A')
        .put("endColumnIndex", column - 'A' + 1)

    /** The Mode (D) and Catagorey (G) dropdown lists, read from row 2. */
    private suspend fun dropdownLists(): Pair<List<String>, List<String>> {
        val reply = api.getCells("$quotedTab!D2:G2", "sheets(data(rowData(values(dataValidation))))")
        val cells = reply.optJSONArray("sheets")?.optJSONObject(0)
            ?.optJSONArray("data")?.optJSONObject(0)
            ?.optJSONArray("rowData")?.optJSONObject(0)?.optJSONArray("values")
        fun options(index: Int): List<String> {
            val condition = cells?.optJSONObject(index)?.optJSONObject("dataValidation")?.optJSONObject("condition")
            if (condition?.optString("type") != "ONE_OF_LIST") return emptyList()
            val values = condition.optJSONArray("values") ?: return emptyList()
            return (0 until values.length()).mapNotNull { i ->
                values.optJSONObject(i)?.optString("userEnteredValue")?.takeIf { it.isNotBlank() }
            }
        }
        return options(0) to options(3) // D, G
    }

    private fun checkHeaders(header: JSONArray?) {
        for ((column, expected) in HEADERS) {
            val actual = header?.opt(column - 'A')?.toString()?.trim().orEmpty()
            if (!actual.equals(expected, ignoreCase = true)) {
                throw SheetLayoutException(
                    "Column $column in the '$tab' tab is headed \"$actual\", but the app expects " +
                        "\"$expected\". Nothing was read or changed."
                )
            }
        }
    }

    /** Whether anything is typed in a row's cells. An unticked box isn't: rows made ready ahead have those. */
    private fun isUsed(cells: JSONArray?): Boolean =
        cells != null && (0 until cells.length()).any { i ->
            when (val cell = cells.opt(i)) {
                null, JSONObject.NULL, false -> false
                is String -> cell.isNotBlank()
                else -> true
            }
        }

    /** A date cell: Sheets' day number, or a date typed as text such as "31/12/2026". */
    private fun dateOf(raw: Any?): LocalDate? = when (raw) {
        is Number -> SHEETS_DAY_ZERO.plusDays(floor(raw.toDouble()).toLong())
        is String -> raw.trim().takeIf { it.isNotEmpty() }?.let { text ->
            TEXT_DATES.firstNotNullOfOrNull { runCatching { LocalDate.parse(text, it) }.getOrNull() }
        }
        else -> null
    }

    /** Cells B..K of one row → a [Transaction], or null for a row without a date the app can read. */
    private fun parseRow(row: Int, cells: JSONArray?): Transaction? {
        if (cells == null) return null
        val date = dateOf(cells.opt(0)) ?: return null
        val income = number(cells.opt(3))
        val expense = number(cells.opt(4))
        val isIncome = expense == null && income != null
        return Transaction(
            row = row,
            date = date,
            time = (cells.opt(1) as? Number)?.let { raw ->
                val minutes = ((raw.toDouble() - floor(raw.toDouble())) * MINUTES_PER_DAY).roundToInt() % 1440
                LocalTime.of(minutes / 60, minutes % 60)
            },
            mode = text(cells.opt(2)),
            isIncome = isIncome,
            amount = (if (isIncome) income else expense) ?: 0.0,
            category = text(cells.opt(5)),
            family = cells.opt(6) == true,
            remarks = text(cells.opt(7)),
            associate = text(cells.opt(8)),
            associatedAmount = number(cells.opt(9)),
        )
    }

    private fun number(raw: Any?): Double? = when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.replace("₹", "").replace(",", "").trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        else -> null
    }

    private fun text(raw: Any?): String = when (raw) {
        null -> ""
        is Number -> if (raw.toDouble() % 1.0 == 0.0) raw.toLong().toString() else raw.toString()
        else -> raw.toString()
    }

    private companion object {
        val READ_OPTIONS = arrayOf(
            "majorDimension" to "ROWS",
            "valueRenderOption" to "UNFORMATTED_VALUE",
            "dateTimeRenderOption" to "SERIAL_NUMBER",
        )
        const val MINUTES_PER_DAY = 1440.0
        val SHEETS_DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)

        /** Only for dates typed as plain text. Day first, like the sheet's own dd/mm/yyyy. */
        val TEXT_DATES = listOf("d/M/uuuu", "d-M-uuuu", "d.M.uuuu", "d/M/uu", "d-M-uu", "uuuu-M-d", "d MMM uuuu", "d-MMM-uuuu").map { pattern ->
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
        }
        val HEADERS = linkedMapOf(
            'B' to "Date", 'C' to "Time", 'D' to "Mode", 'E' to "Income", 'F' to "Expense",
            'G' to "Catagorey", 'H' to "Fam.", 'I' to "Remarks", 'J' to "Associates", 'K' to "Associated ₹",
        )
    }
}

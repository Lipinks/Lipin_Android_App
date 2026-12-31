package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject

/** A dropdown list the app won't change by itself, with what to do instead. */
class ClothesListException(message: String) : Exception(message)

/**
 * The dropdown lists in the Shirt, Pant, T-Shirt and Shorts columns of the Daily Routines tab.
 * Every choice in them has its own colour, so a list is read whole (colours included) and written
 * back with only the new name added.
 */
class ClothesList(private val api: SheetsApi, private val year: Int = SheetConfig.thisYear) {

    /**
     * Adds [names] to [kind]'s dropdown on every day that has one. Names already there are left
     * alone, and so are the cells' values.
     */
    suspend fun add(kind: GarmentKind, names: List<String>) {
        // The lists sit on every day of the year, so a locked year's are left as they are.
        YearLock.checkYear(year)
        val tab = "'${SheetConfig.tabName(year)}'"
        val layout = DayLayout.of(year)
        val column = layout.column(kind.field)
        val sheet = api.getCells(
            "$tab!$column:$column",
            "sheets(properties(sheetId),data(rowData(values(formattedValue,dataValidation(condition(type,values(userEnteredValue)))))))",
        ).optJSONArray("sheets")?.optJSONObject(0)
        val sheetId = sheet?.optJSONObject("properties")?.optInt("sheetId", 0) ?: 0
        val rows = sheet?.optJSONArray("data")?.optJSONObject(0)?.optJSONArray("rowData") ?: JSONArray()
        val cells = (0 until rows.length()).map { rows.optJSONObject(it)?.optJSONArray("values")?.optJSONObject(0) }

        val heading = cells.firstOrNull()?.optString("formattedValue").orEmpty().trim()
        if (!heading.equals(kind.field.header, ignoreCase = true)) {
            throw ClothesListException("Column $column of ${SheetConfig.tabName(year)} is headed \"$heading\", not \"${kind.field.header}\", so its list was left alone.")
        }
        val lists = cells.map(::choices)
        if (lists.all { it == null }) throw ClothesListException("The ${kind.label} column has no dropdown list to add to.")

        // Days with the same list are changed together; normally that's all of them.
        val requests = JSONArray()
        lists.withIndex()
            .filter { (_, list) -> list != null && missing(names, list).isNotEmpty() }
            .groupBy({ it.value.orEmpty() }, { it.index })
            .forEach { (list, indexes) ->
                val rule = withNames(rule("$tab!$column${indexes.last() + 1}"), missing(names, list), kind)
                runs(indexes).forEach { run ->
                    requests.put(
                        JSONObject().put(
                            "setDataValidation",
                            JSONObject()
                                .put(
                                    "range",
                                    JSONObject()
                                        .put("sheetId", sheetId)
                                        .put("startRowIndex", run.first)
                                        .put("endRowIndex", run.last + 1)
                                        .put("startColumnIndex", layout.columnIndex(kind.field))
                                        .put("endColumnIndex", layout.columnIndex(kind.field) + 1),
                                )
                                .put("rule", rule)
                                .put("filteredRowsIncluded", true),
                        ),
                    )
                }
            }
        // One call, so either every day gets the name or none does.
        if (requests.length() > 0) api.batchUpdate(JSONObject().put("requests", requests))
    }

    /** One cell's whole dropdown rule. */
    private suspend fun rule(cell: String): JSONObject? =
        api.getCells(cell, "sheets(data(rowData(values(dataValidation))))")
            .optJSONArray("sheets")?.optJSONObject(0)
            ?.optJSONArray("data")?.optJSONObject(0)
            ?.optJSONArray("rowData")?.optJSONObject(0)
            ?.optJSONArray("values")?.optJSONObject(0)
            ?.optJSONObject("dataValidation")

    companion object {
        /** A dropdown's choices, or null for a cell without a typed-in list. */
        private fun choices(cell: JSONObject?): List<String>? {
            val condition = cell?.optJSONObject("dataValidation")?.optJSONObject("condition") ?: return null
            if (condition.optString("type") != "ONE_OF_LIST") return null
            val values = condition.optJSONArray("values") ?: return null
            return (0 until values.length()).map { values.optJSONObject(it)?.optString("userEnteredValue").orEmpty() }
        }

        private fun missing(names: List<String>, list: List<String>): List<String> =
            names.filter { name -> list.none { it.trim().equals(name.trim(), ignoreCase = true) } }

        /** [rows] as stretches of neighbouring rows: 1, 2, 3, 7, 8 → 1..3, 7..8. */
        internal fun runs(rows: List<Int>): List<IntRange> {
            val runs = mutableListOf<IntRange>()
            rows.sorted().forEach { row ->
                val last = runs.lastOrNull()
                if (last != null && row == last.last + 1) runs[runs.lastIndex] = last.first..row else runs += row..row
            }
            return runs
        }

        /**
         * [rule] with [names] at the end of its choices and everything else as it was. Refused when
         * Google didn't send the choices' colours, because writing the list back would wipe them.
         */
        internal fun withNames(rule: JSONObject?, names: List<String>, kind: GarmentKind): JSONObject {
            val copy = rule?.let { JSONObject(it.toString()) }
            val values = copy?.optJSONObject("condition")?.optJSONArray("values")
            val hasColours = values != null && (0 until values.length()).any { values.optJSONObject(it)?.has("dropdownStyle") == true }
            if (copy == null || values == null || !hasColours || copy.optString("customUiMode") != "CHIP") {
                throw ClothesListException(
                    "Google didn't send the ${kind.label} list's colours, so the app left the list alone to keep them. " +
                        "Add the name in the sheet: Data > Data validation.",
                )
            }
            names.forEach { values.put(JSONObject().put("userEnteredValue", it.trim())) }
            return copy
        }
    }
}

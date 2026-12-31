package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject

/** The Google Sheets API answered with an error, for example 404 when the sheet ID is wrong. */
class SheetsApiException(val httpCode: Int, message: String) : Exception(message) {
    /** Google couldn't find the tab a range names: a new year's tab that isn't in the sheet yet, for one. */
    val isMissingTab: Boolean get() = httpCode == 400 && "Unable to parse range" in message.orEmpty()
}

/** A thin wrapper around the Google Sheets REST API (v4) for one spreadsheet. */
class SheetsApi(
    accessToken: String,
    spreadsheetId: String = SheetConfig.SPREADSHEET_ID,
    /** Sends one request (method, address, query, body). Tests answer it themselves. */
    private val send: suspend (String, String, List<Pair<String, String>>, JSONObject?) -> JSONObject =
        { method, url, query, body -> googleRequest(method, url, accessToken, query, body, ::SheetsApiException) },
) {

    private val base = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId"

    /** Reads plain values from several ranges in one call. */
    suspend fun batchGetValues(ranges: List<String>, vararg options: Pair<String, String>): JSONObject =
        request("GET", "$base/values:batchGet", ranges.map { "ranges" to it } + options)

    /** Reads cell details (values, formatting results, dropdown lists) for one range. */
    suspend fun getCells(range: String, fields: String): JSONObject = getCells(listOf(range), fields)

    /** The same for several ranges in one call; each comes back as its own part of "data". */
    suspend fun getCells(ranges: List<String>, fields: String): JSONObject =
        request("GET", base, ranges.map { "ranges" to it } + ("fields" to fields))

    /** Writes several cells in one call. */
    suspend fun batchUpdateValues(body: JSONObject): JSONObject =
        request("POST", "$base/values:batchUpdate", emptyList(), body)

    /** Empties the values of several ranges in one call, leaving formatting alone. */
    suspend fun batchClearValues(ranges: List<String>): JSONObject =
        request("POST", "$base/values:batchClear", emptyList(), JSONObject().put("ranges", JSONArray(ranges)))

    /** Changes formatting or dropdowns (not values), for example a new row's date format. */
    suspend fun batchUpdate(body: JSONObject): JSONObject =
        request("POST", "$base:batchUpdate", emptyList(), body)

    private suspend fun request(
        method: String,
        url: String,
        query: List<Pair<String, String>>,
        body: JSONObject? = null,
    ): JSONObject = send(method, url, query, body)
}

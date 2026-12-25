package com.example.helloworld

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sends one request to a Google REST API (Sheets, Calendar) and returns the JSON reply, or an
 * empty object for replies without a body (like a delete). Errors become [error]'s exception,
 * carrying the HTTP code and Google's own message.
 */
internal suspend fun googleRequest(
    method: String,
    url: String,
    accessToken: String,
    query: List<Pair<String, String>> = emptyList(),
    body: JSONObject? = null,
    error: (Int, String) -> Exception,
): JSONObject = withContext(Dispatchers.IO) {
    val fullUrl = if (query.isEmpty()) url else {
        url + "?" + query.joinToString("&") { (key, value) -> "${Uri.encode(key)}=${Uri.encode(value)}" }
    }
    val connection = URL(fullUrl).openConnection() as HttpURLConnection
    var finished = false
    try {
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer $accessToken")
        // Google only compresses its replies (often ten times smaller) for a user agent that says gzip.
        connection.setRequestProperty("User-Agent", "Android (gzip)")
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }

        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        finished = true
        if (code !in 200..299) throw error(code, googleErrorMessage(text, code))
        if (text.isBlank()) JSONObject() else JSONObject(text)
    } finally {
        // A reply read to its end leaves the connection open for the next request, which then
        // skips connecting and the TLS handshake.
        if (!finished) connection.disconnect()
    }
}

private fun googleErrorMessage(body: String, code: Int): String {
    val message = runCatching { JSONObject(body).getJSONObject("error").getString("message") }
        .getOrDefault(body.take(200))
    return message.ifBlank { "HTTP $code" }
}

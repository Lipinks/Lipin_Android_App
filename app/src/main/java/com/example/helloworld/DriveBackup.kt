package com.example.helloworld

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A Google Drive API error, with its HTTP code. */
class DriveApiException(val httpCode: Int, message: String) : Exception(message)

/**
 * The few Google Drive calls the wardrobe backup needs. With the drive.file permission the app
 * only ever sees files it created itself, never the rest of your Drive.
 */
class DriveApi(private val token: String) {

    /** The folder named [name] that this app made, or null. */
    suspend fun findFolder(name: String): String? =
        find("name = '${escape(name)}' and mimeType = '$FOLDER_TYPE' and trashed = false")

    suspend fun createFolder(name: String): String =
        googleRequest("POST", FILES, token, listOf("fields" to "id"), JSONObject().put("name", name).put("mimeType", FOLDER_TYPE), ::DriveApiException)
            .getString("id")

    /** The file named [name] in [folder], or null. */
    suspend fun findFile(name: String, folder: String): String? =
        find("name = '${escape(name)}' and '${escape(folder)}' in parents and trashed = false")

    /** Uploads a new file into [folder] and returns its id. */
    suspend fun upload(name: String, mimeType: String, bytes: ByteArray, folder: String): String {
        val boundary = "lipin-${System.nanoTime()}"
        val metadata = JSONObject().put("name", name).put("parents", JSONArray().put(folder))
        val body = buildList<ByteArray> {
            add("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n".toByteArray())
            add("--$boundary\r\nContent-Type: $mimeType\r\n\r\n".toByteArray())
            add(bytes)
            add("\r\n--$boundary--\r\n".toByteArray())
        }.reduce { a, b -> a + b }
        val reply = send("POST", "$UPLOAD?uploadType=multipart&fields=id", "multipart/related; boundary=$boundary", body)
        return JSONObject(String(reply)).getString("id")
    }

    /** Replaces a file's contents. */
    suspend fun replace(id: String, mimeType: String, bytes: ByteArray) {
        send("PATCH", "$UPLOAD/$id?uploadType=media", mimeType, bytes)
    }

    suspend fun download(id: String): ByteArray = send("GET", "$FILES/$id?alt=media", null, null)

    /** Deletes a file. One that's already gone counts as deleted. */
    suspend fun delete(id: String) {
        try {
            googleRequest("DELETE", "$FILES/$id", token, error = ::DriveApiException)
        } catch (e: DriveApiException) {
            if (e.httpCode != 404) throw e
        }
    }

    private suspend fun find(query: String): String? =
        googleRequest("GET", FILES, token, listOf("q" to query, "spaces" to "drive", "fields" to "files(id)"), error = ::DriveApiException)
            .optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }

    /** A request with a raw body and a raw reply, for uploads and downloads. */
    private suspend fun send(method: String, url: String, contentType: String?, body: ByteArray?): ByteArray =
        withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                // HttpURLConnection has no PATCH; Google accepts it as an override header.
                if (method == "PATCH") {
                    connection.requestMethod = "POST"
                    connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
                } else {
                    connection.requestMethod = method
                }
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", contentType)
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val text = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val message = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault(text.take(200))
                    throw DriveApiException(code, message.ifBlank { "HTTP $code" })
                }
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("'", "\\'")

    private companion object {
        const val FILES = "https://www.googleapis.com/drive/v3/files"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
        const val FOLDER_TYPE = "application/vnd.google-apps.folder"
    }
}

/**
 * Backs up the outfit photos and list to a "Lipin Wardrobe" folder in your Google Drive, and
 * brings them back on a new phone.
 */
class WardrobeBackup(private val drive: DriveApi, private val store: OutfitStore) {

    /**
     * Deletes [pendingDeletes] on Drive, uploads photos that aren't there yet, and saves the
     * outfit list as outfits.json. [onUploaded] gets the list after each photo, so a backup
     * that stops halfway doesn't upload the same photos again.
     */
    suspend fun backUp(
        outfits: List<Outfit>,
        pendingDeletes: List<String>,
        onUploaded: suspend (List<Outfit>) -> Unit,
    ): List<Outfit> {
        val folder = drive.findFolder(FOLDER) ?: drive.createFolder(FOLDER)
        pendingDeletes.forEach { drive.delete(it) }
        var current = outfits
        for (outfit in outfits) {
            if (outfit.driveId != null) continue
            val id = drive.upload(outfit.photo, PHOTO_TYPE, store.readPhoto(outfit.photo), folder)
            current = current.map { if (it.id == outfit.id) it.copy(driveId = id) else it }
            onUploaded(current)
        }
        val list = WardrobeJson.encode(current).toByteArray()
        val listId = drive.findFile(LIST, folder)
        if (listId == null) drive.upload(LIST, "application/json", list, folder) else drive.replace(listId, "application/json", list)
        return current
    }

    /** The outfits saved on Drive, with their photos downloaded, or null if there's no backup. */
    suspend fun restore(): List<Outfit>? {
        val folder = drive.findFolder(FOLDER) ?: return null
        val listId = drive.findFile(LIST, folder) ?: return null
        val outfits = WardrobeJson.decode(String(drive.download(listId))).outfits
        return outfits.filter { outfit ->
            val id = outfit.driveId ?: return@filter false
            store.writePhoto(outfit.photo, drive.download(id))
            true
        }
    }

    companion object {
        const val FOLDER = "Lipin Wardrobe"
        private const val LIST = "outfits.json"
        private const val PHOTO_TYPE = "image/webp"
    }
}

/** What to tell you when the Drive backup fails. */
fun driveProblem(e: Exception): String {
    val message = e.message.orEmpty()
    return when {
        e is DriveApiException && e.httpCode == 403 && ("has not been used" in message || "is disabled" in message) ->
            "Turn on the Google Drive API in Google Cloud (APIs & Services → Library → Google Drive API → Enable)."
        e is DriveApiException && e.httpCode == 401 -> "Google's Drive sign-in expired. Try again."
        e is DriveApiException && e.httpCode == 403 -> "The app isn't allowed to use Google Drive. Try again and allow Drive access. ($message)"
        e is DriveApiException -> "Google Drive error ${e.httpCode}: $message"
        e is IOException -> "No internet connection."
        else -> message.ifBlank { e.javaClass.simpleName }
    }
}

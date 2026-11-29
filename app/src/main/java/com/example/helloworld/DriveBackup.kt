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

/** The few Google Drive calls the clothes backup needs. Nothing is ever deleted for good: it goes to the bin. */
class DriveApi(private val token: String) {

    /**
     * Your folder named [name]: the one at the top of My Drive if there is one, otherwise the
     * most recently changed one you own. Null if there's none.
     */
    suspend fun findFolder(name: String): String? {
        val folder = "name = '${escape(name)}' and mimeType = '$FOLDER_TYPE' and trashed = false"
        return find("$folder and 'root' in parents")
            ?: find("$folder and 'me' in owners", orderBy = "modifiedTime desc")
    }

    /** Makes a folder at the top of My Drive. */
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

    suspend fun rename(id: String, name: String) = patch(id, JSONObject().put("name", name))

    /** Moves a file to Drive's bin, where you can still get it back. One that's gone counts as done. */
    suspend fun trash(id: String) = ignoreMissing { patch(id, JSONObject().put("trashed", true)) }

    /** Moves a file from one folder to another. One that's gone counts as done. */
    suspend fun move(id: String, from: String, to: String) = ignoreMissing {
        patch(id, JSONObject(), "&addParents=${escapeUrl(to)}&removeParents=${escapeUrl(from)}")
    }

    private suspend fun patch(id: String, changes: JSONObject, extra: String = "") {
        send("PATCH", "$FILES/$id?fields=id$extra", "application/json; charset=UTF-8", changes.toString().toByteArray())
    }

    private suspend fun ignoreMissing(action: suspend () -> Unit) {
        try {
            action()
        } catch (e: DriveApiException) {
            if (e.httpCode != 404) throw e
        }
    }

    private suspend fun find(query: String, orderBy: String? = null): String? =
        googleRequest(
            "GET", FILES, token,
            listOfNotNull("q" to query, "spaces" to "drive", "fields" to "files(id)", orderBy?.let { "orderBy" to it }),
            error = ::DriveApiException,
        ).optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }

    /** A request with a raw body and a raw reply, for uploads, downloads and changes. */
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

    private fun escapeUrl(text: String) = android.net.Uri.encode(text)

    private companion object {
        const val FILES = "https://www.googleapis.com/drive/v3/files"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
        const val FOLDER_TYPE = "application/vnd.google-apps.folder"
    }
}

/**
 * Backs up the shirt and pant photos and their list to your "Outfits" folder in Google Drive,
 * and brings them back on a new phone. Photos are named like "Shirt - Blue check.webp".
 */
class WardrobeBackup(private val drive: DriveApi, private val store: OutfitStore) {

    /**
     * Bins [pendingDeletes], uploads photos that aren't on Drive yet, renames ones whose name
     * changed, and saves the list. [onProgress] gets the list after each photo, so a
     * backup that stops halfway doesn't upload the same photos again.
     */
    suspend fun backUp(
        garments: List<Garment>,
        pendingDeletes: List<String>,
        onProgress: suspend (List<Garment>) -> Unit,
    ): List<Garment> {
        val folder = drive.findFolder(FOLDER) ?: drive.createFolder(FOLDER)
        moveFromOldFolder(garments, folder)
        pendingDeletes.forEach { drive.trash(it) }
        var current = garments
        for (garment in garments) {
            val name = driveName(garment)
            suspend fun uploadIt() = garment.copy(driveId = drive.upload(name, PHOTO_TYPE, store.readPhoto(garment.photo), folder), driveName = name)
            val updated = when {
                garment.driveId == null -> uploadIt()
                garment.driveName != name -> try {
                    drive.rename(garment.driveId, name)
                    garment.copy(driveName = name)
                } catch (e: DriveApiException) {
                    // Deleted from Drive by hand: upload it again.
                    if (e.httpCode == 404) uploadIt() else throw e
                }
                else -> continue
            }
            current = current.map { if (it.id == garment.id) updated else it }
            onProgress(current)
        }
        val list = WardrobeJson.encode(current).toByteArray()
        val listId = drive.findFile(LIST, folder)
        if (listId == null) drive.upload(LIST, "application/json", list, folder) else drive.replace(listId, "application/json", list)
        return current
    }

    /** The garments saved on Drive, with their photos downloaded, or null if there's no backup. */
    suspend fun restore(): List<Garment>? {
        val listId = drive.findFolder(FOLDER)?.let { drive.findFile(LIST, it) }
            ?: drive.findFolder(OLD_FOLDER)?.let { drive.findFile(OLD_LIST, it) }
            ?: return null
        val garments = WardrobeJson.decode(String(drive.download(listId))).garments
        return garments.filter { garment ->
            val id = garment.driveId ?: return@filter false
            store.writePhoto(garment.photo, drive.download(id))
            true
        }
    }

    /** The first version backed up to its own "Lipin Wardrobe" folder: move those photos over, then bin it. */
    private suspend fun moveFromOldFolder(garments: List<Garment>, folder: String) {
        val old = drive.findFolder(OLD_FOLDER) ?: return
        garments.mapNotNull { it.driveId }.forEach { drive.move(it, from = old, to = folder) }
        drive.trash(old)
    }

    companion object {
        const val FOLDER = "Outfits"
        private const val LIST = "Lipin outfits.json"
        private const val OLD_FOLDER = "Lipin Wardrobe"
        private const val OLD_LIST = "outfits.json"
        private const val PHOTO_TYPE = "image/webp"

        /** "Shirt - Blue check.webp", or "Photo 1a2b3c4d.webp" until it's sorted. */
        fun driveName(garment: Garment): String {
            val kind = garment.kind
            val name = if (garment.isLinked && kind != null) "${kind.label} - ${garment.name.trim()}" else "Photo ${garment.id.take(8)}"
            return name.replace('/', '-') + ".webp"
        }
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

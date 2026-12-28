package com.example.helloworld

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Posters and what TMDB said about each title, kept on this phone so the Movies page works
 * offline. The sheet stays the only list of what you watched; everything here can be fetched again.
 */
class MovieStore(context: Context) {
    private val folder = File(context.filesDir, "movies")
    private val posters = File(folder, "posters")
    /** Search results' small pictures, which Android may clear. */
    private val thumbs = File(context.cacheDir, "posters")
    private val list = File(folder, "titles.json")
    private val oneAtATime = Mutex()

    fun file(path: String, size: String): File = File(if (size == Tmdb.POSTER) posters else thumbs, path.trimStart('/').replace('/', '_'))

    suspend fun load(): Map<String, MovieInfo> = withContext(Dispatchers.IO) {
        try {
            if (list.exists()) MovieJson.decode(list.readText(), LocalDate.now()) else emptyMap()
        } catch (e: Exception) {
            emptyMap() // unreadable: it's all looked up again
        }
    }

    suspend fun save(titles: Map<String, MovieInfo>) = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            val temp = File(folder, "titles.json.tmp")
            temp.writeText(MovieJson.encode(titles))
            if (!temp.renameTo(list)) {
                list.delete()
                temp.renameTo(list)
            }
            Unit
        }
    }

    suspend fun writePicture(file: File, bytes: ByteArray) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        // Under another name first, so a half-written picture is never shown.
        val temp = File(file.path + ".tmp")
        temp.writeBytes(bytes)
        temp.renameTo(file)
        Unit
    }
}

object MovieJson {
    /** TMDB asks apps not to keep its details longer than 6 months. */
    private const val KEEP_DAYS = 150L

    fun encode(titles: Map<String, MovieInfo>): String {
        val all = JSONObject()
        for ((key, info) in titles) {
            val seasons = JSONArray(info.seasons.map { JSONObject().put("n", it.number).put("episodes", it.episodes).putOpt("poster", it.poster) })
            all.put(
                key,
                JSONObject().put("id", info.id).put("show", info.isShow).put("name", info.name).putOpt("year", info.year)
                    .putOpt("poster", info.poster).putOpt("imdb", info.imdbId).put("seasons", seasons).put("day", info.day),
            )
        }
        return all.toString()
    }

    /** What was kept, without anything too old, except the posters you picked yourself. */
    fun decode(text: String, today: LocalDate): Map<String, MovieInfo> {
        val all = JSONObject(text)
        return all.keys().asSequence().associateWith { info(all.getJSONObject(it)) }
            .filter { (key, info) -> key.startsWith(PICKED) || info.day + KEEP_DAYS >= today.toEpochDay() }
    }

    private fun info(json: JSONObject): MovieInfo {
        val seasons = json.optJSONArray("seasons") ?: JSONArray()
        return MovieInfo(
            id = json.getInt("id"),
            isShow = json.optBoolean("show"),
            name = json.optString("name"),
            year = if (json.has("year")) json.getInt("year") else null,
            poster = json.optString("poster").ifEmpty { null },
            imdbId = json.optString("imdb").ifEmpty { null },
            seasons = (0 until seasons.length()).map { seasons.getJSONObject(it) }
                .map { SeasonInfo(it.getInt("n"), it.optInt("episodes"), it.optString("poster").ifEmpty { null }) },
            day = json.optLong("day"),
        )
    }

    /** In front of a title whose poster you chose yourself. */
    const val PICKED = "picked:"

    /** In front of a title that was only looked up by its name. */
    const val NAMED = "title:"
}

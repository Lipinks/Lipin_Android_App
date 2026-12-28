package com.example.helloworld

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.time.LocalDate

/** TMDB said no, or couldn't be reached. The message is for the screen. */
class TmdbException(message: String) : Exception(message)

data class SeasonInfo(val number: Int, val episodes: Int, val poster: String?)

/** A movie or show on TMDB. [poster] is a picture's path there, for example "/wDWw….jpg". */
data class MovieInfo(
    val id: Int,
    val isShow: Boolean,
    val name: String,
    val year: Int?,
    val poster: String?,
    val imdbId: String? = null,
    val seasons: List<SeasonInfo> = emptyList(),
    /** When TMDB said this, as an epoch day. */
    val day: Long = LocalDate.now().toEpochDay(),
) {
    /** Its page, for the link in the sheet. */
    val link: String
        get() = if (imdbId != null) "https://www.imdb.com/title/$imdbId/" else "https://www.themoviedb.org/${if (isShow) "tv" else "movie"}/$id"

    /** "2015 · Show" */
    val about: String get() = listOfNotNull(year?.toString(), if (isShow) "Show" else "Movie").joinToString(" · ")

    /** A season's own poster, or the show's when it has none. */
    fun posterFor(season: Int?): String? = seasons.firstOrNull { it.number == season }?.poster ?: poster
}

/** The movie or show a link in the sheet leads to. */
sealed interface PageId {
    /** The name it's kept under on this phone. */
    val key: String

    data class Imdb(val id: String) : PageId {
        override val key get() = id
    }

    data class TmdbPage(val id: Int, val isShow: Boolean) : PageId {
        override val key get() = "${if (isShow) "tv" else "movie"}/$id"
    }

    companion object {
        private val IMDB = Regex("""imdb\.com/(?:[a-z]{2}/)?title/(tt\d+)""")
        private val TMDB = Regex("""themoviedb\.org/(movie|tv)/(\d+)""")

        /** Null for any other page, such as Wikipedia. */
        fun of(link: String?): PageId? {
            if (link == null) return null
            IMDB.find(link)?.let { return Imdb(it.groupValues[1]) }
            return TMDB.find(link)?.let { TmdbPage(it.groupValues[2].toInt(), it.groupValues[1] == "tv") }
        }
    }
}

/**
 * The Movie Database (themoviedb.org): finds movies and shows and their posters. It's only ever
 * sent a title or an ID. [send] makes one request (path, query); tests answer it themselves.
 */
class Tmdb(
    private val key: String,
    private val send: suspend (String, List<Pair<String, String>>) -> JSONObject = { path, query -> tmdbRequest(key, path, query) },
) {
    /** Movies and shows matching [text], best first. */
    suspend fun search(text: String): List<MovieInfo> {
        val found = searchFor(text.trim())
        // "The Housemaid 2025": TMDB doesn't look for years, so take it off and put that year first.
        val year = YEAR_AT_END.find(text.trim())
        if (found.isNotEmpty() || year == null) return found
        return searchFor(text.trim().removeSuffix(year.value).trim()).sortedBy { if (it.year == year.groupValues[1].toInt()) 0 else 1 }
    }

    private suspend fun searchFor(text: String): List<MovieInfo> {
        if (text.isEmpty()) return emptyList()
        val reply = send("search/multi", listOf("query" to text, "include_adult" to "false"))
        return infos(reply.optJSONArray("results"))
    }

    /**
     * The movie or show a title most likely means. [show] is null when either is possible; a movie
     * with that very name then comes first, since shows are written with their season.
     */
    suspend fun best(title: String, show: Boolean?): MovieInfo? {
        val tries = listOf(title, title.substringAfter(": ", "")).filter { it.isNotBlank() }
        for (name in tries) {
            val found = search(name).filter { show == null || it.isShow == show }
            val same = found.filter { plain(it.name) == plain(name) }
            val match = same.firstOrNull { !it.isShow } ?: same.firstOrNull() ?: found.firstOrNull()
            if (match != null) return match
        }
        return null
    }

    suspend fun page(id: PageId): MovieInfo? = when (id) {
        is PageId.TmdbPage -> details(id.id, id.isShow)
        is PageId.Imdb -> {
            val reply = send("find/${id.id}", listOf("external_source" to "imdb_id"))
            val movie = infos(reply.optJSONArray("movie_results"), isShow = false).firstOrNull()
            val show = infos(reply.optJSONArray("tv_results"), isShow = true).firstOrNull()
            // A show's seasons, with their own posters, only come with its details.
            movie?.copy(imdbId = id.id) ?: show?.let { details(it.id, isShow = true) }
        }
    }

    /** Everything about one title: its IMDb page, and a show's seasons. */
    suspend fun details(id: Int, isShow: Boolean): MovieInfo {
        val reply = send("${if (isShow) "tv" else "movie"}/$id", if (isShow) listOf("append_to_response" to "external_ids") else emptyList())
        val seasons = reply.optJSONArray("seasons")
        val imdb = text(reply, "imdb_id") ?: reply.optJSONObject("external_ids")?.let { text(it, "imdb_id") }
        return info(reply, isShow).copy(
            imdbId = imdb,
            // Season 0 is TMDB's "Specials".
            seasons = (0 until (seasons?.length() ?: 0)).map { seasons!!.getJSONObject(it) }.filter { it.optInt("season_number") > 0 }
                .map { SeasonInfo(it.optInt("season_number"), it.optInt("episode_count"), text(it, "poster_path")) },
        )
    }

    private fun infos(results: JSONArray?, isShow: Boolean? = null): List<MovieInfo> =
        (0 until (results?.length() ?: 0)).map { results!!.getJSONObject(it) }.mapNotNull { result ->
            when (isShow ?: when (result.optString("media_type")) { "tv" -> true; "movie" -> false; else -> null }) {
                true -> info(result, true)
                false -> info(result, false)
                null -> null // a person
            }
        }

    private fun info(json: JSONObject, isShow: Boolean) = MovieInfo(
        id = json.getInt("id"),
        isShow = isShow,
        name = json.optString(if (isShow) "name" else "title"),
        year = json.optString(if (isShow) "first_air_date" else "release_date").take(4).toIntOrNull(),
        poster = text(json, "poster_path"),
    )

    private fun text(json: JSONObject, name: String): String? = if (json.isNull(name)) null else json.optString(name).ifBlank { null }

    companion object {
        private val YEAR_AT_END = Regex("""\s\(?((?:19|20)\d\d)\)?$""")

        /** Letters and digits only, so "Léon: The Professional" is "leontheprofessional". */
        private fun plain(name: String): String =
            Normalizer.normalize(name, Normalizer.Form.NFD).lowercase().filter { it.isLetterOrDigit() }

        /** The size kept for the calendar, and the small one for search results. */
        const val POSTER = "w342"
        const val THUMB = "w154"

        fun imageUrl(path: String, size: String) = "https://image.tmdb.org/t/p/$size$path"
    }
}

private suspend fun tmdbRequest(key: String, path: String, query: List<Pair<String, String>>): JSONObject {
    // TMDB gives two keys: a long "read access token", sent as a header, and a short one for the address.
    val isToken = key.startsWith("eyJ")
    val all = if (isToken) query else query + ("api_key" to key)
    val url = "https://api.themoviedb.org/3/$path" + if (all.isEmpty()) "" else "?" + all.joinToString("&") { (name, value) -> "$name=${Uri.encode(value)}" }
    return JSONObject(String(download(url, if (isToken) key else null), Charsets.UTF_8))
}

/** How often a request is tried. Some networks cut off one connection to TMDB in every few. */
private const val TRIES = 3

/** Runs [request], again if the connection breaks. A clear answer from TMDB is never asked for twice. */
internal suspend fun <T> withRetries(pause: Long = 400, request: suspend () -> T): T {
    repeat(TRIES - 1) { n ->
        try {
            return request()
        } catch (e: IOException) {
            delay(pause * (n + 1))
        }
    }
    return try {
        request()
    } catch (e: IOException) {
        throw TmdbException("Couldn't reach TMDB. Check your internet; some networks block it, so try another Wi-Fi or mobile data.")
    }
}

/** Gets one file or reply from TMDB. */
internal suspend fun download(url: String, token: String? = null): ByteArray = withContext(Dispatchers.IO) {
    withRetries { downloadOnce(url, token) }
}

private fun downloadOnce(url: String, token: String?): ByteArray {
    val connection = URL(url).openConnection() as HttpURLConnection
    var finished = false
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
        val code = connection.responseCode
        if (code !in 200..299) {
            throw TmdbException(
                when (code) {
                    401 -> "TMDB didn't accept the key. Check TMDB_KEY in local.properties and build the app again."
                    404 -> "TMDB doesn't have that title any more."
                    429 -> "TMDB is busy. Try again in a minute."
                    else -> "TMDB answered with an error ($code). Try again later."
                },
            )
        }
        return connection.inputStream.use { it.readBytes() }.also { finished = true }
    } finally {
        if (!finished) connection.disconnect()
    }
}

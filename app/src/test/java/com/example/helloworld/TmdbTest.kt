package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** Reading TMDB's replies, in the form its reference pages give. */
class TmdbTest {

    private val asked = mutableListOf<String>()

    /** TMDB with [replies] by "path?query"; anything else finds nothing. */
    private fun tmdb(vararg replies: Pair<String, String>) = Tmdb("key") { path, query ->
        val request = path + (query.firstOrNull { it.first == "query" }?.let { "?" + it.second } ?: "")
        asked += request
        JSONObject(replies.toMap()[request] ?: """{"results":[]}""")
    }

    private val scream = """{"id":934433,"title":"Scream VI","poster_path":"/wDWw.jpg","media_type":"movie","release_date":"2023-03-08"}"""
    private val thrones = """{"id":1399,"name":"Game of Thrones","first_air_date":"2011-04-17","poster_path":"/1XS1.jpg","media_type":"tv"}"""
    private val thronesDetails = """{"id":1399,"name":"Game of Thrones","first_air_date":"2011-04-17","poster_path":"/1XS1.jpg","external_ids":{"imdb_id":"tt0944947"},
        "seasons":[{"season_number":0,"episode_count":272,"poster_path":"/spec.jpg"},{"season_number":1,"episode_count":10,"poster_path":"/wgfK.jpg"},{"season_number":2,"episode_count":10,"poster_path":null}]}"""

    @Test
    fun searchFindsMoviesAndShowsButNotPeople() = runBlocking {
        val person = """{"id":5,"name":"Someone","media_type":"person","profile_path":"/x.jpg"}"""
        val found = tmdb("search/multi?s" to """{"results":[$scream,$person,$thrones,{"id":7,"title":"No poster","media_type":"movie","poster_path":null,"release_date":""}]}""").search(" s ")
        assertEquals(listOf("Scream VI", "Game of Thrones", "No poster"), found.map { it.name })
        assertEquals(listOf("2023 · Movie", "2011 · Show", "Movie"), found.map { it.about })
        assertNull(found[2].poster)
        assertEquals("https://www.themoviedb.org/movie/934433", found[0].link)
    }

    @Test
    fun aYearAfterTheNameIsTakenOff() = runBlocking {
        val old = """{"id":1,"title":"The Housemaid","media_type":"movie","release_date":"1960-01-01"}"""
        val new = """{"id":2,"title":"The Housemaid","media_type":"movie","release_date":"2025-12-19"}"""
        assertEquals(2, tmdb("search/multi?The Housemaid" to """{"results":[$old,$new]}""").search("The Housemaid 2025").first().id)
        assertEquals(listOf("search/multi?The Housemaid 2025", "search/multi?The Housemaid"), asked)
    }

    @Test
    fun theBestMatchHasTheSameName() = runBlocking {
        val replies = "search/multi?Leon" to """{"results":[{"id":1,"title":"Leonie","media_type":"movie"},{"id":2,"title":"Léon","media_type":"movie"},{"id":3,"name":"Leon","media_type":"tv"}]}"""
        assertEquals(2, tmdb(replies).best("Leon", null)?.id)
        assertEquals(3, tmdb(replies).best("Leon", true)?.id)
        assertEquals("the part after the colon", 2, tmdb(replies).best("Collection: Leon", null)?.id)
        assertNull(tmdb().best("Nothing like it", null))
    }

    @Test
    fun aTitleWithoutASeasonIsAMovieFirst() = runBlocking {
        val show = """{"id":1,"name":"The Game","media_type":"tv"}"""
        val movie = """{"id":2,"title":"The Game","media_type":"movie"}"""
        assertEquals(2, tmdb("search/multi?The Game" to """{"results":[$show,$movie]}""").best("The Game", null)?.id)
        assertEquals("only a show has the name", 1, tmdb("search/multi?The Game" to """{"results":[{"id":3,"title":"The Game Plan","media_type":"movie"},$show]}""").best("The Game", null)?.id)
    }

    @Test
    fun anImdbLinkLeadsToTheShowAndItsSeasons() = runBlocking {
        val service = tmdb("find/tt0944947" to """{"movie_results":[],"tv_results":[$thrones]}""", "tv/1399" to thronesDetails)
        val show = service.page(PageId.of("https://www.imdb.com/title/tt0944947/")!!)!!
        assertEquals(listOf(1, 2), show.seasons.map { it.number })
        assertEquals("/wgfK.jpg", show.posterFor(1))
        assertEquals("a season without its own poster", "/1XS1.jpg", show.posterFor(2))
        assertEquals("https://www.imdb.com/title/tt0944947/", show.link)
    }

    @Test
    fun aMoviesImdbLink() = runBlocking {
        val movie = tmdb("find/tt1" to """{"movie_results":[$scream],"tv_results":[]}""").page(PageId.Imdb("tt1"))!!
        assertEquals("tt1", movie.imdbId)
        assertEquals("a title TMDB doesn't have", null, tmdb("find/tt2" to """{"movie_results":[],"tv_results":[]}""").page(PageId.Imdb("tt2")))
        assertEquals(null, tmdb("movie/9" to """{"id":9,"title":"X","imdb_id":null}""").details(9, false).imdbId)
    }

    @Test
    fun aBrokenConnectionIsTriedAgain() = runBlocking {
        var tries = 0
        assertEquals("ok", withRetries(pause = 1) { if (++tries < 3) throw IOException("reset") else "ok" })
        tries = 0
        val gaveUp = runCatching { withRetries<String>(pause = 1) { tries++; throw IOException("reset") } }
        assertEquals(3, tries)
        assertTrue(gaveUp.exceptionOrNull() is TmdbException)
        tries = 0
        runCatching { withRetries<String>(pause = 1) { tries++; throw TmdbException("wrong key") } }
        assertEquals("an answer isn't asked for again", 1, tries)
    }

    @Test
    fun whatsKeptOnThePhoneExpires() {
        val today = LocalDate.of(2026, 12, 28)
        fun info(id: Int, daysAgo: Long) = MovieInfo(id, true, "Show $id", 2015, "/p.jpg", "tt$id", listOf(SeasonInfo(1, 10, null)), today.minusDays(daysAgo).toEpochDay())
        val all = mapOf("tt1" to info(1, 10), "tt2" to info(2, 170), MovieJson.PICKED + "dark" to info(3, 300), "title:up" to MovieInfo(4, false, "Up", null, null, day = today.toEpochDay()))
        assertEquals(all - "tt2", MovieJson.decode(MovieJson.encode(all), today))
    }
}

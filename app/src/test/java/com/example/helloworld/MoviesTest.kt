package com.example.helloworld

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** The Movies\Series column: how it's read, written and counted. */
class MoviesTest {
    @get:Rule
    val openYear = open2026()


    private fun titles(text: String) = MovieCell.parse(text).map { it.title }

    @Test
    fun everySyntaxInTheSheetReadsAndWritesTheSame() {
        for (text in listOf(
            "1917", "The Untouchables, Better Call Saul S04", "Better Call Saul S04E01-E03", "Better Call Saul S06E13",
            "Saving Private Ryan, The Green Mile", "The Good, the Bad and the Ugly", "10,000 BC, Up",
            "True Detective S01E05, Chernobyl S01E01-E02",
        )) assertEquals(text, MovieCell.format(MovieCell.parse(text)))
    }

    @Test
    fun aCommaIsAnotherTitleButNotInsideOne() {
        assertEquals(listOf("Saving Private Ryan", "The Green Mile"), titles("Saving Private Ryan, The Green Mile"))
        assertEquals(listOf("The Good, the Bad and the Ugly", "1917"), titles("The Good, the Bad and the Ugly, 1917"))
        assertEquals(listOf("10,000 BC", "300"), titles("10,000 BC, 300"))
        assertEquals(listOf("Up"), titles(" , Up, "))
    }

    @Test
    fun seasonsAndEpisodes() {
        assertEquals(Watched("Better Call Saul", 4, 1..3), MovieCell.parse("Better Call Saul S04E01-E03").single())
        assertEquals(Watched("Better Call Saul", 4), MovieCell.parse("Better Call Saul - S4").single())
        assertEquals(Watched("Dark", 1, 2..3), MovieCell.parse("dark s1e2-3").single().copy(title = "Dark"))
        assertEquals("Season 4, episodes 1–3", Watched("X", 4, 1..3).part)
        assertNull(MovieCell.parse("Apollo 13").single().season)
    }

    @Test
    fun namesFromTmdbNeverStartAnotherTitle() {
        for (name in listOf("Monsters, Inc.", "I, Tonya", "The Good, the Bad and the Ugly", "eXistenZ", "10,000 BC", "Me, Myself & Irene")) {
            val title = MovieCell.cleanTitle(name)
            assertEquals(name, listOf("Up", title), titles("Up, $title"))
        }
        assertEquals("Monsters Inc.", MovieCell.cleanTitle("Monsters, Inc."))
        assertEquals("The Good, the Bad and the Ugly", MovieCell.cleanTitle("The Good, the Bad and the Ugly"))
    }

    @Test
    fun linksGoOnTheirOwnTitle() {
        val watched = listOf(
            Watched("Saving Private Ryan", link = "https://www.imdb.com/title/tt0120815/"),
            Watched("Something typed"),
            Watched("Dark", 1, 1..2, "https://www.imdb.com/title/tt5753856/"),
        )
        val cell = MovieCell.write(watched)
        val text = cell.getJSONObject("userEnteredValue").getString("stringValue")
        assertEquals("Saving Private Ryan, Something typed, Dark S01E01-E02", text)
        val runs = cell.getJSONArray("textFormatRuns")
        val starts = (0 until runs.length()).map { runs.getJSONObject(it).getInt("startIndex") }
        // Google refuses a run that starts where the text ends.
        assertTrue(starts.toString(), starts == starts.sorted().distinct() && starts.all { it < text.length })
        // What Google gives back for it reads as the same list.
        assertEquals(watched, MovieCell.read(JSONObject().put("formattedValue", text).put("textFormatRuns", runs)))
    }

    @Test
    fun aLinkOnTheWholeCellIsTheFirstTitles() {
        val cell = JSONObject().put("formattedValue", "The Untouchables, Better Call Saul S04").put("hyperlink", "https://www.imdb.com/title/tt0094226/")
        assertEquals(listOf("https://www.imdb.com/title/tt0094226/", null), MovieCell.read(cell).map { it.link })
        assertEquals(emptyList<Watched>(), MovieCell.read(null))
    }

    @Test
    fun pages() {
        assertEquals("tt0094226", PageId.of("https://www.imdb.com/title/tt0094226/?ref_=x")?.key)
        assertEquals("tt0094226", PageId.of("https://m.imdb.com/title/tt0094226")?.key)
        assertEquals("tv/1399", PageId.of("https://www.themoviedb.org/tv/1399-game-of-thrones")?.key)
        assertNull(PageId.of("https://en.wikipedia.org/wiki/American_Beauty_(1999_film)"))
    }

    private val link = "https://www.imdb.com/title/tt3032476/"
    private val year = MovieYear(
        mapOf(
            LocalDate.of(2026, 1, 30) to listOf(Watched("Better Call Saul", 4)),
            LocalDate.of(2026, 1, 31) to listOf(Watched("1917"), Watched("Better call saul", 4, link = link)),
            LocalDate.of(2026, 2, 1) to listOf(Watched("Better Call Saul", 5), Watched("Better Call Saul", 4)),
        ),
    )

    @Test
    fun theMonthsList() {
        val january = year.inMonth(YearMonth.of(2026, 1))
        assertEquals(listOf("Better Call Saul", "1917"), january.map { it.watched.title })
        // All of its days, also those in the next month.
        assertEquals(listOf(30, 31, 1), january.first().dates.map { it.dayOfMonth })
        assertEquals(2, year.titlesIn(YearMonth.of(2026, 1)))
        assertEquals(1, year.titlesIn(YearMonth.of(2026, 2)))
        assertEquals(1, year.daysIn(YearMonth.of(2026, 2)))
        assertEquals(link, year.linkOf(Watched("Better Call Saul", 5)))
        assertEquals("Better call saul", year.titleOf(MovieInfo(60059, true, "BCS", 2015, null, "tt3032476")))
        assertTrue(year.isShow(Watched("Better Call Saul")))
        assertFalse(year.isShow(Watched("1917")))
    }

    @Test
    fun tappingEpisodes() {
        var picked: IntRange? = null
        fun tap(n: Int) { picked = pickEpisode(picked, n) }
        tap(3); assertEquals(3..3, picked)
        tap(1); assertEquals(1..3, picked)
        tap(5); assertEquals(5..5, picked)
        tap(5); assertNull(picked)
    }

    @Test
    fun aDaysLinksCountAsAChangeAndSurviveARefresh() {
        val day = DayEntry().withMovies(listOf(Watched("Dark", 1, link = "a")))
        assertEquals(listOf(RoutineField.MOVIES), day.withMovies(listOf(Watched("Dark", 1, link = "b"))).changedFrom(day))
        // You added one here while the sheet's copy got a link on the first.
        val base = DayEntry().withMovies(listOf(Watched("Dark", 1)))
        val mine = base.withMovies(base.movies + Watched("Up", link = "u"))
        assertEquals(listOf("a", "u"), mine.rebasedOn(base, day).movies.map { it.link })
    }

    // ------------------------------------------------------------ with the sheet

    private val monday = LocalDate.of(2026, 6, 1)
    private fun serial(date: LocalDate) = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)

    /** Row 2 is a day; the Movies cell there is [cell]. */
    private class Sent(val writes: MutableList<JSONObject> = mutableListOf())

    private fun save(cell: JSONObject, entry: DayEntry, fields: List<RoutineField>): Sent {
        val sent = Sent()
        val layout = DayLayout.of(2026)
        val last = layout.fields.maxOf(layout::columnIndex)
        val headings = JSONArray((0..last).map { i -> layout.fields.firstOrNull { layout.columnIndex(it) == i }?.header ?: "Date" })
        val api = SheetsApi("token", "sheet") { method, url, query, body ->
            when {
                url.endsWith("values:batchGet") -> JSONObject().put(
                    "valueRanges",
                    JSONArray()
                        .put(JSONObject().put("values", JSONArray().put(JSONArray().put("Date").put(serial(monday)))))
                        .put(JSONObject().put("values", JSONArray((0..last).map { JSONArray().put(headings.get(it)) }))),
                )
                method == "POST" -> JSONObject().also { sent.writes += body!! }
                else -> {
                    assertTrue(query.toString(), query.any { it.second.endsWith("!AC2") })
                    JSONObject().put("sheets", JSONArray().put(JSONObject().put("properties", JSONObject().put("sheetId", 1214094124))
                        .put("data", JSONArray().put(JSONObject().put("rowData", JSONArray().put(JSONObject().put("values", JSONArray().put(cell))))))))
                }
            }
        }
        runBlocking { RoutineRepository(api).save(monday, entry, fields) }
        return sent
    }

    private fun Sent.moviesCell(): JSONObject {
        val update = writes.last().getJSONArray("requests").getJSONObject(0).getJSONObject("updateCells")
        val range = update.getJSONObject("range")
        assertEquals(listOf(1, 2, 28, 29), listOf("startRowIndex", "endRowIndex", "startColumnIndex", "endColumnIndex").map { range.getInt(it) })
        return update.getJSONArray("rows").getJSONObject(0).getJSONArray("values").getJSONObject(0)
    }

    @Test
    fun savingKeepsTheLinkTheSheetHasForATitle() {
        val old = JSONObject().put("formattedValue", "The Untouchables").put("hyperlink", "https://www.imdb.com/title/tt0094226/")
        val entry = DayEntry().withMovies(listOf(Watched("The Untouchables"), Watched("Up", link = "https://www.imdb.com/title/tt1049413/")))
        val sent = save(old, entry, listOf(RoutineField.MOVIES))
        assertEquals("only the movies are written", 1, sent.writes.size)
        val runs = sent.moviesCell().getJSONArray("textFormatRuns")
        val links = (0 until runs.length()).mapNotNull { runs.getJSONObject(it).getJSONObject("format").optJSONObject("link")?.getString("uri") }
        assertEquals(listOf("https://www.imdb.com/title/tt0094226/", "https://www.imdb.com/title/tt1049413/"), links)
    }

    @Test
    fun removingEveryMovieEmptiesTheCell() {
        val sent = save(JSONObject().put("formattedValue", "Up"), DayEntry(), listOf(RoutineField.MOVIES, RoutineField.REMARKS))
        assertEquals(2, sent.writes.size)
        assertEquals("AC", DayLayout.of(2026).column(RoutineField.MOVIES))
        assertFalse(sent.writes.first().toString().contains("AA2"))
        assertEquals("{}", sent.moviesCell().toString())
    }

    @Test
    fun theYearSkipsHeadingRows() {
        fun cell(name: String, value: Any) = JSONObject().put("values", JSONArray().put(JSONObject().put(name, value)))
        fun number(date: LocalDate) = cell("effectiveValue", JSONObject().put("numberValue", serial(date).toDouble()))
        val dates = JSONArray().put(cell("formattedValue", "Date")).put(number(monday)).put(cell("effectiveValue", JSONObject().put("stringValue", "JUNE 2026 WEEK 1")))
            .put(number(monday.plusDays(1))).put(number(monday.plusDays(2)))
        val movies = JSONArray().put(cell("formattedValue", RoutineField.MOVIES.header)).put(cell("formattedValue", "1917"))
            .put(cell("formattedValue", "Night Stalker S01")).put(JSONObject()).put(cell("formattedValue", "Up, Dark S01E01"))
        val api = SheetsApi("token", "sheet") { _, _, _, _ ->
            JSONObject().put("sheets", JSONArray().put(JSONObject().put("data", JSONArray().put(JSONObject().put("rowData", dates)).put(JSONObject().put("rowData", movies)))))
        }
        val days = runBlocking { RoutineRepository(api).loadMovies(2026) }
        assertEquals(mapOf(monday to listOf("1917"), monday.plusDays(2) to listOf("Up", "Dark S01E01")), days.mapValues { d -> d.value.map { it.text } })
    }
}

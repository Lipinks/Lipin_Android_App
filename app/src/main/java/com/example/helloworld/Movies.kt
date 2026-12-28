package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

/** One movie or show in a day's Movies\Series cell, for example "Better Call Saul S04E01-E03". */
data class Watched(
    val title: String,
    val season: Int? = null,
    val episodes: IntRange? = null,
    /** The title's page on IMDb (or TMDB), kept as the link on its words in the sheet. */
    val link: String? = null,
) {
    /** The same for every spelling of the title in capitals or small letters. */
    val key: String get() = title.trim().lowercase()

    /** How it's written in the sheet. */
    val text: String
        get() = buildString {
            append(title)
            if (season == null) return@buildString
            append(" S%02d".format(season))
            if (episodes != null) append("E%02d".format(episodes.first))
            if (episodes != null && episodes.last > episodes.first) append("-E%02d".format(episodes.last))
        }

    /** "Season 4, episodes 1–3", or null for a movie. */
    val part: String?
        get() = when {
            season == null -> null
            episodes == null -> "Season $season"
            episodes.first == episodes.last -> "Season $season, episode ${episodes.first}"
            else -> "Season $season, episodes ${episodes.first}–${episodes.last}"
        }
}

/** Part of a cell's text that links to a web page: characters [start] until [end]. */
data class TextLink(val start: Int, val end: Int, val url: String)

/**
 * Reads and writes the Movies\Series column. A comma starts a new title, and everything after a
 * title's "S04" is its season and episodes.
 */
object MovieCell {
    /** A comma, except inside a title: before a small letter ("The Good, the Bad…") or in "10,000". */
    private val SEPARATOR = Regex(""",(?!\s*\p{Ll})(?!\d{3}(?!\d))""")
    private val PART = Regex("""^(.+?)(?:\s+-)?\s+S(\d{1,2})(?:\s*E(\d{1,3})(?:\s*-\s*E?(\d{1,3}))?)?$""", RegexOption.IGNORE_CASE)

    fun parse(text: String, links: List<TextLink> = emptyList()): List<Watched> {
        val watched = mutableListOf<Watched>()
        var start = 0
        val ends = SEPARATOR.findAll(text).map { it.range.first } + sequenceOf(text.length)
        for (end in ends) {
            val piece = text.substring(start, end).trim()
            if (piece.isNotEmpty()) watched += entry(piece, links.firstOrNull { it.start in start until end }?.url)
            start = end + 1
        }
        return watched
    }

    private fun entry(piece: String, link: String?): Watched {
        val match = PART.find(piece) ?: return Watched(piece, link = link)
        val (title, season, from, to) = match.destructured
        val first = from.toIntOrNull()
        val last = to.toIntOrNull() ?: first
        return Watched(title.trim(), season.toInt(), if (first != null && last != null) minOf(first, last)..maxOf(first, last) else null, link)
    }

    fun format(watched: List<Watched>): String = watched.joinToString(", ") { it.text }

    /** A title from TMDB the way the sheet needs it: no comma that would start another title. */
    fun cleanTitle(name: String): String =
        SEPARATOR.replace(name.trim(), "").replace(Regex("""\s+"""), " ").replaceFirstChar { it.uppercaseChar() }

    /** What the sheet's [cell] holds, with the links on its titles. */
    fun read(cell: JSONObject?): List<Watched> {
        val text = cell?.optString("formattedValue").orEmpty()
        return if (text.isBlank()) emptyList() else parse(text, linksIn(cell!!, text.length))
    }

    private fun linksIn(cell: JSONObject, length: Int): List<TextLink> {
        val runs = cell.optJSONArray("textFormatRuns")
        val links = (0 until (runs?.length() ?: 0)).mapNotNull { i ->
            val run = runs!!.getJSONObject(i)
            val url = run.optJSONObject("format")?.optJSONObject("link")?.optString("uri").orEmpty()
            val end = runs.optJSONObject(i + 1)?.optInt("startIndex") ?: length
            if (url.isEmpty()) null else TextLink(run.optInt("startIndex"), end, url)
        }
        val whole = cell.optString("hyperlink")
        return links.ifEmpty { if (whole.isEmpty()) emptyList() else listOf(TextLink(0, length, whole)) }
    }

    /** The cell for [watched]: the text, with each title linked to its page. Empty clears the cell. */
    fun write(watched: List<Watched>): JSONObject {
        val cell = JSONObject()
        if (watched.isEmpty()) return cell
        val text = format(watched)
        cell.put("userEnteredValue", JSONObject().put("stringValue", text))
        val runs = JSONArray()
        var start = 0
        for (entry in watched) {
            val end = start + entry.text.length
            if (entry.link != null) {
                runs.put(JSONObject().put("startIndex", start).put("format", JSONObject().put("link", JSONObject().put("uri", entry.link))))
                if (end < text.length) runs.put(JSONObject().put("startIndex", end).put("format", JSONObject()))
            }
            start = end + 2
        }
        if (runs.length() > 0) cell.put("textFormatRuns", runs)
        return cell
    }

    /** The parts of a cell that [read] needs. */
    const val FIELDS = "formattedValue,hyperlink,textFormatRuns(startIndex,format(link))"
}

/** A title (one season of it, for a show) and every day you watched it, oldest first. */
data class WatchedGroup(val watched: Watched, val dates: List<LocalDate>)

/** Everything watched in the year, by day. */
class MovieYear(val days: Map<LocalDate, List<Watched>>) {
    private val all = days.toSortedMap().flatMap { (date, list) -> list.map { it to date } }

    /** Each title's page, from any day that has it, so one linked day is enough for the rest. */
    private val links: Map<String, String> = all.filter { it.first.link != null }.associate { it.first.key to it.first.link!! }

    /** Titles that are shows, because some day names a season. */
    private val shows: Set<String> = all.filter { it.first.season != null }.map { it.first.key }.toSet()

    fun linkOf(watched: Watched): String? = watched.link ?: links[watched.key]
    fun isShow(watched: Watched): Boolean = watched.season != null || watched.key in shows

    /** The season you were last on, to start the next entry from. */
    fun lastSeason(key: String): Int? = all.lastOrNull { it.first.key == key && it.first.season != null }?.first?.season

    /** How the sheet already spells the title with this page, so a show keeps one name all year. */
    fun titleOf(info: MovieInfo): String? {
        val pages = setOfNotNull(info.imdbId, PageId.TmdbPage(info.id, info.isShow).key)
        return all.lastOrNull { PageId.of(it.first.link)?.key in pages }?.first?.title
    }

    /** All days with the same title and season. */
    fun datesOf(watched: Watched): List<LocalDate> =
        all.filter { it.first.key == watched.key && it.first.season == watched.season }.map { it.second }.distinct()

    /** What you watched in [month], in the order you started, with all of its days. */
    fun inMonth(month: YearMonth): List<WatchedGroup> =
        all.filter { YearMonth.from(it.second) == month }
            .distinctBy { it.first.key to it.first.season }
            .map { (watched, _) -> WatchedGroup(watched, datesOf(watched)) }

    fun titlesIn(month: YearMonth): Int = all.filter { YearMonth.from(it.second) == month }.distinctBy { it.first.key }.size
    fun daysIn(month: YearMonth): Int = days.count { (date, list) -> YearMonth.from(date) == month && list.isNotEmpty() }

    /** Every title and season of the year once, [first]'s month in front: the order to look posters up in. */
    fun everything(first: YearMonth): List<Watched> =
        all.sortedBy { if (YearMonth.from(it.second) == first) 0 else 1 }.map { it.first }.distinctBy { it.key to it.season }
}

/** Tapping episode [tapped] when [current] is picked: one, then a run up to the second, then afresh. */
fun pickEpisode(current: IntRange?, tapped: Int): IntRange? = when {
    current == null || current.first != current.last -> tapped..tapped
    current.first == tapped -> null
    else -> minOf(current.first, tapped)..maxOf(current.first, tapped)
}

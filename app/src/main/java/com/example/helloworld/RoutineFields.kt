package com.example.helloworld

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** How a field is entered in the app and stored in the sheet. */
enum class FieldKind { TIME, CHECK, CHOICE, MULTI_CHOICE, TEXT }

/**
 * A multi-select dropdown in Google Sheets keeps all picks in one cell, joined by ", ",
 * for example "1st floor - Lunch, Video Games - Break".
 */
object MultiChoice {
    fun split(cell: String): List<String> = cell.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    fun join(values: List<String>): String = values.joinToString(", ").trim()

    /** Whether [cell] holds [item], ignoring spaces and case. */
    fun contains(cell: String, item: String): Boolean = split(cell).any { it.equals(item.trim(), ignoreCase = true) }

    /**
     * [cell] with [item] added, or taken out (every copy) if it's already there. Picks are written
     * with the sheet's own option text from [options] (some have leading spaces), so its dropdown
     * recognises them.
     */
    fun toggle(cell: String, item: String, options: List<String>): String {
        val key = item.trim()
        val picks = split(cell)
        val next = if (contains(cell, key)) picks.filterNot { it.equals(key, ignoreCase = true) } else picks + key
        return join(next.map { pick -> options.firstOrNull { it.trim().equals(pick, ignoreCase = true) } ?: pick })
    }
}

/**
 * Every value the app fills in, and its column's heading in row 1. Which column that is depends on
 * the year's tab: see [DayLayout]. Before reading or writing, the app checks that each heading is
 * where it expects it, so it never writes into a tab whose columns are laid out differently (like
 * "DR 2025").
 *
 * The columns that hold formulas (Lunch Hrs, Snack Hrs, Hrs worked, Actual W.Hrs, Sleep Hrs) are
 * deliberately not listed. LNS days are the TRUE days of the "LNS" column. "Top Apps" is filled
 * in by [ScreenTimeWorker], not in the form.
 */
enum class RoutineField(
    val label: String,
    val header: String,
    val kind: FieldKind,
) {
    WAKE_UP("Wake up", "Wake Up", FieldKind.TIME),

    /** Only in DR 2026, with Book. Later tabs have [HOBBIES]. */
    CYCLING("Cycling", "🚲", FieldKind.CHECK),
    BOOK("Book read", "Book", FieldKind.CHECK),

    /** From 2027: one column in place of 🚲, 🚲 km and Book. */
    HOBBIES("Hobbies", "Hobbies", FieldKind.MULTI_CHOICE),
    OFFICE_IN("Office in", "Office in", FieldKind.TIME),
    TRANSPORT_TO_OFFICE("Transport", "Transport", FieldKind.CHOICE),
    LUNCH_FROM("Lunch from", "Lunch from", FieldKind.TIME),
    LUNCH_TO("Lunch to", "Lunch to", FieldKind.TIME),
    GAME("Game", "Game", FieldKind.MULTI_CHOICE),
    SNACKS_FROM("Snacks from", "Snacks from", FieldKind.TIME),
    SNACKS_TO("Snacks to", "Snacks to", FieldKind.TIME),
    OFFICE_OUT("Office out", "Office out", FieldKind.TIME),
    TRANSPORT_HOME("Transport", "Transport", FieldKind.CHOICE),
    SHIRT("Shirt", "Shirt", FieldKind.CHOICE),
    PANT("Pant", "Pant", FieldKind.CHOICE),
    T_SHIRT("T-Shirt", "T-Shirt", FieldKind.CHOICE),
    SHORTS("Shorts", "Shorts", FieldKind.CHOICE),
    SLEEP("Sleep", "Sleep", FieldKind.TIME),
    REMARKS("Remarks", "Remarks (if any)", FieldKind.TEXT),
    MOVIES("Movies / Series", "Movies\\Series", FieldKind.TEXT),
    LNS("LNS", "LNS", FieldKind.CHECK),
}

/** The Hobbies column's choices that the app knows by name. */
object Hobbies {
    const val CYCLING = "Cycling"
    const val READING = "Reading"

    /** Shown when the cell has no dropdown to take the choices from. */
    val USUAL = listOf(CYCLING, READING)
}

/**
 * Where each field is in a year's DR tab: the column of each, and of Top Apps, which only
 * [ScreenTimeWorker] writes. A field the tab has no column for isn't in it.
 */
class DayLayout private constructor(private val columns: Map<RoutineField, String>, val topAppsColumn: String) {
    /** The fields the tab has a column for. */
    val fields: List<RoutineField> = RoutineField.entries.filter { it in columns }

    /** One Hobbies column instead of 🚲, 🚲 km and Book. */
    val hasHobbies: Boolean = RoutineField.HOBBIES in columns

    fun has(field: RoutineField): Boolean = field in columns

    /** The column's letters, for example "AB". */
    fun column(field: RoutineField): String = columns.getValue(field)

    /** 0-based column number: A = 0, B = 1, ..., AA = 26. */
    fun columnIndex(field: RoutineField): Int = column(field).fold(0) { acc, letter -> acc * 26 + (letter - 'A' + 1) } - 1

    /** The right-most column the app reads a day from. */
    val lastColumn: String = column(fields.maxBy(::columnIndex))

    companion object {
        /** The first year laid out the new way. */
        const val HOBBIES_SINCE = 2027

        /**
         * DR 2026: Date, Day, Programme, Wake Up, 🚲, 🚲 km, Book, Sleep, Office in, Transport, Lunch
         * from, Lunch to, Lunch Hrs, Game, Snacks from, Snacks to, Snack Hrs, Office out, Transport, Hrs
         * worked, Actual W.Hrs, Focus Sessions, Shirt, Pant, T-Shirt, Shorts, Sleep Hrs, Remarks,
         * Movies, LNS, Top Apps.
         */
        private val first = DayLayout(
            mapOf(
                RoutineField.WAKE_UP to "D", RoutineField.CYCLING to "E", RoutineField.BOOK to "G", RoutineField.SLEEP to "H",
                RoutineField.OFFICE_IN to "I", RoutineField.TRANSPORT_TO_OFFICE to "J", RoutineField.LUNCH_FROM to "K", RoutineField.LUNCH_TO to "L",
                RoutineField.GAME to "N", RoutineField.SNACKS_FROM to "O", RoutineField.SNACKS_TO to "P", RoutineField.OFFICE_OUT to "R",
                RoutineField.TRANSPORT_HOME to "S", RoutineField.SHIRT to "W", RoutineField.PANT to "X", RoutineField.T_SHIRT to "Y",
                RoutineField.SHORTS to "Z", RoutineField.REMARKS to "AB", RoutineField.MOVIES to "AC", RoutineField.LNS to "AD",
            ),
            topAppsColumn = "AE",
        )

        /**
         * DR 2027 and later, without Programme and Focus Sessions, with Sleep moved beside its hours and
         * one Hobbies column: Date, Day, Wake Up, Office in, Transport, Lunch from, Lunch to, Lunch
         * Hrs, Game, Snacks from, Snacks to, Snack Hrs, Office out, Transport, Hrs worked, Actual W.Hrs,
         * Sleep, Sleep Hrs, Hobbies, Shirt, Pant, T-Shirt, Shorts, Remarks, Movies, LNS, Top Apps.
         */
        private val since2027 = DayLayout(
            mapOf(
                RoutineField.WAKE_UP to "C", RoutineField.OFFICE_IN to "D", RoutineField.TRANSPORT_TO_OFFICE to "E",
                RoutineField.LUNCH_FROM to "F", RoutineField.LUNCH_TO to "G", RoutineField.GAME to "I", RoutineField.SNACKS_FROM to "J",
                RoutineField.SNACKS_TO to "K", RoutineField.OFFICE_OUT to "M", RoutineField.TRANSPORT_HOME to "N", RoutineField.SLEEP to "Q",
                RoutineField.HOBBIES to "S", RoutineField.SHIRT to "T", RoutineField.PANT to "U", RoutineField.T_SHIRT to "V",
                RoutineField.SHORTS to "W", RoutineField.REMARKS to "X", RoutineField.MOVIES to "Y", RoutineField.LNS to "Z",
            ),
            topAppsColumn = "AA",
        )

        fun of(year: Int): DayLayout = if (year >= HOBBIES_SINCE) since2027 else first
    }
}

/** One day's values, as shown and edited in the app. */
data class DayEntry(
    val times: Map<RoutineField, LocalTime> = emptyMap(),
    val checks: Map<RoutineField, Boolean> = emptyMap(),
    val texts: Map<RoutineField, String> = emptyMap(),
    /** Each movie's or show's page, by its [Watched.key]: the links on the Movies\Series cell. */
    val movieLinks: Map<String, String> = emptyMap(),
) {
    fun time(field: RoutineField): LocalTime? = times[field]
    fun isChecked(field: RoutineField): Boolean = checks[field] == true
    fun text(field: RoutineField): String = texts[field].orEmpty()

    fun withTime(field: RoutineField, time: LocalTime?): DayEntry =
        copy(times = if (time == null) times - field else times + (field to time))

    fun withCheck(field: RoutineField, checked: Boolean): DayEntry =
        copy(checks = checks + (field to checked))

    fun withText(field: RoutineField, text: String): DayEntry =
        copy(texts = texts + (field to text))

    /** What you watched, one by one. */
    val movies: List<Watched>
        get() = MovieCell.parse(text(RoutineField.MOVIES)).map { it.copy(link = movieLinks[it.key]) }

    fun withMovies(movies: List<Watched>): DayEntry = withText(RoutineField.MOVIES, MovieCell.format(movies))
        .copy(movieLinks = movies.mapNotNull { watched -> watched.link?.let { watched.key to it } }.toMap())

    /** Fields whose value differs from [other]: exactly the cells that need saving. */
    fun changedFrom(other: DayEntry): List<RoutineField> = RoutineField.entries.filter { field ->
        when (field.kind) {
            FieldKind.TIME -> time(field) != other.time(field)
            FieldKind.CHECK -> isChecked(field) != other.isChecked(field)
            FieldKind.CHOICE, FieldKind.MULTI_CHOICE, FieldKind.TEXT ->
                text(field) != other.text(field) || (field == RoutineField.MOVIES && movieLinks != other.movieLinks)
        }
    }

    /**
     * This form moved onto [fresh], a newer copy of the row it was started from ([base]): the
     * sheet's latest values, with your unsaved edits still on top.
     */
    fun rebasedOn(base: DayEntry, fresh: DayEntry): DayEntry = changedFrom(base).fold(fresh) { entry, field ->
        when {
            field.kind == FieldKind.TIME -> entry.withTime(field, time(field))
            field.kind == FieldKind.CHECK -> entry.withCheck(field, isChecked(field))
            // A link that only the newer copy knows stays on its title.
            field == RoutineField.MOVIES -> entry.withMovies(movies.map { it.copy(link = it.link ?: fresh.movieLinks[it.key]) })
            else -> entry.withText(field, text(field))
        }
    }

    /** How many of [fields] have something in them. */
    fun filledCount(fields: List<RoutineField>): Int = fields.count { field ->
        if (field.kind == FieldKind.TIME) time(field) != null else text(field).isNotBlank()
    }

    /**
     * Why this day is a holiday, or null if it's a working day. On a holiday you type the reason
     * in Game ("Sick leave") instead of picking one of [games], the column's dropdown choices.
     * A day with an office time is a working day whatever Game says, so a half day, or a game
     * that isn't in the dropdown, still tracks the office fields.
     */
    fun holidayReason(games: List<String>): String? {
        val picks = MultiChoice.split(text(RoutineField.GAME))
        // Without the dropdown's choices a game can't be told from a reason.
        if (picks.isEmpty() || games.isEmpty()) return null
        if (time(RoutineField.OFFICE_IN) != null || time(RoutineField.OFFICE_OUT) != null) return null
        val played = picks.any { pick -> games.any { it.trim().equals(pick, ignoreCase = true) } }
        return if (played) null else text(RoutineField.GAME).trim()
    }

    /** The fields the progress bar tracks for this entry on [date]: a holiday counts like a weekend. */
    fun progressFields(date: LocalDate, games: List<String>): List<RoutineField> =
        if (holidayReason(games) != null) DAY_OFF_PROGRESS_FIELDS else progressFields(date)

    companion object {
        fun isWeekend(date: LocalDate): Boolean =
            date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

        /** The fields the progress bar tracks on [date], before knowing whether it's a holiday. */
        fun progressFields(date: LocalDate): List<RoutineField> =
            if (isWeekend(date)) DAY_OFF_PROGRESS_FIELDS else PROGRESS_FIELDS

        /** On a Saturday, Sunday or holiday only wake up, T-shirt, shorts and sleep count. */
        private val DAY_OFF_PROGRESS_FIELDS: List<RoutineField> = listOf(
            RoutineField.WAKE_UP,
            RoutineField.T_SHIRT, RoutineField.SHORTS,
            RoutineField.SLEEP,
        )

        /**
         * The 14 entries the progress bar tracks: wake up, office in/out with transport,
         * lunch and snack times, office outfit (shirt, pant), home outfit (T-shirt, shorts) and
         * sleep. Game, cycling, book, remarks and movies don't count.
         */
        private val PROGRESS_FIELDS: List<RoutineField> = listOf(
            RoutineField.WAKE_UP,
            RoutineField.OFFICE_IN, RoutineField.TRANSPORT_TO_OFFICE,
            RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO,
            RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO,
            RoutineField.OFFICE_OUT, RoutineField.TRANSPORT_HOME,
            RoutineField.SHIRT, RoutineField.PANT,
            RoutineField.T_SHIRT, RoutineField.SHORTS,
            RoutineField.SLEEP,
        )
    }
}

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
 * Every value the app fills in, the sheet column it lives in, and that column's heading
 * in row 1. Before reading or writing, the app checks that each heading matches, so it
 * never writes into a tab whose columns are laid out differently (like "DR 2025").
 *
 * The columns are the 2026 tab's; later years differ, see [DayLayout]. Its columns M, Q, T, U and
 * AA hold formulas and are deliberately not listed here. LNS days are the TRUE days of column AD
 * ("LNS"). Column AE ("Top Apps") is filled in by [ScreenTimeWorker], not in the form.
 */
enum class RoutineField(
    val label: String,
    val column: String,
    val header: String,
    val kind: FieldKind,
) {
    WAKE_UP("Wake up", "D", "Wake Up", FieldKind.TIME),
    CYCLING("Cycling", "E", "🚲", FieldKind.CHECK),
    BOOK("Book read", "G", "Book", FieldKind.CHECK),

    /** From 2027: one column in place of 🚲, 🚲 km and Book. See [DayLayout]. */
    HOBBIES("Hobbies", "E", "Hobbies", FieldKind.MULTI_CHOICE),
    OFFICE_IN("Office in", "I", "Office in", FieldKind.TIME),
    TRANSPORT_TO_OFFICE("Transport", "J", "Transport", FieldKind.CHOICE),
    LUNCH_FROM("Lunch from", "K", "Lunch from", FieldKind.TIME),
    LUNCH_TO("Lunch to", "L", "Lunch to", FieldKind.TIME),
    GAME("Game", "N", "Game", FieldKind.MULTI_CHOICE),
    SNACKS_FROM("Snacks from", "O", "Snacks from", FieldKind.TIME),
    SNACKS_TO("Snacks to", "P", "Snacks to", FieldKind.TIME),
    OFFICE_OUT("Office out", "R", "Office out", FieldKind.TIME),
    TRANSPORT_HOME("Transport", "S", "Transport", FieldKind.CHOICE),
    SHIRT("Shirt", "W", "Shirt", FieldKind.CHOICE),
    PANT("Pant", "X", "Pant", FieldKind.CHOICE),
    T_SHIRT("T-Shirt", "Y", "T-Shirt", FieldKind.CHOICE),
    SHORTS("Shorts", "Z", "Shorts", FieldKind.CHOICE),
    SLEEP("Sleep", "H", "Sleep", FieldKind.TIME),
    REMARKS("Remarks", "AB", "Remarks (if any)", FieldKind.TEXT),
    MOVIES("Movies / Series", "AC", "Movies\\Series", FieldKind.TEXT),
    LNS("LNS", "AD", "LNS", FieldKind.CHECK);

    /** 0-based column number: A = 0, B = 1, ..., AA = 26. Where it is in a given year's tab is [DayLayout]'s to say. */
    val columnIndex: Int
        get() = column.fold(0) { acc, letter -> acc * 26 + (letter - 'A' + 1) } - 1
}

/** The Hobbies column's choices that the app knows by name. */
object Hobbies {
    const val CYCLING = "Cycling"
    const val READING = "Reading"

    /** Shown when the cell has no dropdown to take the choices from. */
    val USUAL = listOf(CYCLING, READING)
}

/**
 * Where each field is in a year's DR tab. The 2026 tab has three columns for hobbies: 🚲 (E),
 * 🚲 km (F) and Book (G). From 2027 one Hobbies column (E) takes their place, so every column
 * after it is two to the left of where [RoutineField.column] says.
 */
class DayLayout private constructor(
    /** One Hobbies column instead of 🚲, 🚲 km and Book. */
    val hasHobbies: Boolean,
) {
    /** The fields the tab has a column for. */
    val fields: List<RoutineField> = RoutineField.entries.filter { field ->
        if (hasHobbies) field != RoutineField.CYCLING && field != RoutineField.BOOK else field != RoutineField.HOBBIES
    }

    fun has(field: RoutineField): Boolean = field in fields

    /** 0-based column number of [field] in this tab. */
    fun columnIndex(field: RoutineField): Int = shifted(field.columnIndex, isHobbies = field == RoutineField.HOBBIES)

    /** The column's letters, for example "AB". */
    fun column(field: RoutineField): String = OutfitTracker.columnLetter(columnIndex(field))

    /** The right-most column the app reads a day from. */
    val lastColumn: String = OutfitTracker.columnLetter(fields.maxOf(::columnIndex))

    /** The column that holds each day's top apps. Only [ScreenTimeWorker] writes there. */
    val topAppsColumn: String = OutfitTracker.columnLetter(shifted(TOP_APPS_2026, isHobbies = false))

    private fun shifted(index2026: Int, isHobbies: Boolean): Int =
        if (hasHobbies && !isHobbies && index2026 > RoutineField.BOOK.columnIndex) index2026 - COLUMNS_REMOVED else index2026

    companion object {
        /** The first year with the Hobbies column. */
        const val HOBBIES_SINCE = 2027

        /** 🚲 km and Book went; 🚲 became Hobbies. */
        private const val COLUMNS_REMOVED = 2

        /** Column AE. */
        private const val TOP_APPS_2026 = 30

        private val first = DayLayout(hasHobbies = false)
        private val withHobbies = DayLayout(hasHobbies = true)

        fun of(year: Int): DayLayout = if (year >= HOBBIES_SINCE) withHobbies else first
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

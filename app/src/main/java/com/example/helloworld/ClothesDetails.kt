package com.example.helloworld

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor

/**
 * What you note about each piece of clothing, by its column's [heading] in the Outfit Tracker tab
 * (the columns can be in any order). Kept as text here: a date is "2026-07-26", a size is "40".
 */
enum class Detail(val heading: String) {
    BRAND("Brand"),
    COLOR("Color"),
    PATTERN("Pattern/Wordings"),
    MATERIAL("Material"),
    SLEEVE("Sleeve"),
    SIZE("Size"),
    SIZE_LETTER("Size (Letter)"),
    PURCHASED("Purchase Date"),
    CONDITION("Condition"),

    /** "No" for clothes left out of Daily entry's queue. The tab doesn't need this column. */
    IN_QUEUE("In queue");

    /** A cell's value as the app keeps it. */
    fun fromCell(raw: Any?): String {
        val text = when (raw) {
            null, JSONObject.NULL -> ""
            is Number -> if (raw.toDouble() == floor(raw.toDouble())) raw.toLong().toString() else raw.toString()
            else -> raw.toString().trim()
        }
        return when (this) {
            PURCHASED -> if (raw is Number) DAY_ZERO.plusDays(raw.toLong()).toString() else dateIn(text)?.toString() ?: text
            IN_QUEUE -> if (text.equals(NO, ignoreCase = true) || text.equals("false", ignoreCase = true)) NO else ""
            else -> text
        }
    }

    /** What to put in the cell: dates and number sizes as numbers, so the sheet can sort and format them. */
    fun toCell(text: String): Any = when (this) {
        PURCHASED -> isoDate(text)?.let { ChronoUnit.DAYS.between(DAY_ZERO, it) } ?: text
        SIZE -> text.toLongOrNull() ?: text.toDoubleOrNull()?.takeIf { it.isFinite() } ?: text
        else -> text
    }

    companion object {
        const val NO = "No"

        /** Google Sheets counts days from 30 December 1899. */
        private val DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)
        private val TYPED_DATES = listOf("d/M/uuuu", "d-M-uuuu", "d MMMM uuuu", "d MMM uuuu")
            .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT) }

        fun isoDate(text: String): LocalDate? = try {
            LocalDate.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }

        private fun dateIn(text: String): LocalDate? =
            isoDate(text) ?: TYPED_DATES.firstNotNullOfOrNull { runCatching { LocalDate.parse(text, it) }.getOrNull() }
    }
}

/** Whether Daily entry's queue shows it. Clothes are in the queue until you take them out. */
val Garment.inQueue: Boolean get() = details[Detail.IN_QUEUE] != Detail.NO

/** The clothes form: a new piece, or [original] being changed. */
data class ClothesDraft(
    val original: Garment? = null,
    val kind: GarmentKind? = original?.kind,
    /** What you typed or picked. A new piece's name follows its details until then; see [shownName]. */
    val name: String? = original?.name,
    /** The photo's file name, or "" without one. */
    val photo: String = original?.photo.orEmpty(),
    val details: Map<Detail, String> = original?.details.orEmpty(),
) {
    val isNew: Boolean get() = original == null

    /** The name to save: yours, or one made from the details, like "Blue checked - Lucido". */
    val shownName: String get() = name ?: suggestedName(details)

    fun detail(detail: Detail): String = details[detail].orEmpty()

    fun with(detail: Detail, text: String): ClothesDraft = copy(details = details + (detail to text))

    /** The details that differ from [original]'s; "" for one that was cleared. */
    val changedDetails: Map<Detail, String>
        get() = Detail.entries.filter { detail(it).trim() != original?.details?.get(it).orEmpty() }.associateWith { detail(it).trim() }

    /** Something would be lost by closing the form. */
    val isDirty: Boolean
        get() = changedDetails.isNotEmpty() || photo != original?.photo.orEmpty() || kind != original?.kind ||
            name.orEmpty().trim() != original?.name.orEmpty().trim()

    /** Why it can't be saved yet, or null when it can. */
    fun problem(others: List<Garment>): String? {
        val name = shownName.trim()
        val kind = kind
        return when {
            kind == null -> "Choose what it is: shirt, pant, T-shirt or shorts."
            name.isEmpty() -> "Give it a name for your ${kind.label} list."
            // The sheet would read these as a formula.
            name.startsWith("=") || name.startsWith("+") -> "The name can't start with ${name.first()}."
            others.any { it.id != original?.id && it.kind == kind && it.name.trim().equals(name, ignoreCase = true) } ->
                "You already have a ${kind.label} named \"$name\"."
            else -> null
        }
    }

    companion object {
        /** "Blue" + "Checked" + "Lucido" → "Blue checked - Lucido", like the names in your lists. */
        fun suggestedName(details: Map<Detail, String>): String {
            val color = details[Detail.COLOR].orEmpty().trim()
            val pattern = details[Detail.PATTERN].orEmpty().trim()
            val look = if (color.isEmpty()) pattern else "$color ${pattern.lowercase()}".trim()
            return listOf(look, details[Detail.BRAND].orEmpty().trim()).filter { it.isNotEmpty() }.joinToString(" - ")
        }
    }
}

/** What to offer for a detail, to tap instead of typing: mostly what you've used before. */
object DetailSuggestions {
    private val usual = mapOf(
        Detail.SLEEVE to listOf("Full", "Half"),
        Detail.CONDITION to listOf("New", "Good", "Fading", "Worn out"),
    )

    /** These describe one piece of clothing, so what your other clothes say isn't offered. */
    private val ownWords = setOf(Detail.PATTERN, Detail.MATERIAL, Detail.CONDITION)

    /** The most used first, [kind]'s own before the other kinds', then the usual ones. */
    fun of(garments: List<Garment>, kind: GarmentKind?, detail: Detail, limit: Int = 12): List<String> {
        if (detail in ownWords) return usual[detail].orEmpty()
        fun ranked(list: List<Garment>) = list.mapNotNull { it.details[detail]?.trim()?.takeIf(String::isNotEmpty) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        val (same, others) = garments.partition { it.kind == kind }
        return (ranked(same) + ranked(others) + usual[detail].orEmpty()).distinctBy { it.lowercase() }.take(limit)
    }
}

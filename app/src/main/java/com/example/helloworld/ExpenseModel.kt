package com.example.helloworld

import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** One row of the DE 2026 tab: an income or an expense. */
data class Transaction(
    /** The sheet row number, or 0 for an entry that isn't saved yet. */
    val row: Int,
    val date: LocalDate,
    val time: LocalTime?,
    val mode: String,
    val isIncome: Boolean,
    val amount: Double,
    val category: String,
    /** The "Fam." tick box: a family expense. */
    val family: Boolean,
    val remarks: String,
    val associate: String,
    val associatedAmount: Double?,
) {
    /**
     * Counts towards expense totals and breakdowns. Family expenses count only when [includeFamily]
     * is on, like your sheet. Income categories such as Rewards/Interests never count.
     */
    fun countsAsExpense(includeFamily: Boolean): Boolean =
        !isIncome && (includeFamily || !family) && !isIncomeCategory(category)
}

/** Everything loaded from the DE 2026 tab, plus its Mode and Category dropdown lists. */
data class ExpenseData(
    val transactions: List<Transaction>,
    val modes: List<String>,
    val categories: List<String>,
    /** Sheet rows with something typed in them but no date the app can read. They aren't in [transactions]. */
    val unreadable: List<Int> = emptyList(),
)

/** The row was changed in the sheet after the app loaded it, so the app won't overwrite it. */
class EntryChangedException(message: String) : Exception(message)

/** The add/edit form. Amounts stay as text while you type. */
data class ExpenseDraft(
    /** The entry being edited, or null when adding a new one. */
    val original: Transaction?,
    val date: LocalDate,
    val time: LocalTime?,
    val mode: String,
    val isIncome: Boolean,
    val amountText: String,
    val category: String,
    val family: Boolean,
    val remarks: String,
    val associate: String,
    val associatedAmountText: String,
) {
    val amount: Double? get() = parseAmount(amountText)?.takeIf { it > 0 }

    /** What's missing before it can be saved, or null when it's ready. */
    fun problem(): String? = when {
        amount == null -> "Enter an amount."
        mode.isBlank() -> "Choose how you paid."
        category.isBlank() -> "Choose a category."
        associatedAmountText.isNotBlank() && parseAmount(associatedAmountText) == null ->
            "Associated ₹ must be a number."
        else -> null
    }

    fun toTransaction(): Transaction = Transaction(
        row = original?.row ?: 0,
        date = date,
        time = time,
        mode = mode,
        isIncome = isIncome,
        amount = amount ?: 0.0,
        category = category,
        family = family,
        remarks = remarks.trim(),
        associate = associate.trim(),
        associatedAmount = parseAmount(associatedAmountText),
    )

    companion object {
        /** A new entry for now, using the payment mode you used last. */
        fun forNew(lastMode: String): ExpenseDraft = ExpenseDraft(
            original = null,
            date = SheetConfig.clamp(SheetConfig.calendarToday()),
            time = SheetConfig.clock().toLocalTime().truncatedTo(ChronoUnit.MINUTES),
            mode = lastMode,
            isIncome = false,
            amountText = "",
            category = "",
            family = false,
            remarks = "",
            associate = "",
            associatedAmountText = "",
        )

        fun forEdit(t: Transaction): ExpenseDraft = ExpenseDraft(
            original = t,
            date = t.date,
            time = t.time,
            mode = t.mode,
            isIncome = t.isIncome,
            amountText = plainAmount(t.amount),
            category = t.category,
            family = t.family,
            remarks = t.remarks,
            associate = t.associate,
            associatedAmountText = t.associatedAmount?.let(::plainAmount).orEmpty(),
        )
    }
}

private fun parseAmount(text: String): Double? =
    text.replace("₹", "").replace(",", "").trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()

/** 10.0 → "10", 1797.68 → "1797.68" (for editing). */
private fun plainAmount(amount: Double): String =
    if (amount % 1.0 == 0.0) amount.roundToLong().toString() else amount.toString()

/** ₹1,23,456.50 (Indian grouping). Whole amounts drop the ".00". */
fun formatMoney(amount: Double): String {
    val paise = (abs(amount) * 100).roundToLong()
    val rupees = (paise / 100).toString()
    val rest = (paise % 100).toInt()
    // The last three digits, then pairs: 12,34,567.
    val grouped = if (rupees.length <= 3) rupees else {
        rupees.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + rupees.takeLast(3)
    }
    return buildString {
        if (amount < 0 && paise > 0) append('-')
        append('₹').append(grouped)
        if (rest > 0) append('.').append(rest.toString().padStart(2, '0'))
    }
}

/** Short labels for charts: ₹850, ₹12.5k, ₹1.9L. */
fun formatMoneyShort(amount: Double): String = when {
    amount < 1_000 -> "₹${amount.roundToLong()}"
    amount < 1_00_000 -> "₹${trimDecimal(amount / 1_000)}k"
    else -> "₹${trimDecimal(amount / 1_00_000)}L"
}

private fun trimDecimal(value: Double): String =
    "%.1f".format(Locale.ENGLISH, value).removeSuffix(".0")

/** An emoji for each category in your sheet. */
fun categoryEmoji(category: String): String = when (category.trim().lowercase()) {
    "food/groceries", "food" -> "🛒"
    "transport" -> "🚌"
    "entertainment" -> "🎬"
    "things" -> "🛍️"
    "saloon" -> "💈"
    "to friends" -> "🤝"
    "celebrations" -> "🎉"
    "mobile recharge", "recharge" -> "📱"
    "clothings" -> "👕"
    "rewards/interests/investments", "rewards" -> "💰"
    "salary" -> "💼"
    "tax/charges" -> "🧾"
    "medical" -> "💊"
    "services" -> "🛠️"
    else -> "💸"
}

/**
 * Categories that are income, not spending, such as "Rewards/Interests/Investments". They're
 * left out of every expense total and breakdown, even when the amount is in the Expense column.
 */
fun isIncomeCategory(category: String): Boolean =
    category.trim().lowercase().let { "reward" in it || "interest" in it }

/**
 * A steady colour per name from [palette] (the theme's series colours): its place in [known], the
 * sheet's dropdown, otherwise by name. It stays the same whatever else is shown.
 */
fun colorFor(name: String, known: List<String>, palette: List<Color>): Color {
    val index = known.indexOfFirst { it.trim() == name.trim() }
    return palette[(if (index >= 0) index else abs(name.hashCode() % palette.size)) % palette.size]
}

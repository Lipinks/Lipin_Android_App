package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Expense totals and breakdowns count spending only. */
class ExpenseBreakdownTest {

    private fun entry(
        category: String,
        amount: Double,
        mode: String = "UPI",
        isIncome: Boolean = false,
        date: LocalDate = LocalDate.of(2026, 11, 5),
    ) = Transaction(
        row = 0, date = date, time = null, mode = mode, isIncome = isIncome,
        amount = amount, category = category, family = false, remarks = "", associate = "", associatedAmount = null,
    )

    private val data = ExpenseData(
        transactions = listOf(
            entry("Food/Groceries", 500.0),
            entry("Transport", 200.0, mode = "Cash"),
            // Money in the Expense column, but the category is income.
            entry("Rewards/Interests/Investments", 1000.0, mode = "Bank"),
            entry("Salary", 50000.0, mode = "Bank", isIncome = true),
        ),
        modes = listOf("UPI", "Cash", "Bank"),
        categories = listOf("Food/Groceries", "Transport", "Rewards/Interests/Investments", "Salary"),
    )

    @Test
    fun rewardsAndInterestsStayOutOfTheBreakdowns() {
        for (wholeYear in listOf(false, true)) {
            val stats = ExpenseStats(data, YearMonth.of(2026, 11), includeFamily = false, wholeYear = wholeYear)
            assertEquals(listOf("Food/Groceries", "Transport"), stats.byCategory.map { it.name })
            assertEquals(listOf("UPI", "Cash"), stats.byMode.map { it.name })
            assertEquals(700.0, stats.scopeTotal, 0.001)
        }
    }

    @Test
    fun rewardsAndInterestsStayOutOfTheTotals() {
        val stats = ExpenseStats(data, YearMonth.of(2026, 11), includeFamily = false, wholeYear = false)
        assertEquals(700.0, stats.monthExpense, 0.001)
        assertEquals(700.0, stats.yearExpense, 0.001)
        assertEquals(700.0, stats.monthly.single().expense, 0.001)
        // Not added to income either: the money was in the Expense column.
        assertEquals(50000.0, stats.monthIncome, 0.001)
    }

    @Test
    fun openingACategoryListsItsExpensesNewestFirst() {
        val food = listOf(
            entry("Food/Groceries", 120.0, date = LocalDate.of(2026, 11, 2)),
            entry("Food/Groceries ", 80.0, date = LocalDate.of(2026, 11, 20)), // stray space, same category
            entry("Food/Groceries", 999.0, date = LocalDate.of(2026, 10, 30)), // October
            entry("Transport", 50.0),
        )
        val stats = ExpenseStats(data.copy(transactions = food), YearMonth.of(2026, 11), includeFamily = false, wholeYear = false)
        assertEquals(listOf(80.0, 120.0), stats.entriesIn("Food/Groceries").map { it.amount })
        val year = ExpenseStats(data.copy(transactions = food), YearMonth.of(2026, 11), includeFamily = false, wholeYear = true)
        assertEquals(listOf(80.0, 120.0, 999.0), year.entriesIn("Food/Groceries").map { it.amount })
        // Rewards/Interests isn't a slice, so it has nothing to list.
        assertEquals(emptyList<Transaction>(), ExpenseStats(data, YearMonth.of(2026, 11), false, false).entriesIn("Rewards/Interests/Investments"))
    }

    @Test
    fun openingAModeListsWhatWasPaidWithIt() {
        val stats = ExpenseStats(data, YearMonth.of(2026, 11), includeFamily = false, wholeYear = false)
        assertEquals(listOf("Food/Groceries"), stats.entriesPaidWith("UPI").map { it.category })
        assertEquals(listOf("Transport"), stats.entriesPaidWith("Cash").map { it.category })
        // Bank only had salary (income) and Rewards/Interests, neither of which is spending.
        assertEquals(emptyList<Transaction>(), stats.entriesPaidWith("Bank"))
    }

    @Test
    fun incomeCategoryNames() {
        assertTrue(isIncomeCategory("Rewards/Interests/Investments"))
        assertTrue(isIncomeCategory(" rewards "))
        assertTrue(isIncomeCategory("Interest"))
        assertFalse(isIncomeCategory("Food/Groceries"))
        assertFalse(isIncomeCategory("Tax/Charges"))
    }
}

package com.example.helloworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** "Where it went" and "How you paid" show spending only. */
class ExpenseBreakdownTest {

    private fun entry(category: String, amount: Double, mode: String = "UPI", isIncome: Boolean = false) = Transaction(
        row = 0, date = LocalDate.of(2026, 11, 5), time = null, mode = mode, isIncome = isIncome,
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
    fun incomeCategoryNames() {
        assertTrue(isIncomeCategory("Rewards/Interests/Investments"))
        assertTrue(isIncomeCategory(" rewards "))
        assertTrue(isIncomeCategory("Interest"))
        assertFalse(isIncomeCategory("Food/Groceries"))
        assertFalse(isIncomeCategory("Tax/Charges"))
    }
}

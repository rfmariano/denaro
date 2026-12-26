package it.rfmariano.denaro.ui

import it.rfmariano.denaro.data.finance.BudgetSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetEditingTest {

    @Test
    fun rowsListStoredBudgetsSortedByCurrency() {
        val rows = resolveBudgetRows(
            existing = listOf(
                budget("usd", "USD", 50_000),
                budget("eur", "EUR", 12_345),
                budget("jpy", "JPY", 5_000),
            ),
            edits = emptyMap(),
            digitsFor = { if (it == "JPY") 0 else 2 },
        )
        assertEquals(listOf("EUR" to "123.45", "JPY" to "5000", "USD" to "500"), rows)
    }

    @Test
    fun stagedAmountOverridesTheStoredOneWithoutDroppingOtherRows() {
        val rows = resolveBudgetRows(
            existing = listOf(budget("usd", "USD", 50_000), budget("eur", "EUR", 12_345)),
            edits = mapOf("USD" to "750.50"),
            digitsFor = { 2 },
        )
        assertEquals(listOf("EUR" to "123.45", "USD" to "750.50"), rows)
    }

    @Test
    fun stagedCurrencyAddsARowEvenWhenNoBudgetExistsYet() {
        val rows = resolveBudgetRows(
            existing = listOf(budget("usd", "USD", 50_000)),
            edits = mapOf("USD" to "500", "EUR" to "300"),
            digitsFor = { 2 },
        )
        assertEquals(listOf("EUR" to "300", "USD" to "500"), rows)
    }

    @Test
    fun clearedSlotDisappearsFromTheRows() {
        val rows = resolveBudgetRows(
            existing = listOf(budget("usd", "USD", 50_000), budget("eur", "EUR", 12_345)),
            edits = mapOf("USD" to ""),
            digitsFor = { 2 },
        )
        assertEquals(listOf("EUR" to "123.45"), rows)
        assertTrue(
            resolveBudgetRows(
                existing = emptyList(),
                edits = mapOf("USD" to "   "),
                digitsFor = { 2 },
            ).isEmpty(),
        )
    }

    @Test
    fun planConvertsTouchedAmountsToMinorUnits() {
        val plan = parseBudgetPlan(
            edits = mapOf("USD" to "500", "EUR" to "12.34", "JPY" to "5000"),
            digitsFor = { if (it == "JPY") 0 else 2 },
        )
        assertEquals(mapOf("USD" to 50_000L, "EUR" to 1_234L, "JPY" to 5_000L), plan)
    }

    @Test
    fun planTreatsAClearedAmountAsDeletion() {
        val plan = parseBudgetPlan(mapOf("USD" to "  "), digitsFor = { 2 })
        assertEquals(mapOf("USD" to null), plan)
    }

    @Test
    fun planRejectsInvalidAmountsBeforeAnythingIsWritten() {
        assertThrows(IllegalArgumentException::class.java) {
            parseBudgetPlan(mapOf("USD" to "abc"), digitsFor = { 2 })
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseBudgetPlan(mapOf("USD" to "1.2.3"), digitsFor = { 2 })
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseBudgetPlan(mapOf("USD" to "-5"), digitsFor = { 2 })
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseBudgetPlan(mapOf("" to "500"), digitsFor = { 2 })
        }
    }

    private fun budget(id: String, currency: String, amountMinor: Long) = BudgetSummary(
        id = id,
        categoryId = "fun",
        currency = currency,
        amountMinor = amountMinor,
        categoryName = "Fun",
        categoryIconName = "party_popper",
        categoryColorIndex = 1,
        categoryArchivedAt = null,
    )
}

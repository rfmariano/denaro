package it.rfmariano.denaro.quickentry

import it.rfmariano.denaro.data.finance.AccountSummary
import it.rfmariano.denaro.data.finance.CategorySummary
import it.rfmariano.denaro.data.finance.CounterpartySummary
import it.rfmariano.denaro.data.local.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickEntryMatcherTest {
    private val accounts = listOf(
        AccountSummary("acc-1", "Conto Principale", null, 0, 0, "EUR", archivedAt = null),
        AccountSummary("acc-2", "Savings USD", null, 0, 0, "USD", archivedAt = null, isSavings = true),
        AccountSummary("acc-3", "Travel USD", null, 0, 0, "USD", archivedAt = null, isSavings = false),
        AccountSummary("acc-4", "Old Wallet", null, 0, 0, "EUR", archivedAt = 123L),
    )

    private val categories = listOf(
        CategorySummary("cat-food", TransactionType.EXPENSE, null, "Food", "restaurant", 0, null),
        CategorySummary("cat-groceries", TransactionType.EXPENSE, "cat-food", "Café & Groceries", "shopping_basket", 0, null),
        CategorySummary("cat-salary", TransactionType.INCOME, null, "Salary", "work", 1, null),
        CategorySummary("cat-archived", TransactionType.EXPENSE, null, "Old", "help", 0, 999L),
    )

    private val counterparties = listOf(
        CounterpartySummary("cp-1", "José García", null, archivedAt = null),
        CounterpartySummary("cp-2", "Archived Friend", null, archivedAt = 100L),
    )

    @Test
    fun matchesActiveAccountByIdOrNormalizedName() {
        assertEquals("acc-1", QuickEntryMatcher.matchAccount(accounts, "acc-1")?.id)
        assertEquals("acc-1", QuickEntryMatcher.matchAccount(accounts, "  conto   principale ")?.id)
        assertNull(QuickEntryMatcher.matchAccount(accounts, "Old Wallet"))
        assertNull(QuickEntryMatcher.matchAccount(accounts, "Unknown"))
    }

    @Test
    fun matchesAccountByCurrencyRespectingPreferredAndNonSavings() {
        assertEquals(
            "acc-3",
            QuickEntryMatcher.matchAccountByCurrency(accounts, "USD")?.id,
        )
        assertEquals(
            "acc-2",
            QuickEntryMatcher.matchAccountByCurrency(accounts, "USD", preferredAccountId = "acc-2")?.id,
        )
        assertNull(QuickEntryMatcher.matchAccountByCurrency(accounts, "GBP"))
    }

    @Test
    fun matchesCategoryByIdNameAccentInsensitiveAndHierarchy() {
        assertEquals(
            "cat-groceries",
            QuickEntryMatcher.matchCategory(categories, TransactionType.EXPENSE, "cat-groceries")?.id,
        )
        assertEquals(
            "cat-groceries",
            QuickEntryMatcher.matchCategory(categories, TransactionType.EXPENSE, "cafe & groceries")?.id,
        )
        assertEquals(
            "cat-groceries",
            QuickEntryMatcher.matchCategory(categories, TransactionType.EXPENSE, "Food / Cafe & Groceries")?.id,
        )
        assertNull(
            QuickEntryMatcher.matchCategory(categories, TransactionType.INCOME, "Food"),
        )
        assertNull(
            QuickEntryMatcher.matchCategory(categories, TransactionType.EXPENSE, "Old"),
        )
    }

    @Test
    fun matchesActiveCounterpartyByIdOrAccentFoldedName() {
        assertEquals("cp-1", QuickEntryMatcher.matchCounterparty(counterparties, "cp-1")?.id)
        assertEquals("cp-1", QuickEntryMatcher.matchCounterparty(counterparties, "jose garcia")?.id)
        assertNull(QuickEntryMatcher.matchCounterparty(counterparties, "Archived Friend"))
    }
}

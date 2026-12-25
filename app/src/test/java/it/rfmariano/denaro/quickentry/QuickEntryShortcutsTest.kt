package it.rfmariano.denaro.quickentry

import it.rfmariano.denaro.data.finance.QuickEntryActionUsage
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickEntryShortcutsTest {
    @Test
    fun usesDefaultOrderWhenNoUsageExists() {
        val expected = listOf(
            QuickEntryAction.EXPENSE,
            QuickEntryAction.INCOME,
            QuickEntryAction.TRANSFER,
            QuickEntryAction.BORROW,
            QuickEntryAction.LEND,
        )
        assertEquals(expected, QuickEntryShortcuts.rankActions(null))
        assertEquals(expected, QuickEntryShortcuts.rankActions(QuickEntryActionUsage()))
    }

    @Test
    fun ranksMostUsedFirstAndPutsLeastUsedFifth() {
        val usage = QuickEntryActionUsage(
            recentExpenseCount = 20,
            recentIncomeCount = 8,
            recentTransferCount = 1,
            recentBorrowCount = 6,
            recentLendCount = 12,
            totalExpenseCount = 20,
            totalIncomeCount = 8,
            totalTransferCount = 1,
            totalBorrowCount = 6,
            totalLendCount = 12,
        )

        assertEquals(
            listOf(
                QuickEntryAction.EXPENSE,
                QuickEntryAction.LEND,
                QuickEntryAction.INCOME,
                QuickEntryAction.BORROW,
                QuickEntryAction.TRANSFER,
            ),
            QuickEntryShortcuts.rankActions(usage),
        )
    }

    @Test
    fun breaksRecentTiesUsingAllTimeCountsThenDefaultPriority() {
        val usage = QuickEntryActionUsage(
            recentExpenseCount = 0,
            recentIncomeCount = 0,
            recentTransferCount = 0,
            recentBorrowCount = 2,
            recentLendCount = 2,
            totalExpenseCount = 10,
            totalIncomeCount = 10,
            totalTransferCount = 1,
            totalBorrowCount = 3,
            totalLendCount = 7,
        )

        assertEquals(
            listOf(
                QuickEntryAction.LEND,
                QuickEntryAction.BORROW,
                QuickEntryAction.EXPENSE,
                QuickEntryAction.INCOME,
                QuickEntryAction.TRANSFER,
            ),
            QuickEntryShortcuts.rankActions(usage),
        )
    }

    @Test
    fun assignsDistinctShortcutIdToEachAction() {
        val ids = QuickEntryAction.entries.map(QuickEntryShortcuts::shortcutId)
        assertEquals(QuickEntryAction.entries.size, ids.toSet().size)
    }
}

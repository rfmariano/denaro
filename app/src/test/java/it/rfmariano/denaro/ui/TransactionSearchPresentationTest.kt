package it.rfmariano.denaro.ui

import it.rfmariano.denaro.data.finance.ActivityItem
import it.rfmariano.denaro.data.finance.ActivityKind
import it.rfmariano.denaro.data.finance.TransactionSearchMatch
import org.junit.Assert.assertEquals
import org.junit.Test

class TransactionSearchPresentationTest {

    @Test
    fun includesParentCategoryWhenParentMatchedAndOffsetsHighlightIndices() {
        val match = TransactionSearchMatch(
            item = ActivityItem(
                id = "1",
                kind = ActivityKind.EXPENSE,
                accountId = "a1",
                counterpartyAccountId = null,
                accountName = "Main",
                counterpartyAccountName = null,
                currency = "EUR",
                amountMinor = 5_00L,
                occurredAt = 100L,
                localDate = "2026-03-01",
                description = "Apples",
                recurringRuleId = null,
                categoryId = "c2",
                categoryParentId = "c1",
                categoryParentName = "Food",
                categoryName = "Groceries",
            ),
            score = 100,
            categoryParentMatchIndices = setOf(0, 1, 2, 3),
        )

        val presentation = buildSearchSupportingPresentation(match)

        assertEquals("Main · Food › Groceries", presentation.text)
        // "Main · " has length 7, so "Food" spans 7..10
        assertEquals(setOf(7, 8, 9, 10), presentation.highlightIndices)
    }

    @Test
    fun offsetsTransferCounterpartyAccountHighlights() {
        val match = TransactionSearchMatch(
            item = ActivityItem(
                id = "2",
                kind = ActivityKind.TRANSFER,
                accountId = "a1",
                counterpartyAccountId = "a2",
                accountName = "Cash",
                counterpartyAccountName = "Savings",
                currency = "EUR",
                amountMinor = 50_00L,
                occurredAt = 100L,
                localDate = "2026-03-01",
                description = null,
                recurringRuleId = null,
            ),
            score = 100,
            counterpartyAccountMatchIndices = setOf(0, 1, 2),
        )

        val presentation = buildSearchSupportingPresentation(match)

        assertEquals("Cash → Savings", presentation.text)
        // "Cash → " has length 7, so "Sav" spans 7..9
        assertEquals(setOf(7, 8, 9), presentation.highlightIndices)
    }
}

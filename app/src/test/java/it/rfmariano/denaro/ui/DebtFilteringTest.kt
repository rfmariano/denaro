package it.rfmariano.denaro.ui

import it.rfmariano.denaro.data.finance.DebtSummary
import it.rfmariano.denaro.data.local.DebtDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DebtFilteringTest {
    private val today = LocalDate.of(2026, 10, 22)

    @Test
    fun filtersByDirectionAndStatus() {
        val debts = listOf(
            debt("a1", "alice", "Alice", DebtDirection.LENT, 100_00L),
            debt("a2", "alice", "Alice", DebtDirection.BORROWED, 40_00L),
            debt("a3", "alice", "Alice", DebtDirection.LENT, 10_00L, repaid = 10_00L),
            debt("b1", "bob", "Bob", DebtDirection.LENT, 25_00L),
        )

        assertEquals(
            listOf("a1", "a2", "b1"),
            filterDebts(debts, null, DebtStatusFilter.OPEN, today).map(DebtSummary::id),
        )
        assertEquals(
            listOf("a1", "b1"),
            filterDebts(
                debts,
                DebtDirection.LENT,
                DebtStatusFilter.OPEN,
                today
            ).map(DebtSummary::id),
        )
        assertEquals(
            listOf("a2"),
            filterDebts(
                debts,
                DebtDirection.BORROWED,
                DebtStatusFilter.OPEN,
                today
            ).map(DebtSummary::id),
        )
        assertEquals(
            listOf("a3"),
            filterDebts(debts, null, DebtStatusFilter.SETTLED, today).map(DebtSummary::id),
        )
        assertTrue(
            filterDebts(
                debts,
                DebtDirection.BORROWED,
                DebtStatusFilter.SETTLED,
                today
            ).isEmpty()
        )
    }

    @Test
    fun filtersByCounterparty() {
        val debts = listOf(
            debt("a1", "alice", "Alice", DebtDirection.LENT, 100_00L),
            debt("a2", "alice", "Alice", DebtDirection.BORROWED, 40_00L),
            debt("b1", "bob", "Bob", DebtDirection.LENT, 25_00L),
        )

        assertEquals(
            listOf("a1", "a2"),
            filterDebts(debts, null, DebtStatusFilter.OPEN, today, "alice").map(DebtSummary::id),
        )
        assertEquals(
            listOf("b1"),
            filterDebts(debts, null, DebtStatusFilter.OPEN, today, "bob").map(DebtSummary::id),
        )
    }

    @Test
    fun sortsOverdueDebtsFirst() {
        val debts = listOf(
            debt("no-due-old", "alice", "Alice", DebtDirection.LENT, 100_00L, openedAt = 1_000L),
            debt(
                "upcoming",
                "carol",
                "Carol",
                DebtDirection.LENT,
                50_00L,
                dueDate = "2026-10-25",
                openedAt = 500L,
            ),
            debt("no-due-new", "dave", "Dave", DebtDirection.LENT, 75_00L, openedAt = 2_000L),
            debt(
                "overdue",
                "bob",
                "Bob",
                DebtDirection.LENT,
                100_00L,
                dueDate = "2026-10-20",
                openedAt = 100L,
            ),
        )

        assertEquals(
            listOf("overdue", "upcoming", "no-due-new", "no-due-old"),
            filterDebts(debts, null, DebtStatusFilter.OPEN, today).map(DebtSummary::id),
        )
    }

    @Test
    fun filterOptionsAreDistinctAndSortedByName() {
        val debts = listOf(
            debt("b1", "bob", "bob", DebtDirection.LENT, 25_00L),
            debt("a1", "alice", "Alice", DebtDirection.LENT, 100_00L),
            debt("b2", "bob", "Bob", DebtDirection.BORROWED, 10_00L),
        )

        assertEquals(
            listOf(
                CounterpartyFilterOption("alice", "Alice"),
                CounterpartyFilterOption("bob", "bob"),
            ),
            counterpartyFilterOptions(debts),
        )
    }

    @Test
    fun computesPerCurrencyNetTotalsForCounterpartyExcludingSettledDebts() {
        val debts = listOf(
            debt("a1", "alice", "Alice", DebtDirection.LENT, 120_00L, currency = "EUR"),
            debt("a2", "alice", "Alice", DebtDirection.BORROWED, 40_00L, currency = "EUR"),
            debt(
                "a3",
                "alice",
                "Alice",
                DebtDirection.BORROWED,
                50_00L,
                repaid = 50_00L,
                currency = "EUR"
            ),
            debt("a4", "alice", "Alice", DebtDirection.BORROWED, 75_00L, currency = "USD"),
            debt("a5", "alice", "Alice", DebtDirection.LENT, 25_00L, currency = "USD"),
            debt("b1", "bob", "Bob", DebtDirection.LENT, 30_00L, currency = "EUR"),
            debt("b2", "bob", "Bob", DebtDirection.BORROWED, 30_00L, currency = "EUR"),
        )

        val aliceTotals = debtCurrencyTotals(debts, counterpartyId = "alice")
        assertEquals(
            listOf(
                DebtCurrencyTotals("EUR", 2, youOweMinor = 40_00L, owedToYouMinor = 120_00L),
                DebtCurrencyTotals("USD", 2, youOweMinor = 75_00L, owedToYouMinor = 25_00L),
            ),
            aliceTotals,
        )
        assertEquals(80_00L, aliceTotals[0].netMinor)
        assertTrue(aliceTotals[0].hasBothDirections)
        assertEquals(-50_00L, aliceTotals[1].netMinor)
        assertTrue(aliceTotals[1].hasBothDirections)

        val bobTotals = debtCurrencyTotals(debts, counterpartyId = "bob")
        assertEquals(1, bobTotals.size)
        assertEquals(0L, bobTotals.single().netMinor)
        assertTrue(bobTotals.single().hasBothDirections)
    }

    private fun debt(
        id: String,
        counterpartyId: String,
        counterpartyName: String,
        direction: DebtDirection,
        principalMinor: Long,
        repaid: Long = 0L,
        currency: String = "USD",
        dueDate: String? = null,
        openedAt: Long = 0L,
    ) = DebtSummary(
        id = id,
        counterpartyId = counterpartyId,
        counterpartyName = counterpartyName,
        accountId = "account",
        accountName = "Account",
        direction = direction,
        principalMinor = principalMinor,
        repaidMinor = repaid,
        currency = currency,
        openedAt = openedAt,
        localDate = "2026-01-01",
        dueDate = dueDate,
        note = null,
        fractionDigits = 2,
    )
}

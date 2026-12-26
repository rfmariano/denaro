package it.rfmariano.denaro.data.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TransactionFuzzyFinderTest {

    @Test
    fun ranksExactPrefixWordStartAndSubsequenceInOrder() {
        val items = listOf(
            item(id = "subseq", description = "Star Bus Tickets", occurredAt = 400),
            item(id = "mid", description = "My Starbucks Card", occurredAt = 300),
            item(id = "prefix", description = "Starbucks Coffee", occurredAt = 200),
            item(id = "exact", description = "Starbucks", occurredAt = 100),
        )

        val results = fuzzySearchTransactions(items, "starbucks")

        assertEquals(
            listOf("exact", "prefix", "mid", "subseq"),
            results.map { it.item.id },
        )
    }

    @Test
    fun matchesFzfStyleSubsequencesAndAcronyms() {
        val items = listOf(
            item(id = "starbucks", description = "Starbucks Coffee"),
            item(id = "fee", description = "Monthly Fee"),
            item(id = "card", description = "Credit Card Payment"),
            item(id = "other", description = "Electric Bill"),
        )

        val starbucksResults = fuzzySearchTransactions(items, "strbks")
        assertEquals(listOf("starbucks"), starbucksResults.map { it.item.id })
        assertEquals(
            setOf(0, 1, 3, 4, 7, 8),
            starbucksResults.single().descriptionMatchIndices,
        )

        val acronymTwo = fuzzySearchTransactions(items, "mf")
        assertEquals(listOf("fee"), acronymTwo.map { it.item.id })
        assertEquals(setOf(0, 8), acronymTwo.single().descriptionMatchIndices)

        val acronymThree = fuzzySearchTransactions(items, "ccp")
        assertEquals(listOf("card"), acronymThree.map { it.item.id })
        assertEquals(setOf(0, 7, 12), acronymThree.single().descriptionMatchIndices)
    }

    @Test
    fun rejectsNoisyScatteredMatches() {
        val items = listOf(
            item(id = "noise", description = "Credit card payment"),
            item(id = "real", description = "Cat food"),
        )

        val results = fuzzySearchTransactions(items, "cat")
        assertEquals(listOf("real"), results.map { it.item.id })
    }

    @Test
    fun toleratesTyposTranspositionsExtraAndSubstitutedCharacters() {
        val items = listOf(
            item(id = "restaurant", description = "Italian Restaurant"),
            item(id = "coffee", description = "Morning Coffee"),
            item(id = "supermarket", description = "Supermarket Run"),
        )

        // Transposition ("ua" <-> "au")
        assertEquals(
            listOf("restaurant"),
            fuzzySearchTransactions(items, "restuarant").map { it.item.id },
        )
        // Mid-typing transposition prefix
        assertEquals(
            listOf("restaurant"),
            fuzzySearchTransactions(items, "restuar").map { it.item.id },
        )
        // Mid-typing extra letter
        assertEquals(
            listOf("restaurant"),
            fuzzySearchTransactions(items, "restauur").map { it.item.id },
        )
        // Extra / substituted character
        assertEquals(
            listOf("coffee"),
            fuzzySearchTransactions(items, "cofffe").map { it.item.id },
        )
        assertEquals(
            listOf("coffee"),
            fuzzySearchTransactions(items, "coffi").map { it.item.id },
        )
        // Transposition in long word
        assertEquals(
            listOf("supermarket"),
            fuzzySearchTransactions(items, "supremarket").map { it.item.id },
        )
    }

    @Test
    fun matchesDiacriticsInsensitivelyAndMapsHighlightIndicesBackToOriginal() {
        val items = listOf(
            item(id = "cafe", description = "Café Milano"),
            item(id = "resume", description = "Crème Brûlée"),
        )

        val cafeMatch = fuzzySearchTransactions(items, "cafe").single()
        assertEquals("cafe", cafeMatch.item.id)
        assertEquals(setOf(0, 1, 2, 3), cafeMatch.descriptionMatchIndices)

        val cremeMatch = fuzzySearchTransactions(items, "creme brulee").single()
        assertEquals("resume", cremeMatch.item.id)
        assertTrue(cremeMatch.descriptionMatchIndices.containsAll(setOf(0, 1, 2, 3, 4)))
    }

    @Test
    fun supportsMultiTokenQueriesAcrossFieldsInAnyOrder() {
        val items = listOf(
            item(
                id = "match",
                description = "Espresso",
                accountName = "Cash Wallet",
                categoryName = "Coffee",
                categoryParentName = "Food",
                amountMinor = 4_50L,
                localDate = "2026-03-14",
            ),
            item(
                id = "wrong-account",
                description = "Espresso",
                accountName = "Bank",
                categoryName = "Coffee",
                categoryParentName = "Food",
                amountMinor = 4_50L,
                localDate = "2026-03-14",
            ),
            item(
                id = "wrong-amount",
                description = "Espresso",
                accountName = "Cash Wallet",
                categoryName = "Coffee",
                categoryParentName = "Food",
                amountMinor = 9_00L,
                localDate = "2026-03-14",
            ),
        )

        val results = fuzzySearchTransactions(items, "4,50 cash esp")
        assertEquals(listOf("match"), results.map { it.item.id })
        assertTrue(results.single().descriptionMatchIndices.isNotEmpty())
        assertTrue(results.single().accountMatchIndices.isNotEmpty())
    }

    @Test
    fun matchesParentCategoryNameAndTransferCounterpartyAccount() {
        val items = listOf(
            item(
                id = "grocery",
                description = "Milk and bread",
                categoryName = "Groceries",
                categoryParentName = "Food",
            ),
            item(
                id = "transfer",
                kind = ActivityKind.TRANSFER,
                description = null,
                accountName = "Checking",
                counterpartyAccountName = "Emergency Savings",
            ),
        )

        val foodMatch = fuzzySearchTransactions(items, "food").single()
        assertEquals("grocery", foodMatch.item.id)
        assertEquals(setOf(0, 1, 2, 3), foodMatch.categoryParentMatchIndices)

        val savingsMatch = fuzzySearchTransactions(items, "sav").single()
        assertEquals("transfer", savingsMatch.item.id)
        assertTrue(savingsMatch.counterpartyAccountMatchIndices.isNotEmpty())

        val transferKindMatch = fuzzySearchTransactions(items, "trans").single()
        assertEquals("transfer", transferKindMatch.item.id)
        assertTrue(transferKindMatch.kindLabelMatchIndices.isNotEmpty())
    }

    @Test
    fun matchesAmountsWithoutCurrencyPrefixFloodOrDigitSubsequenceNoise() {
        val items = listOf(
            item(id = "exact", description = "Lunch", amountMinor = 12_50L, currency = "EUR"),
            item(id = "whole", description = "Bus", amountMinor = 12_00L, currency = "EUR"),
            item(id = "noise", description = "Rent", amountMinor = 100_05L, currency = "EUR"),
            item(id = "eurospin", description = "Eurospin", amountMinor = 40_00L, currency = "EUR"),
        )

        // Decimal with comma, dot, or currency symbol
        assertEquals(
            listOf("exact"),
            fuzzySearchTransactions(items, "12,50").map { it.item.id },
        )
        assertEquals(
            listOf("exact"),
            fuzzySearchTransactions(items, "€12.5").map { it.item.id },
        )

        // "15" should NOT match 100.05 via digit subsequence
        assertTrue(fuzzySearchTransactions(items, "15").isEmpty())

        // "eu" should match "Eurospin", NOT every EUR transaction
        assertEquals(
            listOf("eurospin"),
            fuzzySearchTransactions(items, "eu").map { it.item.id },
        )

        // Exact 3-letter currency code "eur" matches all EUR items
        assertEquals(4, fuzzySearchTransactions(items, "eur").size)
    }

    @Test
    fun matchesThousandsFormattedAmounts() {
        val items = listOf(
            item(id = "grouped-decimal", description = "Laptop", amountMinor = 1_234_50L, currency = "EUR"),
            item(id = "grouped-whole", description = "Rent", amountMinor = 1_234_00L, currency = "EUR"),
            item(id = "other", description = "Coffee", amountMinor = 3_50L, currency = "EUR"),
        )

        assertEquals(
            listOf("grouped-decimal"),
            fuzzySearchTransactions(items, "1,234.50").map { it.item.id },
        )
        assertEquals(
            listOf("grouped-decimal"),
            fuzzySearchTransactions(items, "1.234,50").map { it.item.id },
        )
        assertEquals(
            listOf("grouped-decimal"),
            fuzzySearchTransactions(items, "€1.234,50").map { it.item.id },
        )
        assertEquals(
            setOf("grouped-whole", "grouped-decimal"),
            fuzzySearchTransactions(items, "1,234").map { it.item.id }.toSet(),
        )
        assertEquals(
            setOf("grouped-whole", "grouped-decimal"),
            fuzzySearchTransactions(items, "1.234").map { it.item.id }.toSet(),
        )
    }

    @Test
    fun matchesIsoDatesAndLocalizedMonthNamesWithoutNoise() {
        val items = listOf(
            item(id = "mar", description = "Train", localDate = "2026-03-14", occurredAt = 200),
            item(id = "oct", description = "Flight", localDate = "2026-10-02", occurredAt = 100),
        )

        assertEquals(
            listOf("mar"),
            fuzzySearchTransactions(items, "2026-03").map { it.item.id },
        )
        assertEquals(
            listOf("mar"),
            fuzzySearchTransactions(items, "03-14").map { it.item.id },
        )
        assertEquals(
            listOf("mar", "oct"),
            fuzzySearchTransactions(items, "2026").map { it.item.id },
        )
        // Bare 2-digit numbers like "20" or "26" must not match "2026-..." dates
        assertTrue(fuzzySearchTransactions(items, "20").isEmpty())
        assertTrue(fuzzySearchTransactions(items, "26").isEmpty())
        assertEquals(
            listOf("mar"),
            fuzzySearchTransactions(items, "march", locale = Locale.ENGLISH).map { it.item.id },
        )
        assertEquals(
            listOf("mar"),
            fuzzySearchTransactions(items, "marzo", locale = Locale.ITALIAN).map { it.item.id },
        )
        assertEquals(
            listOf("oct"),
            fuzzySearchTransactions(items, "oct", locale = Locale.ENGLISH).map { it.item.id },
        )
        // "car" must NOT typo-match month "mar"
        assertTrue(fuzzySearchTransactions(items, "car", locale = Locale.ENGLISH).isEmpty())
    }

    @Test
    fun filtersByKindAndBreaksScoreTiesByRecency() {
        val items = listOf(
            item(
                id = "older",
                kind = ActivityKind.EXPENSE,
                description = "Coffee",
                occurredAt = 100
            ),
            item(
                id = "newer",
                kind = ActivityKind.EXPENSE,
                description = "Coffee",
                occurredAt = 300
            ),
            item(
                id = "income",
                kind = ActivityKind.INCOME,
                description = "Coffee refund",
                occurredAt = 400
            ),
        )

        val expenses = fuzzySearchTransactions(
            items = items,
            query = "coffee",
            kindFilter = ActivityKind.EXPENSE,
        )
        assertEquals(listOf("newer", "older"), expenses.map { it.item.id })

        val blankWithFilter = fuzzySearchTransactions(
            items = items,
            query = "   ",
            kindFilter = ActivityKind.INCOME,
        )
        assertEquals(listOf("income"), blankWithFilter.map { it.item.id })
    }

    @Test
    fun searchIndexSupportsDirectSearchAcrossBuiltItems() {
        val items = listOf(
            item(id = "tx-1", description = "Grocery Store #1", amountMinor = 100L, occurredAt = 1L),
            item(
                id = "tx-2",
                description = "Starbucks Reserve Milano",
                amountMinor = 200L,
                occurredAt = 2L,
            ),
            item(id = "tx-3", description = "Grocery Store #2", amountMinor = 300L, occurredAt = 3L),
        )
        val index = TransactionSearchIndex.build(items)

        val results = index.search("strbks mil")

        assertEquals(3, index.totalCount)
        assertFalse(results.isEmpty())
        assertEquals("tx-2", results.single().item.id)
    }

    private fun fuzzySearchTransactions(
        items: List<ActivityItem>,
        query: String,
        kindFilter: ActivityKind? = null,
        accountIdFilter: String? = null,
        kindLabels: Map<ActivityKind, String> = mapOf(
            ActivityKind.INCOME to "Income",
            ActivityKind.EXPENSE to "Expense",
            ActivityKind.TRANSFER to "Transfer",
            ActivityKind.ADJUSTMENT to "Balance adjustment",
        ),
        locale: Locale = Locale.getDefault(),
    ): List<TransactionSearchMatch> =
        TransactionSearchIndex.build(items, kindLabels, locale)
            .search(query, kindFilter, accountIdFilter)

    private fun item(
        id: String,
        kind: ActivityKind = ActivityKind.EXPENSE,
        accountName: String = "Checking",
        counterpartyAccountName: String? = null,
        currency: String = "EUR",
        amountMinor: Long = 10_00L,
        occurredAt: Long = 1_000L,
        localDate: String = "2026-01-15",
        description: String? = null,
        categoryName: String? = null,
        categoryParentName: String? = null,
    ) = ActivityItem(
        id = id,
        kind = kind,
        accountId = "acc-1",
        counterpartyAccountId = counterpartyAccountName?.let { "acc-2" },
        accountName = accountName,
        counterpartyAccountName = counterpartyAccountName,
        currency = currency,
        amountMinor = amountMinor,
        occurredAt = occurredAt,
        localDate = localDate,
        description = description,
        recurringRuleId = null,
        categoryId = categoryName?.let { "cat-1" },
        categoryParentId = categoryParentName?.let { "cat-parent" },
        categoryParentName = categoryParentName,
        categoryName = categoryName,
    )
}

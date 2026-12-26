package it.rfmariano.denaro.data.migration

import it.rfmariano.denaro.data.local.RecurrenceFrequency
import it.rfmariano.denaro.data.local.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class LegacyTransformerTest {
    private val transformer = LegacyTransformer(
        zoneId = ZoneOffset.UTC,
        idGenerator = { timestamp -> "generated-$timestamp" },
    )

    @Test
    fun convertsSignedAmountsAndPreservesBalances() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(bucket("cash", openingBalance = 1_000)),
                transactions = listOf(
                    transaction("salary", "cash", amount = 2_500, date = 1_000),
                    transaction("lunch", "cash", amount = -750, date = 2_000),
                ),
            ),
        )

        assertEquals(
            listOf(TransactionType.INCOME, TransactionType.EXPENSE),
            result.transactions.map { it.type },
        )
        assertEquals(listOf(2_500L, 750L), result.transactions.map { it.amountMinor })
        assertEquals(2_750L, result.expectedBalances.getValue("cash"))
        assertEquals(2, result.accounts.single().fractionDigits)
    }

    @Test
    fun convertsOnlyUniqueSameCurrencyTransferPair() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(bucket("checking"), bucket("cash")),
                transactions = listOf(
                    transaction(
                        id = "out",
                        bucketId = "checking",
                        amount = -500,
                        date = 10_000,
                        description = "ATM",
                    ),
                    transaction(
                        id = "in",
                        bucketId = "cash",
                        amount = 500,
                        date = 10_500,
                        description = " atm ",
                    ),
                ),
            ),
        )

        assertTrue(result.transactions.isEmpty())
        assertEquals(1, result.transfers.size)
        with(result.transfers.single()) {
            assertEquals("checking", fromAccountId)
            assertEquals("cash", toAccountId)
            assertEquals(500L, amountMinor)
            assertEquals("ATM", description)
        }
        assertEquals(-500L, result.expectedBalances.getValue("checking"))
        assertEquals(500L, result.expectedBalances.getValue("cash"))
    }

    @Test
    fun leavesAmbiguousTransferCandidatesAsTransactions() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(bucket("checking"), bucket("cash"), bucket("savings")),
                transactions = listOf(
                    transaction("out", "checking", -500, 10_000),
                    transaction("in-cash", "cash", 500, 10_100),
                    transaction("in-savings", "savings", 500, 10_200),
                ),
            ),
        )

        assertTrue(result.transfers.isEmpty())
        assertEquals(3, result.transactions.size)
    }

    @Test
    fun convertsYenBucketToNaturalScaleZero() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(
                    LegacyBucket(
                        id = "yen",
                        title = "Yen wallet",
                        description = null,
                        initialBalanceMinor = 12_345,
                        currency = "JPY",
                        createdAt = 0,
                    ),
                ),
                transactions = listOf(
                    transaction("lunch", "yen", amount = -150, date = 2_000),
                ),
            ),
        )

        assertEquals(0, result.accounts.single().fractionDigits)
        assertEquals(123L, result.accounts.single().openingBalanceMinor)
        assertEquals(1L, result.transactions.single().amountMinor)
        assertEquals(122L, result.expectedBalances.getValue("yen"))
    }

    @Test
    fun convertsDinarBucketToNaturalScaleThree() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(
                    LegacyBucket(
                        id = "dinar",
                        title = "Dinar wallet",
                        description = null,
                        initialBalanceMinor = 100,
                        currency = "KWD",
                        createdAt = 0,
                    ),
                ),
                transactions = listOf(
                    transaction("groceries", "dinar", amount = -250, date = 2_000),
                ),
            ),
        )

        assertEquals(3, result.accounts.single().fractionDigits)
        assertEquals(1_000L, result.accounts.single().openingBalanceMinor)
        assertEquals(2_500L, result.transactions.single().amountMinor)
        assertEquals(-1_500L, result.expectedBalances.getValue("dinar"))
    }

    @Test
    fun scalesRecurringRuleAmountsToCurrencyNaturalScale() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(
                    bucket("yen", openingBalance = 10_000, currency = "JPY"),
                    bucket("dinar", openingBalance = 100, currency = "KWD"),
                ),
                transactions = listOf(
                    transaction(
                        id = "yen-rent",
                        bucketId = "yen",
                        amount = -1_550,
                        date = 1_000,
                        intervalValue = 1,
                        intervalUnit = "months",
                    ),
                    transaction(
                        id = "yen-sub-unit",
                        bucketId = "yen",
                        amount = -50,
                        date = 2_000,
                        intervalValue = 1,
                        intervalUnit = "months",
                    ),
                    transaction(
                        id = "dinar-rent",
                        bucketId = "dinar",
                        amount = -250,
                        date = 3_000,
                        intervalValue = 1,
                        intervalUnit = "months",
                    ),
                ),
            ),
        )

        val rulesByAccount = result.recurringRules.associateBy { it.accountId }
        assertEquals(2, rulesByAccount.size)
        assertEquals(15L, rulesByAccount.getValue("yen").amountMinor)
        assertEquals(2_500L, rulesByAccount.getValue("dinar").amountMinor)
        assertTrue(result.transactions.none { it.id == "yen-sub-unit" })
        assertEquals(
            listOf(
                "Recurring rule yen-sub-unit was disabled because its amount rounded to zero",
                "Transaction yen-sub-unit was skipped because its amount rounded to zero",
            ),
            result.warnings,
        )
        assertEquals(85L, result.expectedBalances.getValue("yen"))
        assertEquals(-1_500L, result.expectedBalances.getValue("dinar"))
    }

    @Test
    fun clampsMonthlyRecurrenceToEndOfMonth() {
        val startedAt = LocalDateTime.of(2024, 1, 31, 12, 30)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
        val result = transformer.transform(
            snapshot(
                buckets = listOf(bucket("cash")),
                transactions = listOf(
                    transaction(
                        id = "monthly",
                        bucketId = "cash",
                        amount = -100,
                        date = startedAt,
                        intervalValue = 1,
                        intervalUnit = "months",
                        dayOfMonth = 31,
                    ),
                ),
            ),
        )

        val rule = result.recurringRules.single()
        assertEquals(RecurrenceFrequency.MONTHLY, rule.frequency)
        assertEquals(
            LocalDateTime.of(2024, 2, 29, 12, 30).toInstant(ZoneOffset.UTC).toEpochMilli(),
            rule.nextOccurrenceAt,
        )
        assertEquals(rule.id, result.transactions.single().recurringRuleId)
    }

    @Test
    fun disablesDevelopmentOnlySecondsRecurrence() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(bucket("cash")),
                transactions = listOf(
                    transaction(
                        id = "debug-rule",
                        bucketId = "cash",
                        amount = -100,
                        date = 1_000,
                        intervalValue = 5,
                        intervalUnit = "seconds",
                    ),
                ),
            ),
        )

        assertTrue(result.recurringRules.isEmpty())
        assertNull(result.transactions.single().recurringRuleId)
        assertEquals(
            listOf("Second-based recurrence debug-rule was disabled"),
            result.warnings,
        )
    }

    @Test
    fun skipsZeroAmountYenTransactionAndTransferWithWarningsAndConsistentBalances() {
        val result = transformer.transform(
            snapshot(
                buckets = listOf(
                    bucket("yen-a", openingBalance = 10_000, currency = "JPY"),
                    bucket("yen-b", openingBalance = 5_000, currency = "JPY"),
                ),
                transactions = listOf(
                    transaction("small-tx", "yen-a", amount = -50, date = 1_000),
                    transaction("real-tx", "yen-a", amount = -200, date = 2_000),
                    transaction("xfer-out", "yen-a", amount = -50, date = 5_000, description = "move"),
                    transaction("xfer-in", "yen-b", amount = 50, date = 5_200, description = "move"),
                ),
            ),
        )

        assertEquals(listOf("real-tx"), result.transactions.map { it.id })
        assertTrue(result.transfers.isEmpty())
        assertEquals(98L, result.expectedBalances.getValue("yen-a"))
        assertEquals(50L, result.expectedBalances.getValue("yen-b"))
        assertEquals(
            listOf(
                "Transaction small-tx was skipped because its amount rounded to zero",
                "Transfer xfer-out was skipped because its amount rounded to zero",
            ),
            result.warnings,
        )
    }

    @Test
    fun rejectsNonIsoThreeLetterCurrencyCode() {
        val error = runCatching {
            transformer.transform(
                snapshot(
                    buckets = listOf(bucket("fake", currency = "ZZZ")),
                    transactions = emptyList(),
                ),
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun clampsOutOfRangeDayOfMonthAndMonthWithWarnings() {
        val startedAt = LocalDateTime.of(2024, 6, 15, 10, 0)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
        val result = transformer.transform(
            snapshot(
                buckets = listOf(bucket("cash")),
                transactions = listOf(
                    transaction(
                        id = "low-anchors",
                        bucketId = "cash",
                        amount = -100,
                        date = startedAt,
                        intervalValue = 1,
                        intervalUnit = "years",
                        dayOfMonth = 0,
                        month = 0,
                    ),
                    transaction(
                        id = "high-anchors",
                        bucketId = "cash",
                        amount = -100,
                        date = startedAt + 1_000,
                        intervalValue = 1,
                        intervalUnit = "years",
                        dayOfMonth = 40,
                        month = 15,
                    ),
                ),
            ),
        )

        val rules = result.recurringRules.sortedBy { it.startAt }
        assertEquals(2, rules.size)
        assertEquals(1, rules[0].anchorDay)
        assertEquals(1, rules[0].anchorMonth)
        assertEquals(31, rules[1].anchorDay)
        assertEquals(12, rules[1].anchorMonth)
        assertEquals(4, result.warnings.size)
    }

    private fun snapshot(
        buckets: List<LegacyBucket>,
        transactions: List<LegacyTransaction>,
    ) = LegacySnapshot(buckets, transactions)

    private fun bucket(
        id: String,
        openingBalance: Long = 0,
        currency: String = "EUR",
    ) = LegacyBucket(
        id = id,
        title = id,
        description = null,
        initialBalanceMinor = openingBalance,
        currency = currency,
        createdAt = 0,
    )

    private fun transaction(
        id: String,
        bucketId: String,
        amount: Long,
        date: Long,
        description: String? = null,
        intervalValue: Int? = null,
        intervalUnit: String? = null,
        dayOfMonth: Int? = null,
        month: Int? = null,
    ) = LegacyTransaction(
        id = id,
        bucketId = bucketId,
        amountMinor = amount,
        description = description,
        date = date,
        intervalValue = intervalValue,
        intervalUnit = intervalUnit,
        dayOfMonth = dayOfMonth,
        month = month,
    )
}

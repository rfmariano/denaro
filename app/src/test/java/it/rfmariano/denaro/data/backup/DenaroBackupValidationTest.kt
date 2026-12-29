package it.rfmariano.denaro.data.backup

import it.rfmariano.denaro.data.finance.RecurrenceCalculator
import it.rfmariano.denaro.data.local.DebtDirection
import it.rfmariano.denaro.data.local.RecurrenceFrequency
import it.rfmariano.denaro.data.local.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DenaroBackupValidationTest {
    private val nowMillis = Instant.parse("2026-08-15T12:00:00Z").toEpochMilli()

    @Test
    fun rejectsAccountTransactionBalanceOverflow() {
        val payload = basePayload(
            transactions = listOf(
                transaction(id = "t1", amountMinor = Long.MAX_VALUE),
                transaction(id = "t2", amountMinor = Long.MAX_VALUE),
            ),
        )

        assertInvalidBackup { validateAndUpgradeBackupPayload(payload, nowMillis) }
    }

    @Test
    fun rejectsDashboardCrossAccountMonthlyOverflow() {
        val payload = basePayload(
            accounts = listOf(
                account(id = "a1", currency = "EUR"),
                account(id = "a2", currency = "EUR"),
            ),
            transactions = listOf(
                transaction(id = "t1", accountId = "a1", amountMinor = Long.MAX_VALUE, localDate = "2026-08-01"),
                transaction(id = "t2", accountId = "a2", amountMinor = Long.MAX_VALUE, localDate = "2026-08-02"),
            ),
        )

        assertInvalidBackup { validateAndUpgradeBackupPayload(payload, nowMillis) }
    }

    @Test
    fun rejectsMinLongOpeningBalanceAndBalanceAdjustment() {
        val minOpening = basePayload(
            accounts = listOf(account(id = "a1", openingBalanceMinor = Long.MIN_VALUE)),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(minOpening, nowMillis) }

        val minAdjustment = basePayload(
            balanceAdjustments = listOf(adjustment(id = "b1", deltaMinor = Long.MIN_VALUE)),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(minAdjustment, nowMillis) }
    }

    @Test
    fun rejectsDailyRecurringRuleAmplificationBombFromEpochZero() {
        val payload = basePayload(
            recurringRules = listOf(
                recurringRule(
                    id = "r1",
                    frequency = RecurrenceFrequency.DAILY,
                    intervalCount = 1,
                    startAt = 0L,
                    nextOccurrenceAt = 0L,
                ),
            ),
        )

        assertInvalidBackup { validateAndUpgradeBackupPayload(payload, nowMillis) }
    }

    @Test
    fun rejectsRecurringRuleInvalidIntervalAndOutOfBoundsNextOccurrence() {
        val intMaxInterval = basePayload(
            recurringRules = listOf(
                recurringRule(
                    id = "r1",
                    frequency = RecurrenceFrequency.YEARLY,
                    intervalCount = Int.MAX_VALUE,
                    anchorDay = 1,
                    anchorMonth = 1,
                    nextOccurrenceAt = nowMillis + 86_400_000L,
                ),
            ),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(intMaxInterval, nowMillis) }

        val pastMaxDate = basePayload(
            recurringRules = listOf(
                recurringRule(
                    id = "r2",
                    frequency = RecurrenceFrequency.DAILY,
                    intervalCount = 1,
                    nextOccurrenceAt = RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS + 1L,
                ),
            ),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(pastMaxDate, nowMillis) }
    }

    @Test
    fun rejectsV1YenAmountTruncatingToZeroAndKwdOverflowDuringUpgrade() {
        val v1ZeroYen = basePayload(
            schemaVersion = 1,
            accounts = listOf(account(id = "a1", currency = "JPY", fractionDigits = null)),
            transactions = listOf(transaction(id = "t1", accountId = "a1", amountMinor = 50L)),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(v1ZeroYen, nowMillis) }

        val v1KwdOverflow = basePayload(
            schemaVersion = 1,
            accounts = listOf(account(id = "a1", currency = "KWD", fractionDigits = null)),
            transactions = listOf(transaction(id = "t1", accountId = "a1", amountMinor = Long.MAX_VALUE)),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(v1KwdOverflow, nowMillis) }
    }

    @Test
    fun rejectsDuplicateNonNullRuleOccurrenceKey() {
        val payload = basePayload(
            recurringRules = listOf(
                recurringRule(
                    id = "r1",
                    frequency = RecurrenceFrequency.MONTHLY,
                    anchorDay = 10,
                    nextOccurrenceAt = nowMillis + 86_400_000L,
                ),
            ),
            transactions = listOf(
                transaction(id = "t1", recurringRuleId = "r1", occurrenceKey = "2026-08"),
                transaction(id = "t2", recurringRuleId = "r1", occurrenceKey = "2026-08"),
            ),
        )

        assertInvalidBackup { validateAndUpgradeBackupPayload(payload, nowMillis) }
    }

    @Test
    fun validatesEnvelopeVersionBounds() {
        assertInvalidBackup {
            validateBackupHeader(BackupHeader(envelopeVersion = 0, protection = BackupProtection.NONE.name))
        }
        assertInvalidBackup {
            validateBackupHeader(BackupHeader(envelopeVersion = -1, protection = BackupProtection.NONE.name))
        }
        val newerError = runCatching {
            validateBackupHeader(BackupHeader(envelopeVersion = 2, protection = BackupProtection.NONE.name))
        }.exceptionOrNull()
        assertTrue(newerError is BackupException.UnsupportedVersion)
        assertEquals(
            BackupProtection.NONE,
            validateBackupHeader(BackupHeader(envelopeVersion = 1, protection = BackupProtection.NONE.name)),
        )
    }

    @Test
    fun rejectsActiveRecurringRuleOnArchivedAccountZeroSavingsTargetAndZeroDelta() {
        val archivedRulePayload = basePayload(
            accounts = listOf(account(id = "a1", archivedAt = 1_000L)),
            recurringRules = listOf(
                recurringRule(
                    id = "r1",
                    accountId = "a1",
                    isActive = true,
                    nextOccurrenceAt = nowMillis + 86_400_000L,
                ),
            ),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(archivedRulePayload, nowMillis) }

        val inactiveArchivedRulePayload = basePayload(
            accounts = listOf(account(id = "a1", archivedAt = 1_000L)),
            recurringRules = listOf(
                recurringRule(
                    id = "r1",
                    accountId = "a1",
                    isActive = false,
                    nextOccurrenceAt = nowMillis + 86_400_000L,
                ),
            ),
        )
        assertEquals(
            PAYLOAD_VERSION,
            validateAndUpgradeBackupPayload(inactiveArchivedRulePayload, nowMillis).schemaVersion,
        )

        val zeroTarget = basePayload(
            accounts = listOf(account(id = "a1", isSavings = true, savingsTargetMinor = 0L)),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(zeroTarget, nowMillis) }

        val zeroDelta = basePayload(
            balanceAdjustments = listOf(adjustment(id = "b1", deltaMinor = 0L)),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(zeroDelta, nowMillis) }
    }

    private fun assertInvalidBackup(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected BackupException.InvalidBackup but got $error", error is BackupException.InvalidBackup)
    }

    @Test
    fun rejectsDueRecurringRuleWhoseMaterializedOccurrencesOverflowBalance() {
        val nowMillis = 1_700_000_000_000L
        val payload = basePayload(
            accounts = listOf(account(id = "a1", openingBalanceMinor = 0L)),
            transactions = listOf(
                transaction(
                    id = "t1",
                    accountId = "a1",
                    amountMinor = Long.MAX_VALUE,
                    type = TransactionType.INCOME,
                ),
            ),
            recurringRules = listOf(
                recurringRule(
                    id = "r1",
                    accountId = "a1",
                    frequency = RecurrenceFrequency.DAILY,
                    intervalCount = 1,
                    startAt = nowMillis - 86_400_000L,
                    nextOccurrenceAt = nowMillis - 86_400_000L,
                    isActive = true,
                ).copy(
                    amountMinor = 1L,
                    transactionType = TransactionType.INCOME.name,
                ),
            ),
        )

        val error = runCatching { validateAndUpgradeBackupPayload(payload, nowMillis = nowMillis) }
            .exceptionOrNull()
        assertTrue(
            "Expected BackupException.InvalidBackup for due rule overflow, got $error",
            error is BackupException.InvalidBackup,
        )
    }

    @Test
    fun acceptsAccountlessDebtAndValidatesItsRepaymentsAndCurrency() {
        val valid = basePayload(
            accounts = listOf(account(id = "a1", currency = "EUR", openingBalanceMinor = 0L)),
            counterparties = listOf(counterparty(id = "p1")),
            debts = listOf(
                debt(
                    id = "d1",
                    counterpartyId = "p1",
                    accountId = null,
                    direction = DebtDirection.LENT,
                    principalMinor = Long.MAX_VALUE,
                    currency = "EUR",
                ),
            ),
            debtRepayments = listOf(
                debtRepayment(
                    id = "r1",
                    debtId = "d1",
                    accountId = "a1",
                    amountMinor = 5_000L,
                ),
            ),
        )
        val upgraded = validateAndUpgradeBackupPayload(valid, nowMillis)
        assertEquals(null, upgraded.debts.single().accountId)

        val invalidCurrency = valid.copy(
            debts = listOf(valid.debts.single().copy(currency = "INVALID")),
            debtRepayments = emptyList(),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(invalidCurrency, nowMillis) }

        val mismatchedRepayment = valid.copy(
            accounts = listOf(account(id = "a1", currency = "USD")),
        )
        assertInvalidBackup { validateAndUpgradeBackupPayload(mismatchedRepayment, nowMillis) }
    }

    private fun basePayload(
        schemaVersion: Int = PAYLOAD_VERSION,
        accounts: List<BackupAccount> = listOf(account(id = "a1")),
        recurringRules: List<BackupRecurringRule> = emptyList(),
        transactions: List<BackupTransaction> = emptyList(),
        balanceAdjustments: List<BackupBalanceAdjustment> = emptyList(),
        counterparties: List<BackupCounterparty> = emptyList(),
        debts: List<BackupDebt> = emptyList(),
        debtRepayments: List<BackupDebtRepayment> = emptyList(),
    ) = BackupPayload(
        schemaVersion = schemaVersion,
        createdAt = 1_000L,
        appVersion = "2.0-test",
        accounts = accounts,
        recurringRules = recurringRules,
        transactions = transactions,
        balanceAdjustments = balanceAdjustments,
        counterparties = counterparties,
        debts = debts,
        debtRepayments = debtRepayments,
    )

    private fun account(
        id: String,
        currency: String = "EUR",
        openingBalanceMinor: Long = 0L,
        archivedAt: Long? = null,
        fractionDigits: Int? = 2,
        isSavings: Boolean = false,
        savingsTargetMinor: Long? = null,
    ) = BackupAccount(
        id = id,
        name = "Account $id",
        description = null,
        openingBalanceMinor = openingBalanceMinor,
        currency = currency,
        archivedAt = archivedAt,
        createdAt = 1L,
        updatedAt = 1L,
        fractionDigits = fractionDigits,
        isSavings = isSavings,
        savingsTargetMinor = savingsTargetMinor,
    )

    private fun transaction(
        id: String,
        accountId: String = "a1",
        amountMinor: Long = 100L,
        type: TransactionType = TransactionType.INCOME,
        localDate: String = "2026-08-10",
        recurringRuleId: String? = null,
        occurrenceKey: String? = null,
    ) = BackupTransaction(
        id = id,
        accountId = accountId,
        recurringRuleId = recurringRuleId,
        categoryId = null,
        occurrenceKey = occurrenceKey,
        amountMinor = amountMinor,
        type = type.name,
        occurredAt = 1_000L,
        localDate = localDate,
        description = null,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    private fun adjustment(
        id: String,
        accountId: String = "a1",
        deltaMinor: Long = 100L,
    ) = BackupBalanceAdjustment(
        id = id,
        accountId = accountId,
        deltaMinor = deltaMinor,
        balanceBeforeMinor = 0L,
        balanceAfterMinor = deltaMinor,
        occurredAt = 1_000L,
        localDate = "2026-08-10",
        createdAt = 1_000L,
    )

    private fun recurringRule(
        id: String,
        accountId: String = "a1",
        frequency: RecurrenceFrequency = RecurrenceFrequency.DAILY,
        intervalCount: Int = 1,
        anchorDay: Int? = null,
        anchorMonth: Int? = null,
        startAt: Long = 1_000L,
        nextOccurrenceAt: Long = 1_000L,
        isActive: Boolean = true,
    ) = BackupRecurringRule(
        id = id,
        accountId = accountId,
        categoryId = null,
        amountMinor = 500L,
        transactionType = TransactionType.EXPENSE.name,
        description = "Rule",
        frequency = frequency.name,
        intervalCount = intervalCount,
        timezoneId = "UTC",
        anchorDay = anchorDay,
        anchorMonth = anchorMonth,
        startAt = startAt,
        lastGeneratedAt = null,
        nextOccurrenceAt = nextOccurrenceAt,
        isActive = isActive,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    private fun counterparty(id: String) = BackupCounterparty(
        id = id,
        name = "Person $id",
        note = null,
        archivedAt = null,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun debt(
        id: String,
        counterpartyId: String,
        accountId: String?,
        direction: DebtDirection,
        principalMinor: Long,
        currency: String = "EUR",
    ) = BackupDebt(
        id = id,
        counterpartyId = counterpartyId,
        accountId = accountId,
        direction = direction.name,
        principalMinor = principalMinor,
        currency = currency,
        openedAt = 1_000L,
        localDate = "2026-08-10",
        dueDate = null,
        note = null,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    private fun debtRepayment(
        id: String,
        debtId: String,
        accountId: String,
        amountMinor: Long,
    ) = BackupDebtRepayment(
        id = id,
        debtId = debtId,
        accountId = accountId,
        amountMinor = amountMinor,
        occurredAt = 2_000L,
        localDate = "2026-08-11",
        note = null,
        createdAt = 2_000L,
        updatedAt = 2_000L,
    )
}

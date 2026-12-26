package it.rfmariano.denaro.data.migration

import it.rfmariano.denaro.data.finance.CurrencyCatalog
import it.rfmariano.denaro.data.finance.Money
import it.rfmariano.denaro.data.finance.RecurrenceCalculator
import it.rfmariano.denaro.data.local.AccountEntity
import it.rfmariano.denaro.data.local.RecurrenceFrequency
import it.rfmariano.denaro.data.local.RecurringRuleEntity
import it.rfmariano.denaro.data.local.TransactionEntity
import it.rfmariano.denaro.data.local.TransactionType
import it.rfmariano.denaro.data.local.TransferEntity
import it.rfmariano.denaro.data.local.UuidV7
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

data class TransformedLegacyData(
    val accounts: List<AccountEntity>,
    val transactions: List<TransactionEntity>,
    val recurringRules: List<RecurringRuleEntity>,
    val transfers: List<TransferEntity>,
    val expectedBalances: Map<String, Long>,
    val warnings: List<String>,
    val skippedTransactionCount: Int = 0,
)

class LegacyTransformer(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val idGenerator: (Long) -> String = UuidV7::generate,
) {
    fun transform(snapshot: LegacySnapshot): TransformedLegacyData {
        validate(snapshot)
        val bucketsById = snapshot.buckets.associateBy(LegacyBucket::id)
        val transferPairs = findTransferPairs(snapshot.transactions, bucketsById)
        val transferredIds = transferPairs
            .flatMapTo(mutableSetOf()) { listOf(it.outgoing.id, it.incoming.id) }
        val warnings = mutableListOf<String>()
        val rulesByTransactionId = mutableMapOf<String, RecurringRuleEntity>()

        snapshot.transactions
            .asSequence()
            .filterNot { it.id in transferredIds }
            .filter { it.intervalValue != null || it.intervalUnit != null }
            .forEach { transaction ->
                val currency = bucketsById.getValue(transaction.bucketId).currency
                val rule = createRecurringRule(transaction, currency, warnings)
                if (rule != null) rulesByTransactionId[transaction.id] = rule
            }

        val accounts = snapshot.buckets.map { bucket ->
            AccountEntity(
                id = bucket.id,
                name = bucket.title.trim(),
                description = bucket.description?.trim()?.takeIf(String::isNotEmpty),
                openingBalanceMinor = Money.convertMinorUnits(
                    bucket.initialBalanceMinor,
                    LEGACY_SCALE,
                    Money.fractionDigitsForCurrency(bucket.currency),
                ),
                currency = bucket.currency,
                archivedAt = null,
                createdAt = bucket.createdAt,
                updatedAt = bucket.createdAt,
                fractionDigits = Money.fractionDigitsForCurrency(bucket.currency),
            )
        }
        var skippedTransactionCount = 0
        val transactions = snapshot.transactions
            .filterNot { it.id in transferredIds }
            .mapNotNull { legacy ->
                val currency = bucketsById.getValue(legacy.bucketId).currency
                val convertedAmount = Money.convertMinorUnits(
                    abs(legacy.amountMinor),
                    LEGACY_SCALE,
                    Money.fractionDigitsForCurrency(currency),
                )
                if (convertedAmount <= 0L) {
                    rulesByTransactionId.remove(legacy.id)
                    skippedTransactionCount++
                    warnings += "Transaction ${legacy.id} was skipped because its amount rounded to zero"
                    return@mapNotNull null
                }
                val rule = rulesByTransactionId[legacy.id]
                TransactionEntity(
                    id = legacy.id,
                    accountId = legacy.bucketId,
                    recurringRuleId = rule?.id,
                    occurrenceKey = rule?.let { "legacy:${legacy.id}" },
                    amountMinor = convertedAmount,
                    type = legacy.amountMinor.toTransactionType(),
                    occurredAt = legacy.date,
                    localDate = legacy.date.toLocalDate(),
                    description = legacy.description?.trim()?.takeIf(String::isNotEmpty),
                    createdAt = legacy.date,
                    updatedAt = legacy.date,
                )
            }
        val transfers = transferPairs.mapNotNull { pair ->
            val currency = bucketsById.getValue(pair.outgoing.bucketId).currency
            val convertedAmount = Money.convertMinorUnits(
                abs(pair.outgoing.amountMinor),
                LEGACY_SCALE,
                Money.fractionDigitsForCurrency(currency),
            )
            if (convertedAmount <= 0L) {
                skippedTransactionCount += 2
                warnings += "Transfer ${pair.outgoing.id} was skipped because its amount rounded to zero"
                return@mapNotNull null
            }
            TransferEntity(
                id = idGenerator(pair.outgoing.date),
                fromAccountId = pair.outgoing.bucketId,
                toAccountId = pair.incoming.bucketId,
                amountMinor = convertedAmount,
                occurredAt = pair.outgoing.date,
                localDate = pair.outgoing.date.toLocalDate(),
                description = pair.outgoing.description?.trim()?.takeIf(String::isNotEmpty),
                createdAt = pair.outgoing.date,
                updatedAt = pair.outgoing.date,
            )
        }

        return TransformedLegacyData(
            accounts = accounts,
            transactions = transactions,
            recurringRules = rulesByTransactionId.values.toList(),
            transfers = transfers,
            expectedBalances = expectedBalances(accounts, transactions, transfers),
            warnings = warnings,
            skippedTransactionCount = skippedTransactionCount,
        )
    }

    private fun validate(snapshot: LegacySnapshot) {
        val duplicateBucket = snapshot.buckets.groupingBy(LegacyBucket::id)
            .eachCount()
            .entries
            .firstOrNull { it.value > 1 }
        require(duplicateBucket == null) {
            "Duplicate legacy bucket ID ${duplicateBucket?.key}"
        }
        val bucketIds = snapshot.buckets.mapTo(mutableSetOf(), LegacyBucket::id)
        snapshot.buckets.forEach {
            require(it.id.isNotBlank()) { "Legacy bucket ID is blank" }
            require(it.title.isNotBlank()) { "Legacy bucket ${it.id} has no title" }
            require(it.initialBalanceMinor != Long.MIN_VALUE) {
                "Legacy bucket ${it.id} has an invalid initial balance"
            }
            require(CurrencyCatalog.isValid(it.currency)) {
                "Legacy bucket ${it.id} has invalid currency ${it.currency}"
            }
        }

        val duplicateTransaction = snapshot.transactions.groupingBy(LegacyTransaction::id)
            .eachCount()
            .entries
            .firstOrNull { it.value > 1 }
        require(duplicateTransaction == null) {
            "Duplicate legacy transaction ID ${duplicateTransaction?.key}"
        }
        snapshot.transactions.forEach {
            require(it.id.isNotBlank()) { "Legacy transaction ID is blank" }
            require(it.bucketId in bucketIds) {
                "Legacy transaction ${it.id} references a missing bucket"
            }
            require(it.amountMinor != 0L && it.amountMinor != Long.MIN_VALUE) {
                "Legacy transaction ${it.id} has an invalid amount"
            }
            require(it.date >= 0) { "Legacy transaction ${it.id} has an invalid date" }
            require((it.intervalValue == null) == (it.intervalUnit == null)) {
                "Legacy transaction ${it.id} has an incomplete recurrence"
            }
            require(
                it.intervalValue == null ||
                    it.intervalValue in 1..RecurrenceCalculator.MAX_INTERVAL_COUNT,
            ) {
                "Legacy transaction ${it.id} has an invalid recurrence interval"
            }
        }
    }

    private fun findTransferPairs(
        transactions: List<LegacyTransaction>,
        bucketsById: Map<String, LegacyBucket>,
    ): List<TransferPair> {
        val outgoing = transactions.filter {
            it.amountMinor < 0 && it.intervalValue == null
        }
        val incoming = transactions.filter {
            it.amountMinor > 0 && it.intervalValue == null
        }
        val candidates = outgoing.associateWith { source ->
            incoming.filter { target ->
                source.bucketId != target.bucketId &&
                        source.amountMinor != Long.MIN_VALUE &&
                        -source.amountMinor == target.amountMinor &&
                        abs(source.date - target.date) <= TRANSFER_WINDOW_MILLIS &&
                        bucketsById.getValue(source.bucketId).currency ==
                        bucketsById.getValue(target.bucketId).currency &&
                        normalizeDescription(source.description) ==
                        normalizeDescription(target.description)
            }
        }

        return buildList {
            candidates.forEach { (source, targets) ->
                if (targets.size != 1) return@forEach
                val target = targets.single()
                val reverseMatches = candidates.count { (_, values) -> target in values }
                if (reverseMatches == 1) add(TransferPair(source, target))
            }
        }
    }

    private fun createRecurringRule(
        transaction: LegacyTransaction,
        currency: String,
        warnings: MutableList<String>,
    ): RecurringRuleEntity? {
        val frequency = when (transaction.intervalUnit) {
            "days" -> RecurrenceFrequency.DAILY
            "weeks" -> RecurrenceFrequency.WEEKLY
            "months" -> RecurrenceFrequency.MONTHLY
            "years" -> RecurrenceFrequency.YEARLY
            "seconds" -> {
                warnings += "Second-based recurrence ${transaction.id} was disabled"
                return null
            }

            else -> throw IllegalArgumentException(
                "Unsupported recurrence unit ${transaction.intervalUnit}",
            )
        }
        val fractionDigits = Money.fractionDigitsForCurrency(currency)
        val convertedAmount = Money.convertMinorUnits(
            abs(transaction.amountMinor),
            LEGACY_SCALE,
            fractionDigits,
        )
        if (convertedAmount <= 0L) {
            warnings += "Recurring rule ${transaction.id} was disabled because its amount rounded to zero"
            return null
        }
        val intervalCount = requireNotNull(transaction.intervalValue)
        val anchor = Instant.ofEpochMilli(transaction.date).atZone(zoneId)
        val anchorDay = when (frequency) {
            RecurrenceFrequency.MONTHLY, RecurrenceFrequency.YEARLY -> {
                val rawDay = transaction.dayOfMonth
                if (rawDay != null && rawDay !in 1..31) {
                    val clamped = rawDay.coerceIn(1, 31)
                    warnings += "Recurring rule ${transaction.id} had out-of-range day $rawDay, clamped to $clamped"
                    clamped
                } else {
                    rawDay ?: anchor.dayOfMonth
                }
            }

            else -> null
        }
        val anchorMonth = when (frequency) {
            RecurrenceFrequency.YEARLY -> {
                val rawMonth = transaction.month
                if (rawMonth != null && rawMonth !in 1..12) {
                    val clamped = rawMonth.coerceIn(1, 12)
                    warnings += "Recurring rule ${transaction.id} had out-of-range month $rawMonth, clamped to $clamped"
                    clamped
                } else {
                    rawMonth ?: anchor.monthValue
                }
            }

            else -> null
        }
        if (transaction.date > RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS) {
            warnings += "Recurring rule ${transaction.id} was disabled because its next date is out of bounds"
            return null
        }
        val draftRule = RecurringRuleEntity(
            id = idGenerator(transaction.date),
            accountId = transaction.bucketId,
            amountMinor = convertedAmount,
            transactionType = transaction.amountMinor.toTransactionType(),
            description = transaction.description?.trim()?.takeIf(String::isNotEmpty),
            frequency = frequency,
            intervalCount = intervalCount,
            timezoneId = zoneId.id,
            anchorDay = anchorDay,
            anchorMonth = anchorMonth,
            startAt = transaction.date,
            lastGeneratedAt = transaction.date,
            nextOccurrenceAt = transaction.date,
            isActive = true,
            createdAt = transaction.date,
            updatedAt = transaction.date,
        )
        val nextOccurrenceAt = try {
            RecurrenceCalculator.nextOccurrence(draftRule, transaction.date)
        } catch (_: IllegalArgumentException) {
            warnings += "Recurring rule ${transaction.id} was disabled because its next date is out of bounds"
            return null
        }
        if (nextOccurrenceAt > RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS) {
            warnings += "Recurring rule ${transaction.id} was disabled because its next date is out of bounds"
            return null
        }

        return draftRule.copy(nextOccurrenceAt = nextOccurrenceAt)
    }

    private fun expectedBalances(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        transfers: List<TransferEntity>,
    ): Map<String, Long> {
        val balances = accounts.associate {
            it.id to it.openingBalanceMinor
        }.toMutableMap()
        transactions.forEach { transaction ->
            val signedAmount = when (transaction.type) {
                TransactionType.INCOME -> transaction.amountMinor
                TransactionType.EXPENSE -> Math.negateExact(transaction.amountMinor)
            }
            balances[transaction.accountId] = Math.addExact(
                balances.getValue(transaction.accountId),
                signedAmount,
            )
        }
        transfers.forEach { transfer ->
            balances[transfer.fromAccountId] = Math.subtractExact(
                balances.getValue(transfer.fromAccountId),
                transfer.amountMinor,
            )
            balances[transfer.toAccountId] = Math.addExact(
                balances.getValue(transfer.toAccountId),
                transfer.amountMinor,
            )
        }
        return balances
    }

    private fun Long.toTransactionType(): TransactionType =
        if (this > 0) TransactionType.INCOME else TransactionType.EXPENSE

    private fun Long.toLocalDate(): String =
        Instant.ofEpochMilli(this).atZone(zoneId).toLocalDate().toString()

    private fun normalizeDescription(value: String?): String =
        value?.trim()?.lowercase().orEmpty()

    private data class TransferPair(
        val outgoing: LegacyTransaction,
        val incoming: LegacyTransaction,
    )

    private companion object {
        const val LEGACY_SCALE = 2
        const val TRANSFER_WINDOW_MILLIS = 1_000L
    }
}

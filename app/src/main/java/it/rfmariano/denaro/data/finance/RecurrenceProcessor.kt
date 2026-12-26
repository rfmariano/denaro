package it.rfmariano.denaro.data.finance

import androidx.room.withTransaction
import it.rfmariano.denaro.data.local.DenaroDatabase
import it.rfmariano.denaro.data.local.RecurringRuleEntity
import it.rfmariano.denaro.data.local.TransactionEntity
import it.rfmariano.denaro.data.local.UuidV7
import java.time.DateTimeException
import java.time.Instant

class RecurrenceProcessor(
    private val database: DenaroDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun processDueRules(processingTime: Long = now()) {
        val cappedProcessingTime = minOf(
            processingTime,
            RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS,
        )
        database.withTransaction {
            var totalGenerated = 0
            for (rule in database.recurringRuleDao().getDue(cappedProcessingTime)) {
                if (totalGenerated >= MAX_TOTAL_OCCURRENCES_PER_PASS) break
                totalGenerated += processRule(
                    initialRule = rule,
                    processingTime = cappedProcessingTime,
                    remainingBudget = MAX_TOTAL_OCCURRENCES_PER_PASS - totalGenerated,
                )
            }
        }
    }

    private suspend fun processRule(
        initialRule: RecurringRuleEntity,
        processingTime: Long,
        remainingBudget: Int,
    ): Int {
        var rule = initialRule
        var generated = 0
        val ruleLimit = minOf(MAX_OCCURRENCES_PER_RULE_PASS, remainingBudget)
        while (rule.nextOccurrenceAt <= processingTime && generated < ruleLimit) {
            val occurrenceAt = rule.nextOccurrenceAt
            val nextOccurrenceAt = try {
                RecurrenceCalculator.nextOccurrence(rule, occurrenceAt)
            } catch (_: IllegalArgumentException) {
                deactivateRule(rule, processingTime)
                return generated
            } catch (_: DateTimeException) {
                deactivateRule(rule, processingTime)
                return generated
            } catch (_: ArithmeticException) {
                deactivateRule(rule, processingTime)
                return generated
            }
            val localDate = try {
                occurrenceAt.toLocalDate(rule.timezoneId)
            } catch (_: DateTimeException) {
                deactivateRule(rule, processingTime)
                return generated
            }
            val occurrenceKey = occurrenceAt.toString()
            database.transactionDao().insertIfAbsent(
                TransactionEntity(
                    id = UuidV7.generate(),
                    accountId = rule.accountId,
                    recurringRuleId = rule.id,
                    categoryId = rule.categoryId,
                    occurrenceKey = occurrenceKey,
                    amountMinor = rule.amountMinor,
                    type = rule.transactionType,
                    occurredAt = occurrenceAt,
                    localDate = localDate,
                    description = rule.description,
                    createdAt = processingTime,
                    updatedAt = processingTime,
                ),
            )
            generated++
            val exceededMaxDate = nextOccurrenceAt > RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS ||
                nextOccurrenceAt <= occurrenceAt
            rule = rule.copy(
                lastGeneratedAt = occurrenceAt,
                nextOccurrenceAt = if (exceededMaxDate) occurrenceAt else nextOccurrenceAt,
                isActive = !exceededMaxDate,
                updatedAt = processingTime,
            )
            database.recurringRuleDao().update(rule)
            if (exceededMaxDate) return generated
        }
        return generated
    }

    private suspend fun deactivateRule(rule: RecurringRuleEntity, processingTime: Long) {
        database.recurringRuleDao().update(
            rule.copy(isActive = false, updatedAt = processingTime),
        )
    }

    private fun Long.toLocalDate(timezoneId: String): String =
        Instant.ofEpochMilli(this)
            .atZone(java.time.ZoneId.of(timezoneId))
            .toLocalDate()
            .toString()

    companion object {
        const val MAX_OCCURRENCES_PER_RULE_PASS = 500
        const val MAX_TOTAL_OCCURRENCES_PER_PASS = 2_000
    }
}

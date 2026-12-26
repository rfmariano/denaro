package it.rfmariano.denaro.data.finance

import it.rfmariano.denaro.data.local.RecurrenceFrequency
import it.rfmariano.denaro.data.local.RecurringRuleEntity
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

object RecurrenceCalculator {
    const val MAX_INTERVAL_COUNT = 10_000
    const val MIN_OCCURRENCE_EPOCH_MILLIS = 0L // 1970-01-01T00:00:00Z
    const val MAX_OCCURRENCE_EPOCH_MILLIS = 4_133_980_799_999L // 2100-12-31T23:59:59.999Z
    const val MIN_YEAR = 1970
    const val MAX_YEAR = 9999

    fun nextOccurrence(rule: RecurringRuleEntity, occurrenceAt: Long): Long {
        require(rule.intervalCount in 1..MAX_INTERVAL_COUNT) {
            "Recurrence interval must be between 1 and $MAX_INTERVAL_COUNT"
        }
        return try {
            val occurrence = Instant.ofEpochMilli(occurrenceAt).atZone(
                ZoneId.of(rule.timezoneId),
            )
            require(occurrence.year in (MIN_YEAR - 1)..MAX_YEAR) {
                "Occurrence year out of bounds: ${occurrence.year}"
            }
            val next = when (rule.frequency) {
                RecurrenceFrequency.DAILY -> occurrence.plusDays(rule.intervalCount.toLong())
                RecurrenceFrequency.WEEKLY -> occurrence.plusWeeks(rule.intervalCount.toLong())
                RecurrenceFrequency.MONTHLY -> occurrence.nextMonth(rule)
                RecurrenceFrequency.YEARLY -> occurrence.nextYear(rule)
            }
            require(next.year in MIN_YEAR..MAX_YEAR) {
                "Next occurrence year out of bounds: ${next.year}"
            }
            next.toInstant().toEpochMilli()
        } catch (error: DateTimeException) {
            throw IllegalArgumentException("Recurrence date out of bounds", error)
        } catch (error: ArithmeticException) {
            throw IllegalArgumentException("Recurrence date overflow", error)
        }
    }

    private fun ZonedDateTime.nextMonth(rule: RecurringRuleEntity): ZonedDateTime {
        val anchorDay = requireNotNull(rule.anchorDay)
        require(anchorDay in 1..31) { "Anchor day must be between 1 and 31" }
        val targetMonth = YearMonth.from(this).plusMonths(rule.intervalCount.toLong())
        require(targetMonth.year in MIN_YEAR..MAX_YEAR) {
            "Next occurrence year out of bounds: ${targetMonth.year}"
        }
        return plusMonths(rule.intervalCount.toLong()).withDayOfMonth(
            minOf(anchorDay, targetMonth.lengthOfMonth()),
        )
    }

    private fun ZonedDateTime.nextYear(rule: RecurringRuleEntity): ZonedDateTime {
        val targetYear = Math.addExact(year, rule.intervalCount)
        require(targetYear in MIN_YEAR..MAX_YEAR) {
            "Next occurrence year out of bounds: $targetYear"
        }
        val targetMonth = requireNotNull(rule.anchorMonth)
        require(targetMonth in 1..12) { "Anchor month must be between 1 and 12" }
        val anchorDay = requireNotNull(rule.anchorDay)
        require(anchorDay in 1..31) { "Anchor day must be between 1 and 31" }
        val targetDay = minOf(
            anchorDay,
            YearMonth.of(targetYear, targetMonth).lengthOfMonth(),
        )
        return ZonedDateTime.of(
            LocalDate.of(targetYear, targetMonth, targetDay),
            toLocalTime(),
            zone,
        )
    }
}

package it.rfmariano.denaro.data.finance

import it.rfmariano.denaro.data.local.RecurrenceFrequency
import it.rfmariano.denaro.data.local.RecurringRuleEntity
import it.rfmariano.denaro.data.local.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class RecurrenceCalculatorTest {
    @Test
    fun monthlyRuleClampsAndReturnsToAnchorDay() {
        val zone = ZoneId.of("Europe/Rome")
        val january = ZonedDateTime.of(2024, 1, 31, 9, 30, 0, 0, zone)
        val rule = rule(
            frequency = RecurrenceFrequency.MONTHLY,
            timezoneId = zone.id,
            anchorDay = 31,
        )

        val february = RecurrenceCalculator.nextOccurrence(
            rule,
            january.toInstant().toEpochMilli(),
        )
        val march = RecurrenceCalculator.nextOccurrence(rule, february)

        assertEquals(29, february.atZone(zone).dayOfMonth)
        assertEquals(31, march.atZone(zone).dayOfMonth)
    }

    @Test
    fun dailyRulePreservesLocalTimeAcrossDst() {
        val zone = ZoneId.of("Europe/Rome")
        val beforeDst = ZonedDateTime.of(2026, 3, 28, 9, 0, 0, 0, zone)
        val next = RecurrenceCalculator.nextOccurrence(
            rule(
                frequency = RecurrenceFrequency.DAILY,
                timezoneId = zone.id,
            ),
            beforeDst.toInstant().toEpochMilli(),
        ).atZone(zone)

        assertEquals(9, next.hour)
        assertEquals(29, next.dayOfMonth)
    }

    @Test
    fun yearlyRuleRejectsIntMaxValueAndAboveMaxInterval() {
        val start = ZonedDateTime.of(2024, 1, 15, 9, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val intMaxRule = rule(
            frequency = RecurrenceFrequency.YEARLY,
            timezoneId = "UTC",
            intervalCount = Int.MAX_VALUE,
            anchorDay = 15,
            anchorMonth = 1,
        )
        val aboveCapRule = rule(
            frequency = RecurrenceFrequency.YEARLY,
            timezoneId = "UTC",
            intervalCount = RecurrenceCalculator.MAX_INTERVAL_COUNT + 1,
            anchorDay = 15,
            anchorMonth = 1,
        )

        assertTrue(
            runCatching { RecurrenceCalculator.nextOccurrence(intMaxRule, start) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        assertTrue(
            runCatching { RecurrenceCalculator.nextOccurrence(aboveCapRule, start) }
                .exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun maxIntervalBoundarySucceedsWithinMaxYearAndRejectsYearOverflow() {
        val start = ZonedDateTime.of(2024, 1, 15, 9, 0, 0, 0, ZoneOffset.UTC)
        val dailyAtMaxInterval = rule(
            frequency = RecurrenceFrequency.DAILY,
            timezoneId = "UTC",
            intervalCount = RecurrenceCalculator.MAX_INTERVAL_COUNT,
        )
        val dailyNext = RecurrenceCalculator.nextOccurrence(
            dailyAtMaxInterval,
            start.toInstant().toEpochMilli(),
        ).atZone(ZoneOffset.UTC)
        assertEquals(start.plusDays(RecurrenceCalculator.MAX_INTERVAL_COUNT.toLong()), dailyNext)

        val yearlyOverflowRule = rule(
            frequency = RecurrenceFrequency.YEARLY,
            timezoneId = "UTC",
            intervalCount = RecurrenceCalculator.MAX_INTERVAL_COUNT,
            anchorDay = 15,
            anchorMonth = 1,
        )
        assertTrue(
            runCatching {
                RecurrenceCalculator.nextOccurrence(
                    yearlyOverflowRule,
                    start.toInstant().toEpochMilli(),
                )
            }.exceptionOrNull() is IllegalArgumentException,
        )
    }

    private fun rule(
        frequency: RecurrenceFrequency,
        timezoneId: String,
        intervalCount: Int = 1,
        anchorDay: Int? = null,
        anchorMonth: Int? = null,
    ) = RecurringRuleEntity(
        id = "rule",
        accountId = "account",
        amountMinor = 100,
        transactionType = TransactionType.EXPENSE,
        description = null,
        frequency = frequency,
        intervalCount = intervalCount,
        timezoneId = timezoneId,
        anchorDay = anchorDay,
        anchorMonth = anchorMonth,
        startAt = 0,
        lastGeneratedAt = null,
        nextOccurrenceAt = 0,
        isActive = true,
        createdAt = 0,
        updatedAt = 0,
    )

    private fun Long.atZone(zoneId: ZoneId): ZonedDateTime =
        java.time.Instant.ofEpochMilli(this).atZone(zoneId)
}

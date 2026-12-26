package it.rfmariano.denaro.quickentry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class DeepLinkParserTest {
    private val fixedNowMillis = Instant.parse("2026-12-25T14:30:00Z").toEpochMilli()

    @Test
    fun parsesCanonicalAddExpenseWithAllParams() {
        val parsed = DeepLinkParser.parseUriString(
            "denaro://add?type=expense&amount=14.50&description=Esselunga+Market&account=Wallet&category=Groceries&date=2026-12-20",
            nowMillis = fixedNowMillis,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        val prefill = requireNotNull(parsed?.prefill)
        assertEquals("14.50", prefill.amount)
        assertEquals("Esselunga Market", prefill.description)
        assertEquals("Wallet", prefill.accountQuery)
        assertEquals("Groceries", prefill.categoryQuery)
        assertEquals(
            LocalDate.of(2026, 12, 20),
            Instant.ofEpochMilli(requireNotNull(prefill.occurredAtMillis))
                .atZone(ZoneOffset.UTC)
                .toLocalDate(),
        )
        assertFalse(prefill.scheduled)
    }

    @Test
    fun parsesPathAndHostShorthandsForEveryAction() {
        assertEquals(
            QuickEntryAction.EXPENSE,
            DeepLinkParser.parseUriString("denaro://add")?.action,
        )
        assertEquals(
            QuickEntryAction.INCOME,
            DeepLinkParser.parseUriString("denaro://add/income?amount=1500")?.action,
        )
        assertEquals(
            QuickEntryAction.TRANSFER,
            DeepLinkParser.parseUriString("denaro://transfer?amount=200&from=Bank&to=Cash")?.action,
        )
        assertEquals(
            QuickEntryAction.BORROW,
            DeepLinkParser.parseUriString("denaro://debt?amount=25&counterparty=Marco")?.action,
        )
        assertEquals(
            QuickEntryAction.BORROW,
            DeepLinkParser.parseUriString("denaro://add/borrow?amount=25")?.action,
        )
        assertEquals(
            QuickEntryAction.LEND,
            DeepLinkParser.parseUriString("denaro://credit?amount=50&person=Anna")?.action,
        )
        assertEquals(
            QuickEntryAction.LEND,
            DeepLinkParser.parseUriString("denaro://lend?amount=50")?.action,
        )
    }

    @Test
    fun parsesTransferSourceDestinationAndAliases() {
        val parsed = DeepLinkParser.parseUriString(
            "denaro://transfer?amount=120,75&from_account=Checking&to_account=Savings&note=Monthly+save",
        )
        assertEquals(QuickEntryAction.TRANSFER, parsed?.action)
        assertEquals("120.75", parsed?.prefill?.amount)
        assertEquals("Checking", parsed?.prefill?.accountQuery)
        assertEquals("Savings", parsed?.prefill?.destinationAccountQuery)
        assertEquals("Monthly save", parsed?.prefill?.description)
        assertNull(parsed?.prefill?.categoryQuery)
        assertFalse(parsed?.prefill?.scheduled == true)
    }

    @Test
    fun parsesDebtAndScheduledTransactionFlags() {
        val debt = DeepLinkParser.parseUriString(
            "denaro://debt?amount=40&memo=Dinner+split&account_id=acc-1&counterparty=Alex",
        )
        assertEquals(QuickEntryAction.BORROW, debt?.action)
        assertEquals("40", debt?.prefill?.amount)
        assertEquals("Dinner split", debt?.prefill?.description)
        assertEquals("acc-1", debt?.prefill?.accountQuery)
        assertEquals("Alex", debt?.prefill?.counterpartyQuery)

        val scheduled = DeepLinkParser.parseUriString(
            "denaro://expense?amount=9.99&description=Streaming&scheduled=true&date=2026-12-01",
            nowMillis = fixedNowMillis,
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(scheduled?.prefill?.scheduled == true)
        assertEquals(
            LocalDate.of(2026, 12, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            scheduled?.prefill?.occurredAtMillis,
        )
    }

    @Test
    fun ignoresInvalidAmountAndDateGracefullyWhileKeepingValidFields() {
        val parsed = DeepLinkParser.parseUriString(
            "denaro://expense?amount=-50&description=Coffee%20%26%20Brioche&date=not-a-date",
        )
        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        assertNull(parsed?.prefill?.amount)
        assertNull(parsed?.prefill?.occurredAtMillis)
        assertEquals("Coffee & Brioche", parsed?.prefill?.description)
    }

    @Test
    fun rejectsOutOfRangeAndOverflowingDatesSafely() {
        val overflowing = DeepLinkParser.parseUriString(
            "denaro://expense?amount=10&date=%2B999999999-01-01",
            nowMillis = fixedNowMillis,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(QuickEntryAction.EXPENSE, overflowing?.action)
        assertEquals("10", overflowing?.prefill?.amount)
        assertNull(overflowing?.prefill?.occurredAtMillis)

        val negativeOverflow = DeepLinkParser.parseUriString(
            "denaro://expense?amount=10&date=-999999999-01-01",
            nowMillis = fixedNowMillis,
            zoneId = ZoneOffset.UTC,
        )
        assertNull(negativeOverflow?.prefill?.occurredAtMillis)

        assertNull(
            DeepLinkParser.parseUriString("denaro://expense?date=0001-01-01")?.prefill?.occurredAtMillis,
        )
        assertNull(
            DeepLinkParser.parseUriString(
                "denaro://expense?date=1900-01-01",
                nowMillis = fixedNowMillis,
                zoneId = ZoneOffset.UTC,
            )?.prefill?.occurredAtMillis,
        )
        assertNull(
            DeepLinkParser.parseUriString(
                "denaro://expense?date=1969-12-31",
                nowMillis = fixedNowMillis,
                zoneId = ZoneOffset.UTC,
            )?.prefill?.occurredAtMillis,
        )
        assertNull(
            DeepLinkParser.parseUriString("denaro://expense?date=2101-01-01")?.prefill?.occurredAtMillis,
        )
        assertEquals(
            LocalDate.of(1970, 1, 1),
            Instant.ofEpochMilli(
                requireNotNull(
                    DeepLinkParser.parseUriString(
                        "denaro://expense?date=1970-01-01",
                        nowMillis = fixedNowMillis,
                        zoneId = ZoneOffset.UTC,
                    )?.prefill?.occurredAtMillis,
                ),
            ).atZone(ZoneOffset.UTC).toLocalDate(),
        )
        assertEquals(
            0L,
            DeepLinkParser.parseUriString(
                "denaro://expense?date=1970-01-01&scheduled=true",
                nowMillis = fixedNowMillis,
                zoneId = ZoneOffset.UTC,
            )?.prefill?.occurredAtMillis,
        )
        assertNull(
            DeepLinkParser.parseUriString(
                "denaro://expense?date=1970-01-01&scheduled=true",
                nowMillis = fixedNowMillis,
                zoneId = ZoneOffset.ofHours(2),
            )?.prefill?.occurredAtMillis,
        )
    }

    @Test
    fun rejectsMalformedMixedSeparatorAmounts() {
        assertNull(DeepLinkParser.parseUriString("denaro://expense?amount=1.2.3,45")?.prefill)
        assertNull(DeepLinkParser.parseUriString("denaro://expense?amount=1.23,45")?.prefill)
        assertNull(DeepLinkParser.parseUriString("denaro://expense?amount=1,2,3.45")?.prefill)
        assertNull(DeepLinkParser.parseUriString("denaro://expense?amount=1,2.345,67")?.prefill)
        assertEquals(
            "1234.56",
            DeepLinkParser.parseUriString("denaro://expense?amount=1,234.56")?.prefill?.amount,
        )
        assertEquals(
            "1234.56",
            DeepLinkParser.parseUriString("denaro://expense?amount=1.234,56")?.prefill?.amount,
        )
    }

    @Test
    fun rejectsInvalidSchemesHostsAndTypes() {
        assertNull(DeepLinkParser.parseUriString(null))
        assertNull(DeepLinkParser.parseUriString(""))
        assertNull(DeepLinkParser.parseUriString("https://denaro.app/expense?amount=10"))
        assertNull(DeepLinkParser.parseUriString("denaro://settings"))
        assertNull(DeepLinkParser.parseUriString("denaro://add?type=unknown"))
        assertNull(DeepLinkParser.parseUriString("denaro://expense/extra"))
    }
}

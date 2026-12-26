package it.rfmariano.denaro.quickentry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedTextParserTest {
    @Test
    fun parsesEnglishReceiptText() {
        val parsed = SharedTextParser.parse("Paid €14.50 at Esselunga")
        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        assertEquals("14.50", parsed?.prefill?.amount)
        assertEquals("Esselunga", parsed?.prefill?.description)
        assertEquals("EUR", parsed?.prefill?.currencyHint)
    }

    @Test
    fun parsesItalianBankAlertWithCommaDecimalAndCardNoise() {
        val parsed = SharedTextParser.parse(
            "Pagamento di 14,50 € presso Esselunga il 25/12/2026 con carta *4567 alle 14:30",
        )
        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        assertEquals("14.50", parsed?.prefill?.amount)
        assertEquals("Esselunga", parsed?.prefill?.description)
        assertEquals("EUR", parsed?.prefill?.currencyHint)
    }

    @Test
    fun parsesSpanishPurchaseText() {
        val parsed = SharedTextParser.parse("Compra de 23,90 EUR en Mercadona el 25/12/2026")
        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        assertEquals("23.90", parsed?.prefill?.amount)
        assertEquals("Mercadona", parsed?.prefill?.description)
        assertEquals("EUR", parsed?.prefill?.currencyHint)
    }

    @Test
    fun handlesUsAndEuropeanThousandsSeparators() {
        val us = SharedTextParser.parse("You spent $1,234.56 at Trader Joe's on 12/25")
        assertEquals("1234.56", us?.prefill?.amount)
        assertEquals("Trader Joe's", us?.prefill?.description)
        assertNull(us?.prefill?.currencyHint)

        val eu = SharedTextParser.parse("Addebito €1.234,56 presso Apple Store")
        assertEquals("1234.56", eu?.prefill?.amount)
        assertEquals("Apple Store", eu?.prefill?.description)
        assertEquals("EUR", eu?.prefill?.currencyHint)

        val euWholeThousands = SharedTextParser.parse("Pagato 1.200 € per Affitto")
        assertEquals("1200", euWholeThousands?.prefill?.amount)
        assertEquals("Affitto", euWholeThousands?.prefill?.description)
    }

    @Test
    fun detectsIncomeOnClearInflowKeywords() {
        val en = SharedTextParser.parse("You received €250.00 from Alex")
        assertEquals(QuickEntryAction.INCOME, en?.action)
        assertEquals("250.00", en?.prefill?.amount)
        assertEquals("Alex", en?.prefill?.description)

        val it = SharedTextParser.parse("Rimborso ricevuto di 19,90 € da Amazon")
        assertEquals(QuickEntryAction.INCOME, it?.action)
        assertEquals("19.90", it?.prefill?.amount)
        assertEquals("Amazon", it?.prefill?.description)

        val es = SharedTextParser.parse("Ingreso de 100,00 EUR de Nómina")
        assertEquals(QuickEntryAction.INCOME, es?.action)
        assertEquals("100.00", es?.prefill?.amount)
        assertEquals("Nómina", es?.prefill?.description)
    }

    @Test
    fun ignoresCardDigitsDatesTimesPercentagesAndOtps() {
        val parsed = SharedTextParser.parse(
            "Card ending in 1234 used on 25/12/2026 at 18:45 (20% off, OTP 482910): £9.99 at Pret",
        )
        assertEquals("9.99", parsed?.prefill?.amount)
        assertEquals("GBP", parsed?.prefill?.currencyHint)
        assertEquals("Pret", parsed?.prefill?.description)

        val hashOrderOnly = SharedTextParser.parse("Receipt #4829")
        assertNull(hashOrderOnly?.prefill?.amount)
        assertEquals("Receipt #4829", hashOrderOnly?.prefill?.description)
    }

    @Test
    fun avoidsFalsePositiveIsoMatchesAndPlusConjunctions() {
        val ronPayment = SharedTextParser.parse("Paid Ron 25 USD")
        assertEquals(QuickEntryAction.EXPENSE, ronPayment?.action)
        assertEquals("25", ronPayment?.prefill?.amount)
        assertEquals("USD", ronPayment?.prefill?.currencyHint)
        assertEquals("Ron", ronPayment?.prefill?.description)

        val plusConjunction = SharedTextParser.parse("Pizza + €12.50")
        assertEquals(QuickEntryAction.EXPENSE, plusConjunction?.action)
        assertEquals("12.50", plusConjunction?.prefill?.amount)
        assertEquals("EUR", plusConjunction?.prefill?.currencyHint)
        assertEquals("Pizza", plusConjunction?.prefill?.description)

        val leadingPlusCredit = SharedTextParser.parse("+ €50,00 da Marco")
        assertEquals(QuickEntryAction.INCOME, leadingPlusCredit?.action)
        assertEquals("50.00", leadingPlusCredit?.prefill?.amount)
        assertEquals("Marco", leadingPlusCredit?.prefill?.description)

        val prefixedWordIso = SharedTextParser.parse("aEUR 10 Coffee")
        assertEquals("10", prefixedWordIso?.prefill?.amount)
        assertNull(prefixedWordIso?.prefill?.currencyHint)
    }

    @Test
    fun parsesSpacelessIsoCurrencyCodes() {
        val eurBefore = SharedTextParser.parse("Paid EUR12.50 at Esselunga")
        assertEquals(QuickEntryAction.EXPENSE, eurBefore?.action)
        assertEquals("12.50", eurBefore?.prefill?.amount)
        assertEquals("EUR", eurBefore?.prefill?.currencyHint)
        assertEquals("Esselunga", eurBefore?.prefill?.description)

        val eurAfter = SharedTextParser.parse("12.50EUR Coffee")
        assertEquals("12.50", eurAfter?.prefill?.amount)
        assertEquals("EUR", eurAfter?.prefill?.currencyHint)
        assertEquals("Coffee", eurAfter?.prefill?.description)

        val usdAfter = SharedTextParser.parse("50USD Lunch")
        assertEquals("50", usdAfter?.prefill?.amount)
        assertEquals("USD", usdAfter?.prefill?.currencyHint)
        assertEquals("Lunch", usdAfter?.prefill?.description)

        val usdBefore = SharedTextParser.parse("USD50 Lunch")
        assertEquals("50", usdBefore?.prefill?.amount)
        assertEquals("USD", usdBefore?.prefill?.currencyHint)
        assertEquals("Lunch", usdBefore?.prefill?.description)
    }

    @Test
    fun handlesShortBareAmountsAndTextWithoutAmount() {
        val bare = SharedTextParser.parse("Coffee 3.50")
        assertEquals("3.50", bare?.prefill?.amount)
        assertEquals("Coffee", bare?.prefill?.description)

        val onlyAmount = SharedTextParser.parse("€14.50", subject = "Esselunga")
        assertEquals("14.50", onlyAmount?.prefill?.amount)
        assertEquals("Esselunga", onlyAmount?.prefill?.description)

        val textOnly = SharedTextParser.parse("Esselunga receipt")
        assertEquals(QuickEntryAction.EXPENSE, textOnly?.action)
        assertNull(textOnly?.prefill?.amount)
        assertEquals("Esselunga receipt", textOnly?.prefill?.description)
    }

    @Test
    fun classifiesItalianRicevutaReceiptsAsExpenseAndPreservesPriceRanges() {
        val receipt = SharedTextParser.parse("Ricevuta pagamento 14,50 € presso Esselunga")
        assertEquals(QuickEntryAction.EXPENSE, receipt?.action)
        assertEquals("14.50", receipt?.prefill?.amount)
        assertEquals("Esselunga", receipt?.prefill?.description)
        assertEquals("EUR", receipt?.prefill?.currencyHint)

        val range = SharedTextParser.parse("€12.50-15.00 Lunch")
        assertEquals(QuickEntryAction.EXPENSE, range?.action)
        assertEquals("12.50", range?.prefill?.amount)
    }

    @Test
    fun skipsZeroStandaloneMatchesAndRespectsDebitSignAndBulletMaskedCards() {
        val zeroThenDecimal = SharedTextParser.parse("Discount 0.00, Total 14.50 at Esselunga")
        assertEquals(QuickEntryAction.EXPENSE, zeroThenDecimal?.action)
        assertEquals("14.50", zeroThenDecimal?.prefill?.amount)
        assertEquals("Esselunga", zeroThenDecimal?.prefill?.description)

        val zeroThenInteger = SharedTextParser.parse("0 fees 25")
        assertEquals(QuickEntryAction.EXPENSE, zeroThenInteger?.action)
        assertEquals("25", zeroThenInteger?.prefill?.amount)

        val negativeDeposit = SharedTextParser.parse("-€50.00 Security deposit")
        assertEquals(QuickEntryAction.EXPENSE, negativeDeposit?.action)
        assertEquals("50.00", negativeDeposit?.prefill?.amount)
        assertEquals("EUR", negativeDeposit?.prefill?.currencyHint)

        val salaryWithDashSeparator = SharedTextParser.parse("Salary - €1500")
        assertEquals(QuickEntryAction.INCOME, salaryWithDashSeparator?.action)
        assertEquals("1500", salaryWithDashSeparator?.prefill?.amount)

        val bulletCardOnly = SharedTextParser.parse("Carta •••• 4567")
        assertNull(bulletCardOnly?.prefill?.amount)
        assertEquals("Carta •••• 4567", bulletCardOnly?.prefill?.description)

        val boldMarkdownAmount = SharedTextParser.parse("**145.50** Lunch")
        assertEquals("145.50", boldMarkdownAmount?.prefill?.amount)

        val urlBodyWithSubject = SharedTextParser.parse(
            text = "https://example.com/receipt/123",
            subject = "Paid €14.50 at Esselunga",
        )
        assertEquals(QuickEntryAction.EXPENSE, urlBodyWithSubject?.action)
        assertEquals("14.50", urlBodyWithSubject?.prefill?.amount)
        assertEquals("Esselunga", urlBodyWithSubject?.prefill?.description)
        assertEquals("EUR", urlBodyWithSubject?.prefill?.currencyHint)
    }

    @Test
    fun parsesStandaloneGroupedAmountsAndRejectsOverPrecisionDecimals() {
        val usGrouped = SharedTextParser.parse("Total 1,234.56 at Esselunga")
        assertEquals("1234.56", usGrouped?.prefill?.amount)
        assertEquals("Esselunga", usGrouped?.prefill?.description)

        val euGrouped = SharedTextParser.parse("Totale 1.234,56 presso Esselunga")
        assertEquals("1234.56", euGrouped?.prefill?.amount)
        assertEquals("Esselunga", euGrouped?.prefill?.description)

        val groupedInteger = SharedTextParser.parse("Rent 1,250")
        assertEquals("1250", groupedInteger?.prefill?.amount)
        assertEquals("Rent", groupedInteger?.prefill?.description)

        val maskedRefWithDecimal = SharedTextParser.parse("Ref 12345678.90")
        assertNull(maskedRefWithDecimal?.prefill?.amount)

        assertNull(SharedTextParser.parse("0.00005 EUR")?.prefill?.amount)
        assertNull(SharedTextParser.parse("1.23456 €")?.prefill?.amount)
        assertNull(SharedTextParser.parse("€1.23456")?.prefill?.amount)
    }

    @Test
    fun preservesIntegerAmountsAfterCardWordsWithoutMaskingCardDigitsBeforeCurrency() {
        val italianCardAmount = SharedTextParser.parse("Pagato con carta 150 € presso Esselunga")
        assertEquals("150", italianCardAmount?.prefill?.amount)
        assertEquals("EUR", italianCardAmount?.prefill?.currencyHint)
        assertEquals("Esselunga", italianCardAmount?.prefill?.description)

        val englishCardAmount = SharedTextParser.parse("Paid by card 250 EUR")
        assertEquals("250", englishCardAmount?.prefill?.amount)
        assertEquals("EUR", englishCardAmount?.prefill?.currencyHint)

        val spanishCardAmount = SharedTextParser.parse("Pago con tarjeta 1200 EUR")
        assertEquals("1200", spanishCardAmount?.prefill?.amount)
        assertEquals("EUR", spanishCardAmount?.prefill?.currencyHint)

        val cardDigitsThenPrefixedAmount = SharedTextParser.parse("Carta 4567 €14.50")
        assertEquals("14.50", cardDigitsThenPrefixedAmount?.prefill?.amount)
        assertEquals("EUR", cardDigitsThenPrefixedAmount?.prefill?.currencyHint)
    }

    @Test
    fun returnsNullOnBlankOrUrlOnlyInput() {
        assertNull(SharedTextParser.parse(null))
        assertNull(SharedTextParser.parse("   \n\t  "))
        assertNull(SharedTextParser.parse("https://example.com/receipt/12345"))
    }
}

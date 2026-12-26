package it.rfmariano.denaro.quickentry

import it.rfmariano.denaro.data.finance.Money
import java.math.BigDecimal
import java.util.Locale

object SharedTextParser {
    private const val MAX_RAW_TEXT_LENGTH = 2_000
    private const val MAX_SUBJECT_LENGTH = 300
    private const val MAX_DESCRIPTION_LENGTH = 200
    private const val MAX_INTEGER_DIGITS = 12

    private val URL_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

    private val SYMBOL_TO_CURRENCY = mapOf(
        "€" to "EUR",
        "£" to "GBP",
        "₹" to "INR",
        "₺" to "TRY",
        "₴" to "UAH",
        "₽" to "RUB",
        "₩" to "KRW",
        "₪" to "ILS",
        "₱" to "PHP",
        "฿" to "THB",
        "US$" to "USD",
        "CA$" to "CAD",
        "A$" to "AUD",
        "R$" to "BRL",
        "$" to null,
        "¥" to null,
    )

    private val COMMON_ISO_CODES = setOf(
        "EUR", "USD", "GBP", "CHF", "JPY", "CAD", "AUD", "NZD",
        "SEK", "NOK", "DKK", "PLN", "CZK", "HUF", "RON", "BGN",
        "TRY", "BRL", "MXN", "ARS", "CLP", "COP", "INR", "CNY",
        "HKD", "SGD", "KRW", "TWD", "THB", "MYR", "IDR", "PHP",
        "VND", "ZAR", "AED", "SAR", "ILS", "QAR", "KWD", "RUB",
        "UAH", "EGP", "NGN", "KES", "TND",
    )

    private val EUROPEAN_THOUSANDS_CURRENCIES = setOf("EUR", "CHF", "DKK", "NOK", "SEK", "PLN", "CZK", "HUF", "RON", "TRY", "BRL", "ARS", "CLP", "COP")

    private val NUMBER_PATTERN = """\d{1,3}(?:[.,]\d{3})+(?:[.,]\d{1,4})?|\d+(?:[.,]\d{1,4})?"""
    private val SYMBOL_PATTERN = """US\$|CA\$|A\$|R\$|[€£¥₹₺₴₽₩₪₱฿$]"""
    private val ISO_PATTERN = COMMON_ISO_CODES.joinToString("|")
    private val PREFIX_SIGN_PATTERN = """(?:(?<![\p{L}\d] )([+-]) ?|([+-]))?"""

    // Non-monetary numeric noise patterns masked before scanning for amounts.
    private val NOISE_PATTERNS = listOf(
        // Masked card numbers / last 4 digits
        Regex(
            """(?i)(?:\*{2,}\s*|x{2,}\s*|[•●▪]{2,}\s*|ending\s+in\s+|ends\s+in\s+|termina\s+(?:con|en)\s+|terminada\s+en\s+|(?:card|carta|tarjeta)\s+(?:n\.?\s*)?(?:[*•●▪]+\s*)?)\d{3,4}(?!\d|[.,]\d|\s*(?:(?-i:$SYMBOL_PATTERN)|(?<!\p{L})(?-i:$ISO_PATTERN)(?!\p{L}))(?!\s*[+-]?\s*\d))""",
        ),
        // ISO dates (2026-12-25)
        Regex("""\b\d{4}[-/]\d{1,2}[-/]\d{1,2}\b"""),
        // DMY / MDY dates (25/12/2026, 25.12.26, 12/25)
        Regex("""\b\d{1,2}([-/.])\d{1,2}\1\d{2,4}\b"""),
        Regex("""\b\d{1,2}/\d{1,2}\b"""),
        // Clock times (14:30, 14:30:05)
        Regex("""\b\d{1,2}:\d{2}(?::\d{2})?\b"""),
        // Percentages (20%, 5.5 %)
        Regex("""\b\d+(?:[.,]\d+)?\s*%"""),
        // OTP / reference / order IDs
        Regex("""(?i)(?:\b(?:otp|code|codice|c[oó]digo|ref|rif|order|ordine|pedido|id|n\.?)|#)\s*:?\s*\d{4,}\b"""),
        // Phone numbers
        Regex("""(?:\+\d{1,3}[\s-]?)?\(?\d{2,4}\)?[\s-]\d{3,4}[\s-]\d{3,4}"""),
        // Very long digit sequences (account/card/tracking numbers)
        Regex("""\b\d{8,}\b"""),
    )

    private val CURRENCY_BEFORE_NUMBER_REGEX = Regex(
        """(?<!\p{L})$PREFIX_SIGN_PATTERN($SYMBOL_PATTERN|(?<!\p{L})(?:$ISO_PATTERN)(?!\p{L}))\s*([+-])?\s*($NUMBER_PATTERN)(?!\p{L}|\d|[.,]\d)""",
    )
    private val NUMBER_BEFORE_CURRENCY_REGEX = Regex(
        """(?<!\p{L}|\d|[.,])$PREFIX_SIGN_PATTERN($NUMBER_PATTERN)\s*($SYMBOL_PATTERN|(?<!\p{L})(?:$ISO_PATTERN)(?!\p{L}))(?!\p{L})""",
    )
    private val STANDALONE_DECIMAL_REGEX = Regex(
        """(?<!\p{L}|\d|[.,])([+-])?((?:\d{1,3}(?:[.,]\d{3})+|\d{1,7})[.,]\d{2})(?!\p{L}|\d|[.,]\d)""",
    )
    private val STANDALONE_NUMBER_REGEX = Regex(
        """(?<!\p{L}|\d|[.,])([+-])?((?:\d{1,3}(?:[.,]\d{3})+|\d{1,7})(?:[.,]\d{1,2})?)(?!\p{L}|\d|[.,]\d)""",
    )

    private val INCOME_KEYWORD_REGEX = Regex(
        """(?i)\b(?:received|credited|refund(?:ed)?|reimburs(?:ed|ement)|salary|deposit(?:ed)?|you\s+got|ricevuto|accredit[oa](?:to)?|rimborso|stipendio|entrata|recibid[oa]|abonad[oa]|abono|reembolso|n[oó]mina|ingreso)\b""",
    )

    private val PRIMARY_MERCHANT_PREP_REGEX = Regex(
        """(?i)\b(?:at|presso|en|chez|merchant|esercente|comercio)\s*:?\s*([^.,;!?\n]+)""",
    )
    private val SECONDARY_MERCHANT_PREP_REGEX = Regex(
        """(?i)\b(?:da|from|to|for|per|para|de|a)\s+([^.,;!?\n]+)""",
    )
    private val TRAILING_CLAUSE_REGEX = Regex(
        """(?i)\s+(?:on\s+\d|il\s+\d|el\s+\d|del\s+\d|with\s+card|con\s+carta|con\s+tarjeta|using\s+|via\s+|tramite\s+|ending\s+in|ends\s+in|termina\s+).*$""",
    )
    private val LEADING_BOILERPLATE_REGEX = Regex(
        """(?i)^(?:you\s+)?(?:paid|spent|sent|received|credited|purchase(?:d)?|payment|charge(?:d)?|pagato|speso|inviato|ricevuto|accredito|acquisto|pagamento|addebito|entrata|pagado|gastado|enviado|recibido|compra|pago|cargo|ingreso|abono|bonifico|transferencia)\b[\s:,-]*(?:of|di|de)?\s*""",
    )

    private data class AmountMatch(
        val amount: String,
        val currencyHint: String?,
        val sign: String?,
        val range: IntRange,
    )

    fun parse(text: String?, subject: String? = null): ParsedQuickEntry? {
        val cleanedText = cleanInput(text, MAX_RAW_TEXT_LENGTH)
        val cleanedSubject = cleanInput(subject, MAX_SUBJECT_LENGTH)
        if (cleanedText == null && cleanedSubject == null) return null

        val primarySource = cleanedText ?: cleanedSubject!!
        val amountMatchFromText = cleanedText?.let(::findAmount)
        val amountMatchFromSubject = if (amountMatchFromText == null) {
            cleanedSubject?.let(::findAmount)
        } else {
            null
        }
        val matchedAmount = amountMatchFromText ?: amountMatchFromSubject

        val combinedForKind = listOfNotNull(cleanedSubject, cleanedText).joinToString(" ")
        val action = detectAction(combinedForKind, matchedAmount?.sign)

        val description = when {
            cleanedText != null -> extractDescription(
                source = cleanedText,
                amountRange = amountMatchFromText?.range,
                fallbackSubject = cleanedSubject,
            )

            else -> extractDescription(
                source = primarySource,
                amountRange = amountMatchFromSubject?.range,
                fallbackSubject = null,
            )
        }

        val prefill = QuickEntryPrefill(
            amount = matchedAmount?.amount,
            description = description,
            currencyHint = matchedAmount?.currencyHint,
        ).takeUnless(QuickEntryPrefill::isEmpty) ?: return null

        return ParsedQuickEntry(
            action = action,
            prefill = prefill,
        )
    }

    private fun cleanInput(raw: String?, maxLength: Int): String? {
        val capped = raw?.take(maxLength) ?: return null
        val noUrls = URL_REGEX.replace(capped, " ")
        return DeepLinkParser.sanitizeText(noUrls, maxLength)
    }

    private fun findAmount(text: String): AmountMatch? {
        val masked = maskNoise(text)

        val tier1Matches = ArrayList<AmountMatch>()
        CURRENCY_BEFORE_NUMBER_REGEX.findAll(masked).forEach { match ->
            val sign = match.groupValues[1]
                .ifEmpty { match.groupValues[2] }
                .ifEmpty { match.groupValues[4] }
                .ifEmpty { null }
            val currencyToken = match.groupValues[3]
            val numberToken = match.groupValues[5]
            buildAmountMatch(numberToken, currencyToken, sign, match.range)?.let(tier1Matches::add)
        }
        NUMBER_BEFORE_CURRENCY_REGEX.findAll(masked).forEach { match ->
            val sign = match.groupValues[1]
                .ifEmpty { match.groupValues[2] }
                .ifEmpty { null }
            val numberToken = match.groupValues[3]
            val currencyToken = match.groupValues[4]
            buildAmountMatch(numberToken, currencyToken, sign, match.range)?.let(tier1Matches::add)
        }
        if (tier1Matches.isNotEmpty()) {
            return tier1Matches.minBy { it.range.first }
        }

        STANDALONE_DECIMAL_REGEX.findAll(masked).firstNotNullOfOrNull { match ->
            val sign = match.groupValues[1].ifEmpty { null }
            val numberToken = match.groupValues[2]
            buildAmountMatch(numberToken, null, sign, match.range)
        }?.let { return it }

        val wordCount = text.split(' ').count(String::isNotBlank)
        if (wordCount <= 6) {
            STANDALONE_NUMBER_REGEX.findAll(masked).firstNotNullOfOrNull { match ->
                val sign = match.groupValues[1].ifEmpty { null }
                val numberToken = match.groupValues[2]
                buildAmountMatch(numberToken, null, sign, match.range)
            }?.let { return it }
        }
        return null
    }

    private fun buildAmountMatch(
        numberToken: String,
        currencyToken: String?,
        sign: String?,
        range: IntRange,
    ): AmountMatch? {
        val currencyHint = currencyToken?.let(::resolveCurrencyHint)
        val preferEuropeanThousands = currencyHint != null &&
            currencyHint in EUROPEAN_THOUSANDS_CURRENCIES
        val normalized = DeepLinkParser.normalizeNumericAmount(
            raw = numberToken,
            preferEuropeanThousands = preferEuropeanThousands,
        ) ?: return null
        val decimal = normalized.toBigDecimalOrNull() ?: return null
        if (decimal <= BigDecimal.ZERO) return null
        if (decimal.scale() > Money.MAX_FRACTION_DIGITS) return null
        if (normalized.substringBefore('.').length > MAX_INTEGER_DIGITS) return null
        return AmountMatch(
            amount = normalized,
            currencyHint = currencyHint,
            sign = sign,
            range = range,
        )
    }

    private fun resolveCurrencyHint(token: String): String? {
        val trimmed = token.trim()
        SYMBOL_TO_CURRENCY.entries.firstOrNull { it.key.equals(trimmed, ignoreCase = true) }
            ?.let { return it.value }
        val upper = trimmed.uppercase(Locale.ROOT)
        return upper.takeIf { it in COMMON_ISO_CODES }
    }

    private fun maskNoise(text: String): String {
        val chars = text.toCharArray()
        for (pattern in NOISE_PATTERNS) {
            pattern.findAll(text).forEach { match ->
                for (i in match.range) {
                    chars[i] = ' '
                }
            }
        }
        return String(chars)
    }

    private fun detectAction(text: String, sign: String?): QuickEntryAction = when {
        sign == "+" -> QuickEntryAction.INCOME
        sign == "-" -> QuickEntryAction.EXPENSE
        INCOME_KEYWORD_REGEX.containsMatchIn(text) -> QuickEntryAction.INCOME
        else -> QuickEntryAction.EXPENSE
    }

    private fun extractDescription(
        source: String,
        amountRange: IntRange?,
        fallbackSubject: String?,
    ): String? {
        val withoutAmount = if (amountRange != null) {
            (source.substring(0, amountRange.first) + " " + source.substring(amountRange.last + 1))
                .replace(Regex("""\s+"""), " ")
                .trim()
        } else {
            source
        }

        val afterAmount = if (amountRange != null && amountRange.last + 1 < source.length) {
            source.substring(amountRange.last + 1).trim()
        } else {
            withoutAmount
        }

        val merchant = extractMerchantByPreposition(afterAmount)
            ?: extractMerchantByPreposition(withoutAmount)
        if (!merchant.isNullOrBlank()) {
            return merchant.take(MAX_DESCRIPTION_LENGTH).trim()
        }

        val stripped = stripBoilerplate(withoutAmount)
        if (!stripped.isNullOrBlank()) {
            return stripped.take(MAX_DESCRIPTION_LENGTH).trim()
        }

        val fallback = fallbackSubject?.let { subject ->
            val subjectAmount = findAmount(subject)
            val withoutSubjectAmount = if (subjectAmount != null) {
                (subject.substring(0, subjectAmount.range.first) + " " +
                    subject.substring(subjectAmount.range.last + 1)).trim()
            } else {
                subject
            }
            stripBoilerplate(withoutSubjectAmount)
        }
        return fallback?.take(MAX_DESCRIPTION_LENGTH)?.trim()
    }

    private fun extractMerchantByPreposition(text: String): String? {
        val match = PRIMARY_MERCHANT_PREP_REGEX.find(text)
            ?: SECONDARY_MERCHANT_PREP_REGEX.find(text)
            ?: return null
        val candidate = match.groupValues[1]
            .replace(TRAILING_CLAUSE_REGEX, "")
            .trim()
            .trim('-', ':', ',', '.', ';', '·', '•')
            .trim()
        return candidate.takeIf { it.any(Char::isLetterOrDigit) }
    }

    private fun stripBoilerplate(text: String): String? {
        var current = text.replace(TRAILING_CLAUSE_REGEX, "").trim()
        repeat(2) {
            val updated = LEADING_BOILERPLATE_REGEX.replaceFirst(current, "").trim()
            if (updated == current) return@repeat
            current = updated
        }
        current = current.trim('-', '+', ':', ',', '.', ';', '·', '•', '(', ')').trim()
        return current.takeIf { it.any(Char::isLetterOrDigit) }
    }
}

package it.rfmariano.denaro.quickentry

import android.net.Uri
import it.rfmariano.denaro.data.finance.Money
import java.math.BigDecimal
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

object DeepLinkParser {
    const val SCHEME = "denaro"
    private const val MAX_URI_LENGTH = 2_000
    private const val MAX_DESCRIPTION_LENGTH = 200
    private const val MAX_QUERY_PARAM_LENGTH = 120
    private const val MAX_INTEGER_DIGITS = 15
    private const val MIN_DATE_YEAR = 1900
    private const val MAX_DATE_YEAR = 2100

    fun parse(
        uri: Uri?,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ParsedQuickEntry? = parseUriString(uri?.toString(), nowMillis, zoneId)

    internal fun parseUriString(
        rawUri: String?,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ParsedQuickEntry? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_URI_LENGTH }
            ?: return null
        val schemePrefix = "$SCHEME://"
        if (!trimmed.startsWith(schemePrefix, ignoreCase = true)) return null

        val withoutScheme = trimmed.substring(schemePrefix.length)
        val withoutFragment = withoutScheme.substringBefore('#')
        val queryStart = withoutFragment.indexOf('?')
        val authorityAndPath = if (queryStart >= 0) {
            withoutFragment.substring(0, queryStart)
        } else {
            withoutFragment
        }
        val rawQuery = if (queryStart >= 0) {
            withoutFragment.substring(queryStart + 1)
        } else {
            ""
        }

        val pathParts = authorityAndPath.split('/')
        val host = pathParts.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        if (host.isEmpty()) return null
        val pathSegments = pathParts.drop(1)
            .filter(String::isNotEmpty)
            .map { decodeComponent(it).lowercase(Locale.ROOT) }
        val params = parseQueryParams(rawQuery)

        val action = resolveAction(host, pathSegments, params["type"]) ?: return null

        val amount = parsePositiveAmount(params["amount"])
        val description = firstParam(params, "description", "desc", "note", "memo", "title")
            ?.let { sanitizeText(it, MAX_DESCRIPTION_LENGTH) }
        val accountQuery = when (action) {
            QuickEntryAction.TRANSFER -> firstParam(
                params,
                "from",
                "fromaccount",
                "from_account",
                "fromaccountid",
                "from_account_id",
                "account",
                "accountid",
                "account_id",
            )

            else -> firstParam(params, "account", "accountid", "account_id")
        }?.let { sanitizeText(it, MAX_QUERY_PARAM_LENGTH) }

        val destinationAccountQuery = if (action == QuickEntryAction.TRANSFER) {
            firstParam(
                params,
                "to",
                "toaccount",
                "to_account",
                "toaccountid",
                "to_account_id",
                "destination",
                "destinationaccount",
                "destination_account",
            )?.let { sanitizeText(it, MAX_QUERY_PARAM_LENGTH) }
        } else {
            null
        }

        val categoryQuery = if (action == QuickEntryAction.INCOME || action == QuickEntryAction.EXPENSE) {
            firstParam(params, "category", "categoryid", "category_id")
                ?.let { sanitizeText(it, MAX_QUERY_PARAM_LENGTH) }
        } else {
            null
        }

        val counterpartyQuery = if (action == QuickEntryAction.BORROW || action == QuickEntryAction.LEND) {
            firstParam(
                params,
                "counterparty",
                "counterpartyid",
                "counterparty_id",
                "person",
                "contact",
            )?.let { sanitizeText(it, MAX_QUERY_PARAM_LENGTH) }
        } else {
            null
        }

        val scheduled = (action == QuickEntryAction.INCOME || action == QuickEntryAction.EXPENSE) &&
            parseBoolean(params["scheduled"])
        val occurredAtMillis = parseDateMillis(
            rawDate = params["date"],
            nowMillis = nowMillis,
            zoneId = zoneId,
            startOfDay = scheduled,
        )

        val prefill = QuickEntryPrefill(
            amount = amount,
            description = description,
            accountQuery = accountQuery,
            destinationAccountQuery = destinationAccountQuery,
            categoryQuery = categoryQuery,
            counterpartyQuery = counterpartyQuery,
            occurredAtMillis = occurredAtMillis,
            scheduled = scheduled,
        ).takeUnless(QuickEntryPrefill::isEmpty)

        return ParsedQuickEntry(action = action, prefill = prefill)
    }

    private fun resolveAction(
        host: String,
        pathSegments: List<String>,
        typeParam: String?,
    ): QuickEntryAction? {
        parseActionToken(host)?.let { hostAction ->
            return if (pathSegments.isEmpty()) hostAction else null
        }
        if (host != "add" && host != "new" && host != "transaction") {
            return null
        }
        if (pathSegments.size > 1) return null
        val pathType = pathSegments.firstOrNull()
        val rawType = pathType ?: typeParam
        return if (rawType.isNullOrBlank()) {
            QuickEntryAction.EXPENSE
        } else {
            parseActionToken(rawType.trim().lowercase(Locale.ROOT))
        }
    }

    private fun parseActionToken(token: String): QuickEntryAction? = when (token) {
        "expense" -> QuickEntryAction.EXPENSE
        "income" -> QuickEntryAction.INCOME
        "transfer" -> QuickEntryAction.TRANSFER
        "debt", "borrow", "borrowed" -> QuickEntryAction.BORROW
        "credit", "lend", "lent" -> QuickEntryAction.LEND
        else -> null
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val eqIndex = pair.indexOf('=')
            val rawKey = if (eqIndex >= 0) pair.substring(0, eqIndex) else pair
            val rawValue = if (eqIndex >= 0) pair.substring(eqIndex + 1) else ""
            val key = decodeComponent(rawKey).trim().lowercase(Locale.ROOT)
            val value = decodeComponent(rawValue).trim()
            if (key.isNotEmpty() && value.isNotEmpty() && !result.containsKey(key)) {
                result[key] = value
            }
        }
        return result
    }

    private fun firstParam(params: Map<String, String>, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { params[it]?.takeIf(String::isNotBlank) }

    private fun decodeComponent(raw: String): String =
        runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()) }.getOrDefault(raw)

    private fun parsePositiveAmount(raw: String?): String? {
        val candidate = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        if (candidate.startsWith('-')) return null
        val unsigned = candidate.removePrefix("+").trim()
        val normalized = normalizeNumericAmount(unsigned) ?: return null
        val decimal = normalized.toBigDecimalOrNull() ?: return null
        if (decimal <= BigDecimal.ZERO) return null
        if (decimal.scale() > Money.MAX_FRACTION_DIGITS) return null
        val integerPart = normalized.substringBefore('.')
        if (integerPart.length > MAX_INTEGER_DIGITS) return null
        return normalized
    }

    private fun parseDateMillis(
        rawDate: String?,
        nowMillis: Long,
        zoneId: ZoneId,
        startOfDay: Boolean,
    ): Long? {
        val text = rawDate?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val date = runCatching { LocalDate.parse(text) }.getOrNull() ?: return null
        if (date.year !in MIN_DATE_YEAR..MAX_DATE_YEAR) return null
        return runCatching {
            if (startOfDay) {
                date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            } else {
                val time = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalTime()
                date.atTime(time).atZone(zoneId).toInstant().toEpochMilli()
            }
        }.getOrNull()
    }

    private fun parseBoolean(raw: String?): Boolean = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "true", "1", "yes" -> true
        else -> false
    }

    internal fun sanitizeText(raw: String, maxLength: Int): String? {
        val cleaned = buildString(raw.length) {
            var previousSpace = true
            for (ch in raw) {
                when {
                    ch == '\r' || ch == '\n' || ch == '\t' || ch.isWhitespace() -> {
                        if (!previousSpace) {
                            append(' ')
                            previousSpace = true
                        }
                    }

                    ch.isISOControl() -> Unit
                    else -> {
                        append(ch)
                        previousSpace = false
                    }
                }
            }
        }.trim()
        return cleaned.takeIf(String::isNotEmpty)?.take(maxLength)?.trim()
    }

    internal fun normalizeNumericAmount(
        raw: String,
        preferEuropeanThousands: Boolean = false,
    ): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        for (ch in text) {
            if (!ch.isDigit() && ch != '.' && ch != ',') return null
        }
        val dotCount = text.count { it == '.' }
        val commaCount = text.count { it == ',' }

        val normalized = when {
            dotCount > 0 && commaCount > 0 -> {
                val lastDot = text.lastIndexOf('.')
                val lastComma = text.lastIndexOf(',')
                val (decimalIndex, thousandSeparator) = if (lastComma > lastDot) {
                    lastComma to '.'
                } else {
                    lastDot to ','
                }
                val integerPart = text.substring(0, decimalIndex)
                val fractionPart = text.substring(decimalIndex + 1)
                if (
                    fractionPart.isEmpty() ||
                    !fractionPart.all(Char::isDigit) ||
                    !isGroupedNumber(integerPart, thousandSeparator)
                ) {
                    return null
                }
                "${integerPart.replace(thousandSeparator.toString(), "")}.$fractionPart"
            }

            commaCount > 1 -> {
                if (isGroupedNumber(text, ',')) text.replace(",", "") else return null
            }

            dotCount > 1 -> {
                if (isGroupedNumber(text, '.')) text.replace(".", "") else return null
            }

            commaCount == 1 -> {
                val afterComma = text.substringAfter(',')
                val beforeComma = text.substringBefore(',')
                when {
                    afterComma.isEmpty() -> return null
                    afterComma.length == 3 &&
                        beforeComma.length in 1..3 &&
                        beforeComma != "0" &&
                        !beforeComma.startsWith('0') -> beforeComma + afterComma

                    else -> "$beforeComma.$afterComma"
                }
            }

            dotCount == 1 -> {
                val afterDot = text.substringAfter('.')
                val beforeDot = text.substringBefore('.')
                when {
                    afterDot.isEmpty() -> return null
                    preferEuropeanThousands &&
                        afterDot.length == 3 &&
                        beforeDot.length in 1..3 &&
                        beforeDot != "0" &&
                        !beforeDot.startsWith('0') -> beforeDot + afterDot

                    else -> text
                }
            }

            else -> text
        }

        if (normalized.count { it == '.' } > 1) return null
        val decimal = normalized.toBigDecimalOrNull() ?: return null
        if (decimal <= BigDecimal.ZERO) return null
        return normalized
    }

    private fun isGroupedNumber(text: String, separator: Char): Boolean {
        val parts = text.split(separator)
        if (parts.size < 2) return false
        val first = parts.first()
        if (first.length !in 1..3 || first.startsWith('0') || !first.all(Char::isDigit)) {
            return false
        }
        return parts.drop(1).all { it.length == 3 && it.all(Char::isDigit) }
    }
}

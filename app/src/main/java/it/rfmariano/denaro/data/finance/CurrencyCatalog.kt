package it.rfmariano.denaro.data.finance

import java.time.LocalDate
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import android.icu.util.Currency as IcuCurrency

data class CurrencyEntry(
    val code: String,
    val displayName: String,
)

object CurrencyCatalog {
    val SeedCurrencies = listOf("EUR", "USD", "GBP")

    const val MAX_PREFERRED_ENTRIES = 6

    private val SpecialPurposeCurrencies = setOf(
        "BOV", "CHE", "CHW", "CLF", "COU", "MXV", "USN", "USS", "UYI",
        "XAD", "XAG", "XAU", "XBA", "XBB", "XBC", "XBD", "XDR", "XFO", "XFU",
        "XPD", "XPT", "XSU", "XTS", "XUA", "XXX",
    )

    private data class AvailableKey(
        val includeAll: Boolean,
        val day: LocalDate?,
    )

    private data class BaseEntriesKey(
        val localeTag: String,
        val includeAll: Boolean,
        val day: LocalDate?,
    )

    private val availableCurrenciesCache = ConcurrentHashMap<AvailableKey, Map<String, Currency>>()
    private val baseEntriesCache = ConcurrentHashMap<BaseEntriesKey, List<CurrencyEntry>>()

    private fun availableCurrencies(includeAll: Boolean): Map<String, Currency> {
        val day = if (includeAll) null else LocalDate.now()
        val key = AvailableKey(includeAll = includeAll, day = day)
        return availableCurrenciesCache.computeIfAbsent(key) {
            val today = if (includeAll) null else Date()
            val result = LinkedHashMap<String, Currency>()
            for (currency in Currency.getAvailableCurrencies()) {
                val code = currency.currencyCode
                if (includeAll || (
                        code !in SpecialPurposeCurrencies &&
                            IcuCurrency.isAvailable(code, today, today)
                        )
                ) {
                    result[code] = currency
                }
            }
            result
        }
    }

    private fun baseEntries(locale: Locale, includeAll: Boolean): List<CurrencyEntry> {
        val day = if (includeAll) null else LocalDate.now()
        val key = BaseEntriesKey(
            localeTag = locale.toLanguageTag(),
            includeAll = includeAll,
            day = day,
        )
        return baseEntriesCache.computeIfAbsent(key) {
            availableCurrencies(includeAll).values
                .map { CurrencyEntry(it.currencyCode, it.getDisplayName(locale)) }
                .sortedWith(compareBy({ it.displayName.lowercase(locale) }, { it.code }))
        }
    }

    fun localeCurrencyCode(locale: Locale = Locale.getDefault()): String? =
        runCatching { Currency.getInstance(locale).currencyCode }.getOrNull()

    fun automaticDefault(
        usedCurrencies: Collection<String>,
        locale: Locale = Locale.getDefault(),
        includeAll: Boolean = false,
    ): String {
        val availableCodes = availableCurrencies(includeAll).keys
        return preferredCodes(usedCurrencies, locale).firstOrNull { it in availableCodes }
            ?: availableCodes.firstOrNull()
            ?: SeedCurrencies.first()
    }

    fun preferredCodes(
        usedCurrencies: Collection<String>,
        locale: Locale = Locale.getDefault(),
    ): List<String> {
        val preferred = LinkedHashSet<String>()
        usedCurrencies
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .forEach { preferred.add(it.key) }
        localeCurrencyCode(locale)?.let { preferred.add(it) }
        preferred.addAll(SeedCurrencies)
        return preferred.toList().take(MAX_PREFERRED_ENTRIES)
    }

    fun entries(
        locale: Locale = Locale.getDefault(),
        includeAll: Boolean = false,
        preferredCodes: List<String> = emptyList(),
    ): List<CurrencyEntry> {
        val base = baseEntries(locale, includeAll)
        if (preferredCodes.isEmpty()) return base
        val preferredSet = preferredCodes.toSet()
        val byCode = HashMap<String, CurrencyEntry>(preferredSet.size)
        val rest = ArrayList<CurrencyEntry>(base.size)
        for (entry in base) {
            if (entry.code in preferredSet) {
                byCode[entry.code] = entry
            } else {
                rest.add(entry)
            }
        }
        val preferred = preferredCodes.mapNotNull(byCode::get)
        return preferred + rest
    }

    fun isValid(code: String): Boolean =
        code.length == 3 &&
                code == code.uppercase(Locale.ROOT) &&
                runCatching { Currency.getInstance(code) }.isSuccess

    fun matches(entry: CurrencyEntry, query: String): Boolean =
        query.isBlank() ||
                entry.code.contains(query, ignoreCase = true) ||
                entry.displayName.contains(query, ignoreCase = true)
}

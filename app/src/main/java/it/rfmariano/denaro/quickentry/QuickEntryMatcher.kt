package it.rfmariano.denaro.quickentry

import it.rfmariano.denaro.data.finance.AccountSummary
import it.rfmariano.denaro.data.finance.CategorySummary
import it.rfmariano.denaro.data.finance.CounterpartySummary
import it.rfmariano.denaro.data.local.TransactionType
import java.text.Normalizer
import java.util.Locale

object QuickEntryMatcher {
    private val COMBINING_DIACRITICS_REGEX = Regex("\\p{Mn}+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val HIERARCHY_SEPARATORS = listOf(" / ", "/", " > ", ">", " · ", "·", ": ", ":")

    fun matchAccount(
        accounts: List<AccountSummary>,
        query: String?,
    ): AccountSummary? {
        val trimmed = query?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val active = accounts.filter { it.archivedAt == null }
        active.firstOrNull { it.id == trimmed }?.let { return it }
        val normalizedQuery = normalize(trimmed)
        return active.firstOrNull { normalize(it.name) == normalizedQuery }
    }

    fun matchAccountByCurrency(
        accounts: List<AccountSummary>,
        currencyCode: String?,
        preferredAccountId: String? = null,
    ): AccountSummary? {
        val code = currencyCode?.trim()?.uppercase(Locale.ROOT)?.takeIf(String::isNotEmpty)
            ?: return null
        val matching = accounts.filter {
            it.archivedAt == null && it.currency.equals(code, ignoreCase = true)
        }
        if (matching.isEmpty()) return null
        preferredAccountId?.let { preferred ->
            matching.firstOrNull { it.id == preferred }?.let { return it }
        }
        return matching.firstOrNull { !it.isSavings } ?: matching.first()
    }

    fun matchCategory(
        categories: List<CategorySummary>,
        type: TransactionType,
        query: String?,
    ): CategorySummary? {
        val trimmed = query?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val eligible = categories.filter { it.archivedAt == null && it.type == type }
        eligible.firstOrNull { it.id == trimmed }?.let { return it }

        val byId = eligible.associateBy(CategorySummary::id)
        val normalizedQuery = normalize(trimmed)

        // Support hierarchical queries like "Food / Groceries" or "Food: Groceries".
        for (separator in HIERARCHY_SEPARATORS) {
            if (trimmed.contains(separator)) {
                val parts = trimmed.split(separator, limit = 2)
                if (parts.size == 2) {
                    val parentQuery = normalize(parts[0])
                    val childQuery = normalize(parts[1])
                    if (parentQuery.isNotEmpty() && childQuery.isNotEmpty()) {
                        eligible.firstOrNull { category ->
                            val parentName = category.parentId?.let { byId[it]?.name }
                            parentName != null &&
                                normalize(parentName) == parentQuery &&
                                normalize(category.name) == childQuery
                        }?.let { return it }
                    }
                }
            }
        }

        // Prefer top-level exact name match first, then subcategory exact name match.
        eligible.firstOrNull { it.parentId == null && normalize(it.name) == normalizedQuery }
            ?.let { return it }
        return eligible.firstOrNull { normalize(it.name) == normalizedQuery }
    }

    fun matchCounterparty(
        counterparties: List<CounterpartySummary>,
        query: String?,
    ): CounterpartySummary? {
        val trimmed = query?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val active = counterparties.filter { it.archivedAt == null }
        active.firstOrNull { it.id == trimmed }?.let { return it }
        val normalizedQuery = normalize(trimmed)
        return active.firstOrNull { normalize(it.name) == normalizedQuery }
    }

    private fun normalize(value: String): String = Normalizer.normalize(
        value.trim().lowercase(Locale.ROOT),
        Normalizer.Form.NFD,
    )
        .replace(COMBINING_DIACRITICS_REGEX, "")
        .replace(WHITESPACE_REGEX, " ")
        .trim()
}

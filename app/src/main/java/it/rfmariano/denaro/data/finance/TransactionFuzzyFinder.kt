package it.rfmariano.denaro.data.finance

import java.math.BigDecimal
import java.text.Normalizer
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

data class TransactionSearchMatch(
    val item: ActivityItem,
    val score: Int,
    val descriptionMatchIndices: Set<Int> = emptySet(),
    val categoryMatchIndices: Set<Int> = emptySet(),
    val categoryParentMatchIndices: Set<Int> = emptySet(),
    val accountMatchIndices: Set<Int> = emptySet(),
    val counterpartyAccountMatchIndices: Set<Int> = emptySet(),
    val kindLabelMatchIndices: Set<Int> = emptySet(),
)

private val COMBINING_DIACRITICS_REGEX = Regex("\\p{Mn}+")
private val WHITESPACE_REGEX = Regex("\\s+")
private val CURRENCY_SYMBOL_PREFIX_SUFFIX = setOf(
    '€', '$', '£', '¥', '₹', '₽', '₩', '₺', '₴', '₫', '₱', '₪', '¢', '฿', '₦', '₡', '₫',
)

private const val NEG_INF = Int.MIN_VALUE / 4

internal data class WordSpan(
    val start: Int,
    val end: Int,
)

internal class NormalizedText(
    val original: String,
    val normalized: String,
    val originalIndices: IntArray,
    val wordStarts: BooleanArray,
    val words: List<WordSpan>,
)

internal data class FieldMatch(
    val score: Int,
    val matchedOriginalIndices: IntArray,
)

internal fun normalizeSearchText(text: String): NormalizedText {
    if (text.isEmpty()) {
        return NormalizedText(
            original = "",
            normalized = "",
            originalIndices = IntArray(0),
            wordStarts = BooleanArray(0),
            words = emptyList(),
        )
    }
    val normBuilder = StringBuilder(text.length)
    val indexList = ArrayList<Int>(text.length)
    val wordStartList = ArrayList<Boolean>(text.length)

    var prevWasSeparator = true
    var prevWasLower = false

    for (i in text.indices) {
        val originalChar = text[i]
        if (Character.getType(originalChar) == Character.NON_SPACING_MARK.toInt()) {
            continue
        }
        val decomposed = Normalizer.normalize(originalChar.toString(), Normalizer.Form.NFD)
            .replace(COMBINING_DIACRITICS_REGEX, "")
            .lowercase(Locale.ROOT)
        if (decomposed.isEmpty()) continue

        val isAlnum = originalChar.isLetterOrDigit()
        val isUpper = originalChar.isUpperCase()
        val isCamelBoundary = prevWasLower && isUpper

        for (k in decomposed.indices) {
            val ch = decomposed[k]
            normBuilder.append(ch)
            indexList.add(i)
            val startsWord = k == 0 && isAlnum && (prevWasSeparator || isCamelBoundary)
            wordStartList.add(startsWord)
        }

        prevWasSeparator = !isAlnum
        prevWasLower = originalChar.isLowerCase()
    }

    val normalized = normBuilder.toString()
    val words = extractWords(normalized)
    return NormalizedText(
        original = text,
        normalized = normalized,
        originalIndices = indexList.toIntArray(),
        wordStarts = wordStartList.toBooleanArray(),
        words = words,
    )
}

private fun extractWords(normalized: String): List<WordSpan> {
    val words = ArrayList<WordSpan>()
    var start = -1
    for (i in normalized.indices) {
        if (normalized[i].isLetterOrDigit()) {
            if (start < 0) start = i
        } else if (start >= 0) {
            words.add(WordSpan(start, i))
            start = -1
        }
    }
    if (start >= 0) {
        words.add(WordSpan(start, normalized.length))
    }
    return words
}

internal fun formatPlainAmount(amountMinor: Long, fractionDigits: Int): String {
    val absMinor = if (amountMinor == Long.MIN_VALUE) Long.MAX_VALUE else abs(amountMinor)
    return BigDecimal.valueOf(absMinor, fractionDigits).toPlainString()
}

internal fun formatTrimmedAmount(amountMinor: Long, fractionDigits: Int): String {
    val absMinor = if (amountMinor == Long.MIN_VALUE) Long.MAX_VALUE else abs(amountMinor)
    return BigDecimal.valueOf(absMinor, fractionDigits)
        .stripTrailingZeros()
        .toPlainString()
}

internal class IndexedActivityItem(
    val item: ActivityItem,
    val description: NormalizedText?,
    val categoryName: NormalizedText?,
    val categoryParentName: NormalizedText?,
    val accountName: NormalizedText,
    val counterpartyAccountName: NormalizedText?,
    val externalCounterpartyName: NormalizedText?,
    val kindLabel: NormalizedText?,
    val plainAmount: String,
    val trimmedAmount: String,
    val currencyLower: String,
    val monthNumber: Int,
)

class TransactionSearchIndex private constructor(
    private val entries: List<IndexedActivityItem>,
    private val monthLabels: Array<List<NormalizedText>>,
) {
    val totalCount: Int get() = entries.size

    fun search(
        query: String,
        kindFilter: ActivityKind? = null,
        accountIdFilter: String? = null,
        limit: Int = Int.MAX_VALUE,
    ): List<TransactionSearchMatch> {
        val filteredEntries = entries.asSequence()
            .filter { entry ->
                (kindFilter == null || entry.item.kind == kindFilter) &&
                        (
                                accountIdFilter == null ||
                                        entry.item.accountId == accountIdFilter ||
                                        entry.item.counterpartyAccountId == accountIdFilter
                                )
            }

        val normalizedQuery = normalizeQuery(query)
        if (normalizedQuery.isEmpty()) {
            return filteredEntries
                .take(limit)
                .map { TransactionSearchMatch(item = it.item, score = 0) }
                .toList()
        }

        val tokens = normalizedQuery.split(WHITESPACE_REGEX).filter(String::isNotEmpty)
        if (tokens.isEmpty()) {
            return filteredEntries
                .take(limit)
                .map { TransactionSearchMatch(item = it.item, score = 0) }
                .toList()
        }

        val matches = ArrayList<TransactionSearchMatch>()
        for (entry in filteredEntries) {
            val match = scoreEntry(entry, normalizedQuery, tokens, monthLabels)
            if (match != null) {
                matches.add(match)
            }
        }

        matches.sortWith(
            compareByDescending<TransactionSearchMatch> { it.score }
                .thenByDescending { it.item.occurredAt }
                .thenByDescending { it.item.id },
        )
        return if (matches.size > limit) matches.subList(0, limit) else matches
    }

    companion object {
        fun build(
            items: List<ActivityItem>,
            kindLabels: Map<ActivityKind, String> = defaultKindLabels(),
            locale: Locale = Locale.getDefault(),
        ): TransactionSearchIndex {
            val normalizedKindLabels = kindLabels.mapValues { (_, label) ->
                normalizeSearchText(label)
            }
            val monthLabels = buildMonthLabels(locale)
            val indexed = items.map { item ->
                val month = item.localDate.extractMonthNumber()
                IndexedActivityItem(
                    item = item,
                    description = item.description?.takeIf(String::isNotBlank)
                        ?.let(::normalizeSearchText),
                    categoryName = item.categoryName?.takeIf(String::isNotBlank)
                        ?.let(::normalizeSearchText),
                    categoryParentName = item.categoryParentName?.takeIf(String::isNotBlank)
                        ?.let(::normalizeSearchText),
                    accountName = normalizeSearchText(item.accountName),
                    counterpartyAccountName = item.counterpartyAccountName
                        ?.takeIf(String::isNotBlank)
                        ?.let(::normalizeSearchText),
                    externalCounterpartyName = item.externalCounterpartyName
                        ?.takeIf(String::isNotBlank)
                        ?.let(::normalizeSearchText),
                    kindLabel = normalizedKindLabels[item.kind],
                    plainAmount = formatPlainAmount(item.amountMinor, item.fractionDigits),
                    trimmedAmount = formatTrimmedAmount(item.amountMinor, item.fractionDigits),
                    currencyLower = item.currency.lowercase(Locale.ROOT),
                    monthNumber = month,
                )
            }
            return TransactionSearchIndex(indexed, monthLabels)
        }

        private fun defaultKindLabels(): Map<ActivityKind, String> = mapOf(
            ActivityKind.INCOME to "Income",
            ActivityKind.EXPENSE to "Expense",
            ActivityKind.TRANSFER to "Transfer",
            ActivityKind.ADJUSTMENT to "Balance adjustment",
            ActivityKind.DEBT to "Debt",
        )

        private fun buildMonthLabels(locale: Locale): Array<List<NormalizedText>> {
            val locales = linkedSetOf(locale, Locale.ENGLISH)
            return Array(13) { monthValue ->
                if (monthValue == 0) {
                    emptyList()
                } else {
                    val month = Month.of(monthValue)
                    locales.flatMap { loc ->
                        listOf(
                            month.getDisplayName(TextStyle.FULL, loc),
                            month.getDisplayName(TextStyle.SHORT, loc),
                        )
                    }
                        .map(::normalizeSearchText)
                        .distinctBy(NormalizedText::normalized)
                        .filter { it.normalized.isNotEmpty() }
                }
            }
        }
    }
}

fun fuzzySearchTransactions(
    items: List<ActivityItem>,
    query: String,
    kindFilter: ActivityKind? = null,
    accountIdFilter: String? = null,
    kindLabels: Map<ActivityKind, String> = mapOf(
        ActivityKind.INCOME to "Income",
        ActivityKind.EXPENSE to "Expense",
        ActivityKind.TRANSFER to "Transfer",
        ActivityKind.ADJUSTMENT to "Balance adjustment",
        ActivityKind.DEBT to "Debt",
    ),
    locale: Locale = Locale.getDefault(),
): List<TransactionSearchMatch> =
    TransactionSearchIndex.build(items, kindLabels, locale)
        .search(query, kindFilter, accountIdFilter)

private fun normalizeQuery(query: String): String = Normalizer.normalize(
    query.trim().lowercase(Locale.ROOT),
    Normalizer.Form.NFD,
).replace(COMBINING_DIACRITICS_REGEX, "")

private fun String.extractMonthNumber(): Int {
    if (length < 7 || this[4] != '-') return 0
    return substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: 0
}

private enum class MatchedFieldKind {
    DESCRIPTION,
    CATEGORY,
    CATEGORY_PARENT,
    ACCOUNT,
    COUNTERPARTY_ACCOUNT,
    EXTERNAL_COUNTERPARTY,
    KIND_LABEL,
    AMOUNT,
    DATE,
}

private fun scoreEntry(
    entry: IndexedActivityItem,
    fullNormalizedQuery: String,
    tokens: List<String>,
    monthLabels: Array<List<NormalizedText>>,
): TransactionSearchMatch? {
    var totalScore = 0
    val descriptionIndices = HashSet<Int>()
    val categoryIndices = HashSet<Int>()
    val categoryParentIndices = HashSet<Int>()
    val accountIndices = HashSet<Int>()
    val counterpartyAccountIndices = HashSet<Int>()
    val kindLabelIndices = HashSet<Int>()

    for (token in tokens) {
        var bestScore = 0
        var bestField: MatchedFieldKind? = null
        var bestIndices: IntArray? = null

        fun considerText(field: NormalizedText?, kind: MatchedFieldKind, weightPercent: Int) {
            if (field == null || field.normalized.isEmpty()) return
            val match = matchTextToken(token, field) ?: return
            val weighted = (match.score * weightPercent) / 100
            if (weighted > bestScore) {
                bestScore = weighted
                bestField = kind
                bestIndices = match.matchedOriginalIndices
            }
        }

        considerText(entry.description, MatchedFieldKind.DESCRIPTION, weightPercent = 100)
        considerText(entry.categoryName, MatchedFieldKind.CATEGORY, weightPercent = 88)
        considerText(entry.categoryParentName, MatchedFieldKind.CATEGORY_PARENT, weightPercent = 82)
        considerText(entry.accountName, MatchedFieldKind.ACCOUNT, weightPercent = 78)
        considerText(
            entry.counterpartyAccountName,
            MatchedFieldKind.COUNTERPARTY_ACCOUNT,
            weightPercent = 78,
        )
        considerText(
            entry.externalCounterpartyName,
            MatchedFieldKind.EXTERNAL_COUNTERPARTY,
            weightPercent = 82,
        )
        considerText(
            entry.kindLabel,
            MatchedFieldKind.KIND_LABEL,
            weightPercent = if (entry.description == null) 80 else 65,
        )

        val amountScore = matchAmountOrCurrency(token, entry)
        if (amountScore > 0) {
            val weighted = (amountScore * 84) / 100
            if (weighted > bestScore) {
                bestScore = weighted
                bestField = MatchedFieldKind.AMOUNT
                bestIndices = null
            }
        }

        val dateScore = matchDate(token, entry, monthLabels)
        if (dateScore > 0) {
            val weighted = (dateScore * 72) / 100
            if (weighted > bestScore) {
                bestScore = weighted
                bestField = MatchedFieldKind.DATE
                bestIndices = null
            }
        }

        if (bestField == null) return null

        totalScore += bestScore
        bestIndices?.let { indices ->
            when (bestField) {
                MatchedFieldKind.DESCRIPTION -> indices.forEach(descriptionIndices::add)
                MatchedFieldKind.CATEGORY -> indices.forEach(categoryIndices::add)
                MatchedFieldKind.CATEGORY_PARENT -> indices.forEach(categoryParentIndices::add)
                MatchedFieldKind.ACCOUNT -> indices.forEach(accountIndices::add)
                MatchedFieldKind.COUNTERPARTY_ACCOUNT ->
                    indices.forEach(counterpartyAccountIndices::add)

                MatchedFieldKind.KIND_LABEL -> indices.forEach(kindLabelIndices::add)
                else -> Unit
            }
        }
    }

    // Bonus when a multi-token query matches contiguously as a phrase in description.
    if (tokens.size > 1 && entry.description != null) {
        val phraseMatch = matchContiguousSubstring(fullNormalizedQuery, entry.description)
        if (phraseMatch != null) {
            totalScore += 35
            phraseMatch.matchedOriginalIndices.forEach(descriptionIndices::add)
        }
    }

    return TransactionSearchMatch(
        item = entry.item,
        score = totalScore,
        descriptionMatchIndices = descriptionIndices,
        categoryMatchIndices = categoryIndices,
        categoryParentMatchIndices = categoryParentIndices,
        accountMatchIndices = accountIndices,
        counterpartyAccountMatchIndices = counterpartyAccountIndices,
        kindLabelMatchIndices = kindLabelIndices,
    )
}

internal fun matchTextToken(token: String, field: NormalizedText): FieldMatch? {
    if (token.isEmpty() || field.normalized.isEmpty()) return null

    // Tier 1: exact / prefix / word-start / contiguous substring.
    matchContiguousSubstring(token, field)?.let { return it }

    // Tier 2: fzf-style subsequence alignment.
    if (token.length >= 2 && token.length <= field.normalized.length) {
        matchSubsequence(token, field)?.let { return it }
    }

    // Tier 3: typo-tolerant Damerau-Levenshtein match on words / word prefixes.
    if (token.length >= 3) {
        matchTypoWord(token, field)?.let { return it }
    }

    return null
}

private fun matchContiguousSubstring(token: String, field: NormalizedText): FieldMatch? {
    val target = field.normalized
    val m = token.length
    val n = target.length
    if (m > n) return null

    var bestPos = -1
    var bestScore = -1
    var searchFrom = 0
    while (searchFrom <= n - m) {
        val pos = target.indexOf(token, startIndex = searchFrom)
        if (pos < 0) break

        var score = 100
        if (n == m) score += 60
        if (pos == 0) score += 40
        if (field.wordStarts[pos]) score += 30
        val endPos = pos + m
        if (endPos == n || !target[endPos].isLetterOrDigit()) score += 15
        score += (m * 20) / n
        score -= minOf(pos, 15)

        if (score > bestScore) {
            bestScore = score
            bestPos = pos
        }
        searchFrom = pos + 1
    }

    if (bestPos < 0) return null
    val indices = IntArray(m) { offset -> field.originalIndices[bestPos + offset] }
    return FieldMatch(score = bestScore, matchedOriginalIndices = indices)
}

private fun isSubsequence(token: String, target: String): Boolean {
    var ti = 0
    for (j in target.indices) {
        if (target[j] == token[ti]) {
            ti++
            if (ti == token.length) return true
        }
    }
    return false
}

private fun matchSubsequence(token: String, field: NormalizedText): FieldMatch? {
    val target = field.normalized
    val m = token.length
    val n = minOf(target.length, 256)
    if (m > n || !isSubsequence(token, target.substring(0, n))) return null

    var prevRow = IntArray(n) { NEG_INF }
    var currRow = IntArray(n) { NEG_INF }
    val parent = IntArray(m * n) { -1 }

    // Row 0
    for (j in 0 until n) {
        if (target[j] == token[0]) {
            var score = 16
            if (j == 0) score += 20
            if (field.wordStarts[j]) score += 18
            score -= minOf(j, 12)
            prevRow[j] = score
        }
    }

    // Rows 1..m-1 with O(m * n) affine gap DP.
    for (i in 1 until m) {
        currRow.fill(NEG_INF)
        var bestGapScore = NEG_INF
        var bestGapJ = -1
        val tokenChar = token[i]

        for (j in i until n) {
            if (j >= 2) {
                val prevCandidate = prevRow[j - 2]
                if (bestGapScore > NEG_INF) {
                    bestGapScore -= 1 // gap extend penalty
                }
                if (prevCandidate > NEG_INF) {
                    val opened = prevCandidate - 5 // gap open penalty
                    if (opened > bestGapScore) {
                        bestGapScore = opened
                        bestGapJ = j - 2
                    }
                }
            }

            if (target[j] == tokenChar) {
                val consecPrev = prevRow[j - 1]
                val consecScore = if (consecPrev > NEG_INF) consecPrev + 14 else NEG_INF

                val chosenPrevScore: Int
                val chosenPrevJ: Int
                if (consecScore >= bestGapScore) {
                    chosenPrevScore = consecScore
                    chosenPrevJ = j - 1
                } else {
                    chosenPrevScore = bestGapScore
                    chosenPrevJ = bestGapJ
                }

                if (chosenPrevScore > NEG_INF) {
                    var score = chosenPrevScore + 16
                    if (field.wordStarts[j]) score += 18
                    currRow[j] = score
                    parent[i * n + j] = chosenPrevJ
                }
            }
        }

        val swap = prevRow
        prevRow = currRow
        currRow = swap
    }

    var bestEndJ = -1
    var bestRawScore = NEG_INF
    for (j in m - 1 until n) {
        if (prevRow[j] > bestRawScore) {
            bestRawScore = prevRow[j]
            bestEndJ = j
        }
    }
    if (bestEndJ < 0) return null

    // Backtrack matched positions in normalized text.
    val positions = IntArray(m)
    var curJ = bestEndJ
    for (i in m - 1 downTo 0) {
        positions[i] = curJ
        curJ = parent[i * n + curJ]
    }

    // Quality gate to reject noisy scattered matches.
    val span = positions[m - 1] - positions[0] + 1
    var wordStartCount = 0
    var consecutivePairs = 0
    for (i in 0 until m) {
        if (field.wordStarts[positions[i]]) wordStartCount++
        if (i > 0 && positions[i] == positions[i - 1] + 1) consecutivePairs++
    }

    val accepted = when {
        m == 2 -> wordStartCount == 2
        wordStartCount == m -> true // Acronym across word boundaries
        else -> span <= m * 3 + 2 && (consecutivePairs >= 1 || wordStartCount >= 2)
    }
    if (!accepted) return null

    // Normalize score into 45..95 so contiguous matches (100+) always rank above subsequences.
    val maxPossible = m * 34 + 20
    val normalizedScore =
        45 + (((bestRawScore.coerceAtLeast(0)) * 50) / maxPossible.coerceAtLeast(1))
            .coerceIn(0, 50)

    val originalMatched = IntArray(m) { idx -> field.originalIndices[positions[idx]] }
    return FieldMatch(score = normalizedScore, matchedOriginalIndices = originalMatched)
}

private fun matchTypoWord(token: String, field: NormalizedText): FieldMatch? {
    val m = token.length
    val maxDist = when {
        m <= 2 -> return null
        m == 3 -> 1
        m <= 6 -> 1
        else -> 2
    }
    val transpositionOnly = m == 3

    var bestScore = -1
    var bestSpanStart = -1
    var bestSpanEnd = -1

    for (word in field.words) {
        val wordLen = word.end - word.start
        if (wordLen < 2) continue

        // Compare against full word, and when word is longer, against prefix candidates
        // so mid-typing typos (e.g. "restuar" or "restauur" -> "restaurant") still match.
        val candidateLengths = if (wordLen <= m + maxDist) {
            if (wordLen >= m - 1 && m - 1 >= 3 && wordLen != m - 1) {
                intArrayOf(wordLen, m - 1)
            } else {
                intArrayOf(wordLen)
            }
        } else {
            if (m - 1 >= 3) {
                intArrayOf(m - 1, m, m + 1)
            } else {
                intArrayOf(m, m + 1)
            }
        }

        for (candLen in candidateLengths) {
            if (candLen > wordLen || abs(candLen - m) > maxDist) continue
            val candEnd = word.start + candLen

            val dist = if (transpositionOnly) {
                if (isSingleAdjacentTransposition(token, field.normalized, word.start, candLen)) {
                    1
                } else {
                    maxDist + 1
                }
            } else {
                damerauLevenshteinBounded(
                    a = token,
                    b = field.normalized,
                    bStart = word.start,
                    bLen = candLen,
                    maxDist = maxDist,
                )
            }

            if (dist in 1..maxDist) {
                val isExactWord = candLen == wordLen
                var score = when (dist) {
                    1 -> 52
                    else -> 36
                }
                if (word.start == 0) score += 8
                if (isExactWord) score += 6
                if (token[0] == field.normalized[word.start]) score += 4

                if (score > bestScore) {
                    bestScore = score
                    bestSpanStart = word.start
                    bestSpanEnd = candEnd
                }
            }
        }
    }

    if (bestScore < 0) return null
    val indices = IntArray(bestSpanEnd - bestSpanStart) { offset ->
        field.originalIndices[bestSpanStart + offset]
    }
    return FieldMatch(score = bestScore, matchedOriginalIndices = indices)
}

private fun isSingleAdjacentTransposition(
    token: String,
    target: String,
    targetStart: Int,
    targetLen: Int,
): Boolean {
    if (token.length != targetLen || targetLen < 2) return false
    var firstDiff = -1
    var i = 0
    while (i < targetLen) {
        if (token[i] != target[targetStart + i]) {
            if (firstDiff >= 0) return false
            if (i + 1 >= targetLen) return false
            if (token[i] == target[targetStart + i + 1] &&
                token[i + 1] == target[targetStart + i]
            ) {
                firstDiff = i
                i += 2
                continue
            } else {
                return false
            }
        }
        i++
    }
    return firstDiff >= 0
}

/**
 * Optimal String Alignment (restricted Damerau-Levenshtein) bounded by [maxDist].
 * Returns a value > [maxDist] if the distance exceeds [maxDist].
 */
internal fun damerauLevenshteinBounded(
    a: String,
    b: String,
    bStart: Int = 0,
    bLen: Int = b.length - bStart,
    maxDist: Int,
): Int {
    val aLen = a.length
    if (abs(aLen - bLen) > maxDist) return maxDist + 1
    if (aLen == 0) return bLen
    if (bLen == 0) return aLen

    var prevPrev = IntArray(bLen + 1)
    var prev = IntArray(bLen + 1) { it }
    var curr = IntArray(bLen + 1)

    for (i in 1..aLen) {
        curr[0] = i
        var rowMin = curr[0]
        val aChar = a[i - 1]
        for (j in 1..bLen) {
            val bChar = b[bStart + j - 1]
            val cost = if (aChar == bChar) 0 else 1
            var value = minOf(
                prev[j] + 1,        // deletion
                curr[j - 1] + 1,    // insertion
                prev[j - 1] + cost, // substitution
            )
            if (i > 1 && j > 1 &&
                aChar == b[bStart + j - 2] &&
                a[i - 2] == bChar
            ) {
                value = minOf(value, prevPrev[j - 2] + 1) // adjacent transposition
            }
            curr[j] = value
            if (value < rowMin) rowMin = value
        }
        if (rowMin > maxDist) return maxDist + 1

        val tmp = prevPrev
        prevPrev = prev
        prev = curr
        curr = tmp
    }
    return prev[bLen]
}

private fun matchAmountOrCurrency(token: String, entry: IndexedActivityItem): Int {
    // Exact ISO currency code match (e.g. "eur", "usd") so short prefixes like "eu"
    // don't flood results with every transaction in that currency.
    if (token.length == 3 && token.all(Char::isLetter)) {
        return if (entry.currencyLower == token) 130 else 0
    }

    val candidates = cleanNumericTokenCandidates(token)
    if (candidates.isEmpty()) return 0
    var best = 0
    for (cleaned in candidates) {
        val score = scoreCleanedAmount(cleaned, entry)
        if (score > best) best = score
    }
    return best
}

private fun scoreCleanedAmount(cleaned: String, entry: IndexedActivityItem): Int {
    if (cleaned == entry.plainAmount || cleaned == entry.trimmedAmount) {
        return 155
    }
    // Check numeric equivalence when decimal places differ (e.g. "12.5" vs "12.50")
    val parsedToken = cleaned.toBigDecimalOrNull()
    val parsedEntry = entry.plainAmount.toBigDecimalOrNull()
    if (parsedToken != null && parsedEntry != null && parsedToken.compareTo(parsedEntry) == 0) {
        return 150
    }
    if (entry.plainAmount.startsWith(cleaned) || entry.trimmedAmount.startsWith(cleaned)) {
        return 115
    }
    if (cleaned.length >= 2 && entry.plainAmount.contains(cleaned)) {
        return 75
    }
    return 0
}

private fun cleanNumericTokenCandidates(token: String): List<String> {
    var start = 0
    var end = token.length
    while (start < end && (token[start] == '+' || token[start] == '-' || token[start] in CURRENCY_SYMBOL_PREFIX_SUFFIX)) {
        start++
    }
    while (end > start && token[end - 1] in CURRENCY_SYMBOL_PREFIX_SUFFIX) {
        end--
    }
    if (start >= end) return emptyList()
    val slice = token.substring(start, end)
    var digitCount = 0
    var dotCount = 0
    var commaCount = 0
    for (ch in slice) {
        when {
            ch.isDigit() -> digitCount++
            ch == '.' -> dotCount++
            ch == ',' -> commaCount++
            else -> return emptyList()
        }
    }
    if (digitCount == 0) return emptyList()

    return when {
        dotCount > 0 && commaCount > 0 -> {
            val lastDot = slice.lastIndexOf('.')
            val lastComma = slice.lastIndexOf(',')
            val (decimalIndex, thousandSeparator) = if (lastComma > lastDot) {
                lastComma to '.'
            } else {
                lastDot to ','
            }
            val integerPart = slice.substring(0, decimalIndex)
            val fractionPart = slice.substring(decimalIndex + 1)
            if (!fractionPart.all(Char::isDigit) || !isGroupedThousands(integerPart, thousandSeparator)) {
                emptyList()
            } else {
                listOf("${integerPart.replace(thousandSeparator.toString(), "")}.$fractionPart")
            }
        }

        commaCount > 1 -> {
            if (isGroupedThousands(slice, ',')) listOf(slice.replace(",", "")) else emptyList()
        }

        dotCount > 1 -> {
            if (isGroupedThousands(slice, '.')) listOf(slice.replace(".", "")) else emptyList()
        }

        commaCount == 1 || dotCount == 1 -> {
            val separator = if (commaCount == 1) ',' else '.'
            val normalizedDecimal = slice.replace(',', '.')
            if (isGroupedThousands(slice, separator)) {
                listOf(slice.replace(separator.toString(), ""), normalizedDecimal)
            } else {
                listOf(normalizedDecimal)
            }
        }

        else -> listOf(slice)
    }
}

private fun isGroupedThousands(text: String, separator: Char): Boolean {
    val parts = text.split(separator)
    if (parts.size < 2) return false
    val first = parts.first()
    if (first.length !in 1..3 || first.startsWith('0') || !first.all(Char::isDigit)) {
        return false
    }
    return parts.drop(1).all { it.length == 3 && it.all(Char::isDigit) }
}

private fun matchDate(
    token: String,
    entry: IndexedActivityItem,
    monthLabels: Array<List<NormalizedText>>,
): Int {
    // Match ISO date string (YYYY-MM-DD):
    // - Full 4-digit year (e.g. "2026")
    // - Explicit date fragments with separator (e.g. "2026-03", "03-14", "03/14")
    // Avoid matching bare 2-digit numbers like "20" or "26" against "2026-..." so numeric
    // amount searches don't flood with every transaction from that year/day.
    if (token.all { it.isDigit() || it == '-' || it == '/' }) {
        val date = entry.item.localDate
        val hasSeparator = token.contains('-') || token.contains('/')
        if (hasSeparator && token.length >= 3) {
            val isoToken = token.replace('/', '-')
            if (date == isoToken) return 145
            if (date.startsWith(isoToken)) return 115
            if (date.contains(isoToken)) return 90
        } else if (!hasSeparator && token.length == 4 && date.startsWith(token)) {
            return 115
        }
    }

    // Match localized month name by exact or prefix (e.g. "march", "mar", "marzo", "dic")
    val month = entry.monthNumber
    if (month in 1..12 && token.length >= 3 && token.all(Char::isLetter)) {
        var best = 0
        for (label in monthLabels[month]) {
            val normalized = label.normalized
            val score = when {
                normalized == token -> 140
                normalized.startsWith(token) -> 110
                else -> 0
            }
            if (score > best) best = score
        }
        return best
    }
    return 0
}

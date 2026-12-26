@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package it.rfmariano.denaro.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.ActivityItem
import it.rfmariano.denaro.data.finance.ActivityKind
import it.rfmariano.denaro.data.finance.TransactionSearchMatch
import it.rfmariano.denaro.data.preferences.AmountVisibility

internal data class SearchSupportingPresentation(
    val text: String,
    val highlightIndices: Set<Int>,
)

internal fun buildSearchSupportingPresentation(
    match: TransactionSearchMatch,
): SearchSupportingPresentation {
    val item = match.item
    val highlights = HashSet<Int>()
    return when (item.kind) {
        ActivityKind.TRANSFER -> {
            val target = item.counterpartyAccountName.orEmpty()
            val text = "${item.accountName} → $target"
            highlights.addAll(match.accountMatchIndices)
            val targetOffset = item.accountName.length + 3
            match.counterpartyAccountMatchIndices.forEach { highlights.add(it + targetOffset) }
            SearchSupportingPresentation(text, highlights)
        }

        ActivityKind.ADJUSTMENT -> {
            highlights.addAll(match.accountMatchIndices)
            SearchSupportingPresentation(item.accountName, highlights)
        }

        ActivityKind.DEBT -> {
            val text = listOfNotNull(item.accountName, item.externalCounterpartyName)
                .joinToString(" · ")
            highlights.addAll(match.accountMatchIndices)
            SearchSupportingPresentation(text, highlights)
        }

        ActivityKind.INCOME, ActivityKind.EXPENSE -> {
            highlights.addAll(match.accountMatchIndices)
            val parentName = item.categoryParentName
            val categoryName = item.categoryName
            val showParent = !parentName.isNullOrBlank() &&
                    !categoryName.isNullOrBlank() &&
                    match.categoryParentMatchIndices.isNotEmpty()
            val text = when {
                showParent -> {
                    val parentOffset = item.accountName.length + 3
                    match.categoryParentMatchIndices.forEach { highlights.add(it + parentOffset) }
                    val categoryOffset = parentOffset + parentName.length + 3
                    match.categoryMatchIndices.forEach { highlights.add(it + categoryOffset) }
                    "${item.accountName} · $parentName › $categoryName"
                }

                !categoryName.isNullOrBlank() -> {
                    val categoryOffset = item.accountName.length + 3
                    match.categoryMatchIndices.forEach { highlights.add(it + categoryOffset) }
                    "${item.accountName} · $categoryName"
                }

                else -> item.accountName
            }
            SearchSupportingPresentation(text, highlights)
        }
    }
}

@Composable
fun TransactionSearchRouteContent(
    viewModel: TransactionSearchViewModel,
    amountVisibility: AmountVisibility,
    onBack: () -> Unit,
    onActivityClick: (ActivityItem) -> Unit,
    initialKind: ActivityKind? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedKind by rememberSaveable { mutableStateOf(initialKind) }
    var hasRequestedInitialFocus by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(query, selectedKind) {
        viewModel.query.value = query
        viewModel.selectedKind.value = selectedKind
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()

    TransactionSearchScreen(
        query = query,
        selectedKind = selectedKind,
        state = state,
        amountsVisible = amountVisibility.allAmountsVisible,
        requestInitialFocus = !hasRequestedInitialFocus,
        onInitialFocusRequested = { hasRequestedInitialFocus = true },
        onQueryChange = {
            query = it
            viewModel.query.value = it
        },
        onKindSelected = {
            selectedKind = it
            viewModel.selectedKind.value = it
        },
        onBack = onBack,
        onActivityClick = onActivityClick,
    )
}

@Composable
fun TransactionSearchScreen(
    query: String,
    selectedKind: ActivityKind?,
    state: TransactionSearchUiState,
    amountsVisible: Boolean,
    requestInitialFocus: Boolean,
    onInitialFocusRequested: () -> Unit,
    onQueryChange: (String) -> Unit,
    onKindSelected: (ActivityKind?) -> Unit,
    onBack: () -> Unit,
    onActivityClick: (ActivityItem) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val compactHeight = isCompactHeight()
    var didInitialFocus by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(requestInitialFocus, compactHeight) {
        if (requestInitialFocus && !didInitialFocus) {
            didInitialFocus = true
            if (!compactHeight) {
                focusRequester.requestFocus()
            }
            onInitialFocusRequested()
        }
    }

    val scrollKey = "$query|${selectedKind?.name}"
    var previousScrollKey by rememberSaveable { mutableStateOf(scrollKey) }
    LaunchedEffect(scrollKey) {
        if (scrollKey != previousScrollKey) {
            previousScrollKey = scrollKey
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                listState.scrollToItem(0)
            }
        }
    }

    val placeholder = stringResource(R.string.search_transactions_placeholder)

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                        ),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .heightIn(min = 56.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BackButton(onBack)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = placeholder,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { keyboardController?.hide() },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .semantics { contentDescription = placeholder }
                                        .testTag("transaction_search_input"),
                                )
                            }
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier.testTag("transaction_search_clear"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ms_close),
                                        contentDescription = stringResource(R.string.clear_search),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedKind == null,
                            onClick = { onKindSelected(null) },
                            label = { Text(stringResource(R.string.all)) },
                        )
                        ActivityKind.entries
                            .filterNot { it == ActivityKind.DEBT }
                            .forEach { kind ->
                                FilterChip(
                                    selected = selectedKind == kind,
                                    onClick = {
                                        onKindSelected(if (selectedKind == kind) null else kind)
                                    },
                                    label = {
                                        Text(
                                            stringResource(
                                                when (kind) {
                                                    ActivityKind.INCOME -> R.string.income
                                                    ActivityKind.EXPENSE -> R.string.expense
                                                    ActivityKind.TRANSFER -> R.string.transfer
                                                    ActivityKind.ADJUSTMENT ->
                                                        R.string.balance_adjustments

                                                    ActivityKind.DEBT -> R.string.debts_and_credits
                                                },
                                            ),
                                        )
                                    },
                                )
                            }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            when {
                state.isLoading -> ActivityLoadingSkeleton(modifier = Modifier.fillMaxSize())

                state.totalActivityCount == 0 -> EmptyState(
                    icon = R.drawable.ms_receipt,
                    title = stringResource(R.string.no_activity),
                    description = stringResource(R.string.no_activity_description),
                    modifier = Modifier.fillMaxSize(),
                )

                state.results.isEmpty() -> EmptyState(
                    icon = R.drawable.ms_search,
                    title = stringResource(R.string.no_matching_results),
                    description = stringResource(R.string.search_transactions_no_results_description),
                    modifier = Modifier.fillMaxSize(),
                    action = if (query.isNotEmpty() || selectedKind != null) {
                        {
                            FilledTonalButton(
                                onClick = {
                                    onQueryChange("")
                                    onKindSelected(null)
                                },
                            ) {
                                Text(
                                    stringResource(
                                        if (query.isNotEmpty()) {
                                            R.string.clear_search
                                        } else {
                                            R.string.clear_filter
                                        },
                                    ),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = 32.dp,
                    ),
                ) {
                    item(key = "__header__") {
                        Text(
                            text = if (query.isBlank()) {
                                stringResource(R.string.recent_activity)
                            } else {
                                pluralStringResource(
                                    R.plurals.search_results_count,
                                    state.results.size,
                                    state.results.size,
                                )
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (query.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp),
                        )
                    }
                    itemsIndexed(
                        items = state.results,
                        key = { _, match -> match.item.id },
                    ) { index, match ->
                        val supporting = remember(match) {
                            buildSearchSupportingPresentation(match)
                        }
                        val headlineHighlights = if (match.item.description != null) {
                            match.descriptionMatchIndices
                        } else {
                            match.kindLabelMatchIndices
                        }
                        ActivityRow(
                            item = match.item,
                            amountsVisible = amountsVisible,
                            showTransferSign = false,
                            shapes = ListItemDefaults.segmentedShapes(index, state.results.size),
                            headlineHighlights = headlineHighlights,
                            supportingTextOverride = supporting.text,
                            supportingHighlights = supporting.highlightIndices,
                            onClick = {
                                keyboardController?.hide()
                                onActivityClick(match.item)
                            },
                        )
                        if (index < state.results.lastIndex) {
                            Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
                        }
                    }
                }
            }
        }
    }
}

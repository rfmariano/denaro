@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package it.rfmariano.denaro.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.CurrencyCatalog
import kotlinx.coroutines.launch

internal fun shouldShowQuickStartOnboarding(
    isLoading: Boolean,
    accountCount: Int,
    hasAnyActivity: Boolean = false,
    onboardingDismissed: Boolean,
): Boolean = !isLoading && accountCount == 0 && !hasAnyActivity && !onboardingDismissed

internal fun shouldShowFirstEntryHint(
    isLoading: Boolean,
    accountCount: Int,
    hasAnyActivity: Boolean,
    firstEntryHintDismissed: Boolean,
): Boolean = !isLoading && accountCount > 0 && !hasAnyActivity && !firstEntryHintDismissed

private data class AccountNamePreset(
    val label: String,
    @param:DrawableRes val icon: Int,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickStartOnboardingContent(
    defaultCurrency: String,
    includeAllCurrencies: Boolean,
    onCreateAccount: suspend (
        name: String,
        currency: String,
        openingBalanceRaw: String,
        addStarterCategories: Boolean,
    ) -> Result<Unit>,
    onRestoreBackup: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cashLabel = stringResource(R.string.quick_start_preset_cash)
    val bankLabel = stringResource(R.string.quick_start_preset_bank)
    val cardLabel = stringResource(R.string.quick_start_preset_card)
    val presets = remember(cashLabel, bankLabel, cardLabel) {
        listOf(
            AccountNamePreset(cashLabel, R.drawable.ms_payments),
            AccountNamePreset(bankLabel, R.drawable.ms_account_balance),
            AccountNamePreset(cardLabel, R.drawable.ms_credit_card),
        )
    }

    var selectedPresetIndex by rememberSaveable { mutableStateOf<Int?>(0) }
    var name by rememberSaveable { mutableStateOf(cashLabel) }
    var openingBalance by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf(defaultCurrency) }
    var userPickedCurrency by rememberSaveable { mutableStateOf(false) }
    var currencyValid by rememberSaveable { mutableStateOf(true) }
    var addStarterCategories by rememberSaveable { mutableStateOf(true) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val appLocale = LocalConfiguration.current.locales[0]
    val preferredCodes = remember(appLocale) {
        CurrencyCatalog.preferredCodes(emptyList(), appLocale)
    }
    val wideLandscape = isWideLandscape()

    LaunchedEffect(presets) {
        selectedPresetIndex?.let { index ->
            presets.getOrNull(index)?.let { preset ->
                name = preset.label
            }
        }
    }

    LaunchedEffect(defaultCurrency) {
        if (!userPickedCurrency) {
            currency = defaultCurrency
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .denaroReadableWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ms_account_balance_wallet),
                            contentDescription = null,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.quick_start_title),
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ms_shield),
                            contentDescription = null,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.quick_start_privacy_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            DenaroSectionCard(contentPadding = PaddingValues(18.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEachIndexed { index, preset ->
                            val selected = selectedPresetIndex == index ||
                                name.trim().equals(preset.label, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedPresetIndex = index
                                    name = preset.label
                                    error = null
                                },
                                label = { Text(preset.label) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(preset.icon),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }

                    OutlinedTextField(
                        shape = MaterialTheme.shapes.large,
                        value = name,
                        onValueChange = {
                            name = it
                            selectedPresetIndex = presets.indexOfFirst { preset ->
                                it == preset.label
                            }.takeIf { index -> index >= 0 }
                            error = null
                        },
                        label = { Text(stringResource(R.string.quick_start_account_name)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("quick_start_name"),
                    )

                    ResponsiveTwoFieldLayout(
                        sideBySide = wideLandscape,
                        horizontalSpacing = 12.dp,
                        verticalSpacing = 14.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CurrencyComboBox(
                            code = currency,
                            enabled = !isSaving,
                            includeAll = includeAllCurrencies,
                            preferredCodes = preferredCodes,
                            onCodeChange = {
                                currency = it
                                userPickedCurrency = true
                                error = null
                            },
                            onValidChange = { currencyValid = it },
                        )
                        OutlinedTextField(
                            shape = MaterialTheme.shapes.large,
                            value = openingBalance,
                            onValueChange = {
                                openingBalance = it
                                error = null
                            },
                            label = { Text(stringResource(R.string.opening_balance)) },
                            placeholder = { Text("0.00") },
                            suffix = { Text(currency) },
                            supportingText = {
                                Text(stringResource(R.string.quick_start_balance_optional))
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.DecimalSigned,
                            ),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quick_start_balance"),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.large)
                            .toggleable(
                                value = addStarterCategories,
                                enabled = !isSaving,
                                role = Role.Switch,
                                onValueChange = { addStarterCategories = it },
                            )
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ms_category),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.quick_start_add_categories),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(
                                    R.string.quick_start_add_categories_description,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = addStarterCategories,
                            onCheckedChange = null,
                            enabled = !isSaving,
                        )
                    }

                    error?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Button(
                        enabled = !isSaving && name.isNotBlank() && currencyValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("quick_start_create"),
                        onClick = {
                            if (isSaving) return@Button
                            isSaving = true
                            error = null
                            scope.launch {
                                val result = onCreateAccount(
                                    name,
                                    currency,
                                    openingBalance,
                                    addStarterCategories,
                                )
                                result.onFailure {
                                    error = it.message
                                    isSaving = false
                                }
                            }
                        },
                    ) {
                        Text(stringResource(R.string.quick_start_create_account))
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = !isSaving,
                    onClick = onRestoreBackup,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("quick_start_restore"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ms_settings_backup_restore),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.quick_start_restore_backup))
                }
                TextButton(
                    enabled = !isSaving,
                    onClick = onSkip,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("quick_start_skip"),
                ) {
                    Text(stringResource(R.string.quick_start_skip))
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FirstEntryHintCard(
    onAddFirstTransaction: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DenaroSectionCard(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("first_entry_hint_card"),
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.56f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ms_add),
                            contentDescription = null,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.first_entry_hint_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.first_entry_hint_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.84f),
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onAddFirstTransaction,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.first_entry_hint_action))
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.dismiss))
                }
            }
        }
    }
}

@Composable
private fun ResponsiveTwoFieldLayout(
    sideBySide: Boolean,
    horizontalSpacing: Dp,
    verticalSpacing: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        if (sideBySide && measurables.size == 2 && constraints.hasBoundedWidth) {
            val columnWidth = ((constraints.maxWidth - hGap) / 2).coerceAtLeast(0)
            val childConstraints = Constraints(
                minWidth = columnWidth,
                maxWidth = columnWidth,
                minHeight = 0,
                maxHeight = constraints.maxHeight,
            )
            val first = measurables[0].measure(childConstraints)
            val second = measurables[1].measure(childConstraints)
            val height = maxOf(first.height, second.height)
            layout(constraints.maxWidth, height) {
                first.placeRelative(0, 0)
                second.placeRelative(columnWidth + hGap, 0)
            }
        } else {
            val childConstraints = constraints.copy(minHeight = 0)
            val placeables = measurables.map { it.measure(childConstraints) }
            val width = placeables.maxOfOrNull { it.width } ?: constraints.minWidth
            val totalHeight = placeables.sumOf { it.height } +
                vGap * (placeables.size - 1).coerceAtLeast(0)
            layout(width, totalHeight) {
                var y = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + vGap
                }
            }
        }
    }
}

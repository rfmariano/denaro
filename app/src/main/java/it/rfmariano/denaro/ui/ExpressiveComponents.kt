@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package it.rfmariano.denaro.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import it.rfmariano.denaro.R

/**
 * Connected Material 3 Expressive single-choice button group with shape-morphing
 * checked/pressed states. Preserves [selected] semantics for accessibility and tests.
 */
@Composable
fun <T> DenaroSegmentedChoiceRow(
    options: List<T>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            options.forEachIndexed { index, option ->
                val isSelected = option == selectedOption
                val shapes = when {
                    options.size == 1 -> ToggleButtonDefaults.shapesFor(
                        ToggleButtonDefaults.MinHeight,
                    )
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                FilledTonalToggleButton(
                    checked = isSelected,
                    onCheckedChange = { onSelect(option) },
                    enabled = enabled,
                    shapes = shapes,
                    colors = if (!enabled && isSelected) {
                        FilledTonalToggleButtonDefaults.colors(
                            disabledContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(
                                alpha = 0.78f,
                            ),
                            disabledContentColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(
                                alpha = 0.88f,
                            ),
                        )
                    } else {
                        FilledTonalToggleButtonDefaults.colors()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                        selected = isSelected
                    },
                ) {
                    Text(
                        text = label(option),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val count = measurables.size
        val gapPx = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val totalGap = gapPx * (count - 1).coerceAtLeast(0)
        val naturalWidths = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val layoutWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            (naturalWidths.sum() + totalGap).coerceAtLeast(constraints.minWidth)
        }
        val availableWidth = (layoutWidth - totalGap).coerceAtLeast(0)
        val equalWidth = if (count > 0) availableWidth / count else 0
        val widths = when {
            count == 1 -> listOf(availableWidth)
            naturalWidths.all { it <= equalWidth } -> {
                val remainder = availableWidth - equalWidth * count
                List(count) { i -> equalWidth + if (i < remainder) 1 else 0 }
            }
            naturalWidths.sum() <= availableWidth -> {
                val extra = availableWidth - naturalWidths.sum()
                val perItem = extra / count
                val remainder = extra % count
                List(count) { i -> naturalWidths[i] + perItem + if (i < remainder) 1 else 0 }
            }
            else -> {
                val sum = naturalWidths.sum().coerceAtLeast(1)
                val scaled = MutableList(count) { i ->
                    ((naturalWidths[i].toFloat() / sum) * availableWidth).roundToInt()
                }
                val diff = availableWidth - scaled.sum()
                if (diff != 0) scaled[scaled.lastIndex] = (scaled.last() + diff).coerceAtLeast(0)
                scaled
            }
        }
        val minButtonHeight = ToggleButtonDefaults.MinHeight.roundToPx()
        val targetHeight = maxOf(
            minButtonHeight,
            measurables.indices.maxOf { i ->
                measurables[i].minIntrinsicHeight(widths[i])
            },
        ).coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeables = measurables.mapIndexed { i, measurable ->
            measurable.measure(
                Constraints(
                    minWidth = widths[i],
                    maxWidth = widths[i],
                    minHeight = targetHeight,
                    maxHeight = constraints.maxHeight,
                ),
            )
        }
        val layoutHeight = placeables.maxOfOrNull { it.height } ?: targetHeight
        layout(layoutWidth, layoutHeight) {
            var x = 0
            placeables.forEach { placeable ->
                val y = (layoutHeight - placeable.height) / 2
                placeable.placeRelative(x, y)
                x += placeable.width + gapPx
            }
        }
    }
}

/** Shared container color for M3 Expressive segmented list rows. */
@Composable
fun denaroSegmentedItemColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
): ListItemColors = ListItemDefaults.segmentedColors(
    containerColor = containerColor,
    disabledContainerColor = containerColor,
)

/** Soft tonal card container for grouping dashboard sections, summaries, and editor forms. */
@Composable
fun DenaroSectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/** Clean, flat linear progress meter for budgets and category shares (never wavy). */
@Composable
fun DenaroLinearMeter(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    height: Dp = 8.dp,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "meter progress",
    )
    LinearProgressIndicator(
        progress = { animatedProgress },
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape),
        color = color,
        trackColor = trackColor,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** Expressive morphing loading indicator for startup and modal progress states. */
@Composable
fun DenaroLoadingIndicator(
    modifier: Modifier = Modifier,
) {
    ContainedLoadingIndicator(modifier = modifier)
}

/** Consistent expressive top app bar colors transitioning smoothly on scroll. */
@Composable
fun denaroTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surface,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    titleContentColor = MaterialTheme.colorScheme.onSurface,
    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Soft squircle/pill icon badge used in list rows, empty states, and lock/migration screens. */
@Composable
fun DenaroIconBadge(
    @DrawableRes icon: Int,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(size),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

data class FabMenuAction(
    val label: String,
    @DrawableRes val icon: Int,
    val onClick: () -> Unit,
)

/** Material 3 Expressive FAB menu for quick-adding financial records from Home. */
@Composable
fun DenaroQuickAddFabMenu(
    actions: List<FabMenuAction>,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val quickAddLabel = stringResource(R.string.quick_add)
    val closeMenuLabel = stringResource(R.string.close_menu)

    BackHandler(enabled = expanded) { expanded = false }

    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = { expanded = !expanded },
                containerColor = ToggleFloatingActionButtonDefaults.containerColor(
                    initialColor = MaterialTheme.colorScheme.primaryContainer,
                    finalColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.semantics {
                    contentDescription = if (expanded) closeMenuLabel else quickAddLabel
                },
            ) {
                val iconRes by remember {
                    derivedStateOf {
                        if (checkedProgress > 0.5f) R.drawable.ms_close else R.drawable.ms_add
                    }
                }
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = if (checkedProgress > 0.5f) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.animateIcon({ checkedProgress }),
                )
            }
        },
    ) {
        actions.forEach { action ->
            FloatingActionButtonMenuItem(
                onClick = {
                    expanded = false
                    action.onClick()
                },
                icon = {
                    Icon(
                        painter = painterResource(action.icon),
                        contentDescription = null,
                    )
                },
                text = { Text(action.label) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

internal val DENARO_READABLE_MAX_WIDTH = 640.dp

@Composable
internal fun isCompactHeight(): Boolean = LocalConfiguration.current.screenHeightDp < 480

@Composable
internal fun isWideLandscape(): Boolean {
    val config = LocalConfiguration.current
    return config.screenWidthDp >= 600 && config.screenHeightDp < 480
}

internal fun Modifier.denaroReadableWidth(maxWidth: Dp = DENARO_READABLE_MAX_WIDTH): Modifier =
    widthIn(max = maxWidth).fillMaxWidth()

internal fun LocalDate.toDatePickerUtcMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun utcPickerMillisToLocalDate(utcMillis: Long): LocalDate =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()

internal fun epochMillisToDatePickerUtcMillis(
    epochMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): Long = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toDatePickerUtcMillis()

internal fun utcPickerMillisToLocalNoonMillis(
    utcMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): Long = utcPickerMillisToLocalDate(utcMillis)
    .atTime(12, 0)
    .atZone(zone)
    .toInstant()
    .toEpochMilli()

@Composable
internal fun DenaroLocalDatePickerDialog(
    initialDate: LocalDate?,
    onDismiss: () -> Unit,
    onDateSelected: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialDate?.toDatePickerUtcMillis(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selected = state.selectedDateMillis ?: return@TextButton
                    onDateSelected(utcPickerMillisToLocalDate(selected))
                },
                enabled = state.selectedDateMillis != null,
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            DatePicker(state = state)
        }
    }
}

@Composable
internal fun DenaroEpochDatePickerDialog(
    initialEpochMillis: Long,
    onDismiss: () -> Unit,
    onSelected: (Long) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val initialDate = remember(initialEpochMillis, zone) {
        Instant.ofEpochMilli(initialEpochMillis).atZone(zone).toLocalDate()
    }
    DenaroLocalDatePickerDialog(
        initialDate = initialDate,
        onDismiss = onDismiss,
        onDateSelected = { picked ->
            onSelected(picked.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
        },
    )
}

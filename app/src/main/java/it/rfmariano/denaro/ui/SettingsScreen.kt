@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package it.rfmariano.denaro.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.FinanceSessionProvider
import it.rfmariano.denaro.data.finance.installedAppVersion
import it.rfmariano.denaro.data.preferences.AppPreferencesRepository
import it.rfmariano.denaro.data.preferences.DefaultHideMode
import it.rfmariano.denaro.data.preferences.DefaultScreen
import it.rfmariano.denaro.data.preferences.LanguageOption
import it.rfmariano.denaro.data.preferences.ThemeMode
import it.rfmariano.denaro.data.security.DeviceAuthenticationResult
import it.rfmariano.denaro.data.security.DeviceAuthenticator
import it.rfmariano.denaro.data.security.ProcessUnlockSession
import it.rfmariano.denaro.data.security.SecurityPreferencesRepository
import it.rfmariano.denaro.quickentry.AndroidQuickSettingsTileRequester
import it.rfmariano.denaro.quickentry.QuickSettingsTileRequestResult
import it.rfmariano.denaro.quickentry.QuickSettingsTileRequester
import it.rfmariano.denaro.quickentry.supportsRequestAddQuickSettingsTile
import it.rfmariano.denaro.ui.theme.denaroPreviewColorSchemes
import it.rfmariano.denaro.ui.theme.supportsDynamicColor
import kotlinx.coroutines.launch

private enum class SettingsSheet {
    LANGUAGE,
    DEFAULT_SCREEN,
    HIDE_BUTTON,
}

@Composable
fun SettingsScreen(
    financeSessionProvider: FinanceSessionProvider,
    preferencesRepository: AppPreferencesRepository,
    securityPreferencesRepository: SecurityPreferencesRepository,
    processUnlockSession: ProcessUnlockSession,
    authenticator: DeviceAuthenticator,
    scrollState: ScrollState,
    onBack: () -> Unit,
    onCategories: () -> Unit,
    onCounterparties: () -> Unit,
    onExportStatement: () -> Unit,
    launchRestoreOnOpen: Boolean = false,
    onBackupRestored: () -> Unit = {},
    quickSettingsTileRequester: QuickSettingsTileRequester? = null,
) {
    val context = LocalContext.current
    val resolvedTileRequester = remember(context, quickSettingsTileRequester) {
        quickSettingsTileRequester ?: if (supportsRequestAddQuickSettingsTile()) {
            AndroidQuickSettingsTileRequester(context)
        } else {
            null
        }
    }
    val appVersion = remember(context) {
        runCatching { installedAppVersion(context) }.getOrNull()
    }
    val preferences by preferencesRepository.state.collectAsStateWithLifecycle()
    val securityPreferences by securityPreferencesRepository.state.collectAsStateWithLifecycle()
    val (lightPreviewScheme, darkPreviewScheme) = remember(
        context,
        preferences.dynamicColor,
        preferences.amoledBlack,
    ) {
        denaroPreviewColorSchemes(
            context = context,
            dynamicColor = preferences.dynamicColor,
            amoledBlack = preferences.amoledBlack,
        )
    }
    val compactHeight = isCompactHeight()
    val scrollBehavior = if (compactHeight) {
        TopAppBarDefaults.enterAlwaysScrollBehavior()
    } else {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }
    var activeSheet by rememberSaveable { mutableStateOf<SettingsSheet?>(null) }
    var authenticationInProgress by remember { mutableStateOf(false) }
    var tileRequestInProgress by remember { mutableStateOf(false) }
    var showSecuritySetupDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val authenticationTitle = stringResource(R.string.confirm_security_change)
    val authenticationSubtitle = stringResource(R.string.confirm_security_change_description)
    val authenticationCanceled = stringResource(R.string.authentication_canceled)
    val authenticationUnavailable = stringResource(R.string.authentication_unavailable)
    val tileAddedMessage = stringResource(R.string.qs_tile_added)
    val tileAlreadyAddedMessage = stringResource(R.string.qs_tile_already_added)
    val tileAddFailedMessage = stringResource(R.string.qs_tile_add_failed)
    val dynamicColorSupported = supportsDynamicColor()

    fun setAppLockEnabled(enabled: Boolean) {
        if (authenticationInProgress) return
        scope.launch {
            authenticationInProgress = true
            when (authenticator.authenticate(authenticationTitle, authenticationSubtitle)) {
                DeviceAuthenticationResult.Success -> {
                    securityPreferencesRepository.setAppLockEnabled(enabled)
                    processUnlockSession.unlock()
                }

                DeviceAuthenticationResult.Canceled -> {
                    snackbarHostState.showSnackbar(authenticationCanceled)
                }

                DeviceAuthenticationResult.NotConfigured -> {
                    showSecuritySetupDialog = true
                }

                DeviceAuthenticationResult.Error -> {
                    snackbarHostState.showSnackbar(authenticationUnavailable)
                }
            }
            authenticationInProgress = false
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (compactHeight) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.settings),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = { BackButton(onBack) },
                    colors = denaroTopAppBarColors(),
                    scrollBehavior = scrollBehavior,
                )
            } else {
                MediumFlexibleTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.settings),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = { BackButton(onBack) },
                    colors = denaroTopAppBarColors(),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection),
                )
                .verticalScroll(scrollState),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .denaroReadableWidth()
                    .padding(
                        start = 16.dp,
                        top = 4.dp,
                        end = 16.dp,
                        bottom = padding.calculateBottomPadding() + 24.dp,
                    ),
            ) {
                SettingsSectionHeader(R.string.appearance, isFirst = true)
            ThemePreviewSelector(
                selected = preferences.themeMode,
                lightScheme = lightPreviewScheme,
                darkScheme = darkPreviewScheme,
                onSelect = preferencesRepository::setThemeMode,
            )
            Spacer(Modifier.height(12.dp))
            val appearanceRowCount = if (dynamicColorSupported) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchSettingsItem(
                    icon = R.drawable.ms_dark_mode,
                    title = stringResource(R.string.amoled_black),
                    value = stringResource(R.string.amoled_black_description),
                    checked = preferences.amoledBlack,
                    enabled = preferences.themeMode != ThemeMode.LIGHT,
                    shapes = ListItemDefaults.segmentedShapes(0, appearanceRowCount),
                    onCheckedChange = preferencesRepository::setAmoledBlack,
                )
                if (dynamicColorSupported) {
                    SwitchSettingsItem(
                        icon = R.drawable.ms_palette,
                        title = stringResource(R.string.dynamic_color),
                        value = stringResource(R.string.dynamic_color_description),
                        checked = preferences.dynamicColor,
                        shapes = ListItemDefaults.segmentedShapes(1, appearanceRowCount),
                        onCheckedChange = preferencesRepository::setDynamicColor,
                    )
                }
                SettingsItem(
                    icon = R.drawable.ms_language,
                    title = stringResource(R.string.language),
                    value = languageLabel(preferences.language),
                    shapes = ListItemDefaults.segmentedShapes(
                        appearanceRowCount - 1,
                        appearanceRowCount,
                    ),
                    onClick = { activeSheet = SettingsSheet.LANGUAGE },
                )
            }

            SettingsSectionHeader(R.string.security)
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchSettingsItem(
                    icon = R.drawable.ms_lock,
                    title = stringResource(R.string.app_lock),
                    value = stringResource(R.string.app_lock_description),
                    checked = securityPreferences.appLockEnabled,
                    enabled = !authenticationInProgress,
                    shapes = ListItemDefaults.segmentedShapes(0, 3),
                    onCheckedChange = ::setAppLockEnabled,
                )
                SwitchSettingsItem(
                    icon = R.drawable.ms_shield,
                    title = stringResource(R.string.screen_security),
                    value = stringResource(
                        if (securityPreferences.appLockEnabled) {
                            R.string.screen_security_required_by_app_lock
                        } else {
                            R.string.screen_security_description
                        },
                    ),
                    checked = securityPreferences.screenSecurityEnabled ||
                        securityPreferences.appLockEnabled,
                    enabled = !securityPreferences.appLockEnabled,
                    shapes = ListItemDefaults.segmentedShapes(1, 3),
                    onCheckedChange = securityPreferencesRepository::setScreenSecurityEnabled,
                )
                SettingsItem(
                    icon = R.drawable.ms_visibility_off,
                    title = stringResource(R.string.hide_button),
                    value = hideModeSummary(preferences.defaultHideMode),
                    shapes = ListItemDefaults.segmentedShapes(2, 3),
                    onClick = { activeSheet = SettingsSheet.HIDE_BUTTON },
                )
            }

            SettingsSectionHeader(R.string.general)
            val generalCount = if (resolvedTileRequester != null) 5 else 4
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SettingsItem(
                    icon = R.drawable.ms_home,
                    title = stringResource(R.string.default_screen),
                    value = defaultScreenLabel(preferences.defaultScreen),
                    shapes = ListItemDefaults.segmentedShapes(0, generalCount),
                    onClick = { activeSheet = SettingsSheet.DEFAULT_SCREEN },
                )
                SwitchSettingsItem(
                    icon = R.drawable.ms_currency_exchange,
                    title = stringResource(R.string.show_all_currencies),
                    value = stringResource(R.string.show_all_currencies_description),
                    checked = preferences.showAllCurrencies,
                    shapes = ListItemDefaults.segmentedShapes(1, generalCount),
                    onCheckedChange = preferencesRepository::setShowAllCurrencies,
                )
                SettingsItem(
                    icon = R.drawable.ms_category,
                    title = stringResource(R.string.categories),
                    value = stringResource(R.string.manage_categories),
                    shapes = ListItemDefaults.segmentedShapes(2, generalCount),
                    showChevron = true,
                    onClick = onCategories,
                )
                SettingsItem(
                    icon = R.drawable.ms_group,
                    title = stringResource(R.string.counterparties),
                    value = stringResource(R.string.manage_counterparties),
                    shapes = ListItemDefaults.segmentedShapes(3, generalCount),
                    showChevron = true,
                    onClick = onCounterparties,
                )
                if (resolvedTileRequester != null) {
                    SettingsItem(
                        icon = R.drawable.ms_dashboard_customize,
                        title = stringResource(R.string.qs_tile_settings_title),
                        value = stringResource(R.string.qs_tile_settings_description),
                        enabled = !tileRequestInProgress,
                        shapes = ListItemDefaults.segmentedShapes(4, generalCount),
                        onClick = {
                            if (tileRequestInProgress) return@SettingsItem
                            tileRequestInProgress = true
                            resolvedTileRequester.requestAddTile { result ->
                                tileRequestInProgress = false
                                val message = when (result) {
                                    QuickSettingsTileRequestResult.ADDED -> tileAddedMessage
                                    QuickSettingsTileRequestResult.ALREADY_ADDED ->
                                        tileAlreadyAddedMessage

                                    QuickSettingsTileRequestResult.DISMISSED -> null
                                    QuickSettingsTileRequestResult.FAILED -> tileAddFailedMessage
                                }
                                message?.let {
                                    scope.launch { snackbarHostState.showSnackbar(it) }
                                }
                            }
                        },
                    )
                }
            }

            SettingsSectionHeader(R.string.data)
            BackupSettings(
                financeSessionProvider = financeSessionProvider,
                snackbarHostState = snackbarHostState,
                launchRestoreOnOpen = launchRestoreOnOpen,
                onBackupRestored = onBackupRestored,
                exportStatementRow = {
                    SettingsItem(
                        icon = R.drawable.ms_receipt_long,
                        title = stringResource(R.string.export_statement),
                        value = stringResource(R.string.export_statement_description),
                        shapes = ListItemDefaults.segmentedShapes(0, 3),
                        showChevron = true,
                        onClick = onExportStatement,
                    )
                },
            )

            DeveloperSettingsSection(financeSessionProvider)

            if (!appVersion.isNullOrBlank() && appVersion != "unknown") {
                Spacer(Modifier.height(28.dp))
                Text(
                    text = "${stringResource(R.string.app_name)} $appVersion",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            }
        }
    }

    when (activeSheet) {
        SettingsSheet.LANGUAGE -> ChoiceBottomSheet(
            title = stringResource(R.string.language),
            choices = LanguageOption.entries,
            selected = preferences.language,
            label = { languageLabel(it) },
            onSelect = {
                activeSheet = null
                preferencesRepository.setLanguage(it)
            },
            onDismiss = { activeSheet = null },
        )

        SettingsSheet.DEFAULT_SCREEN -> ChoiceBottomSheet(
            title = stringResource(R.string.default_screen),
            choices = DefaultScreen.entries,
            selected = preferences.defaultScreen,
            label = { defaultScreenLabel(it) },
            leadingIcon = { defaultScreenIcon(it) },
            onSelect = {
                preferencesRepository.setDefaultScreen(it)
                activeSheet = null
            },
            onDismiss = { activeSheet = null },
        )

        SettingsSheet.HIDE_BUTTON -> ChoiceBottomSheet(
            title = stringResource(R.string.hide_button),
            choices = DefaultHideMode.entries,
            selected = preferences.defaultHideMode,
            label = { hideModeLabel(it) },
            supportingLabel = { hideModeSummary(it) },
            onSelect = {
                preferencesRepository.setDefaultHideMode(it)
                activeSheet = null
            },
            onDismiss = { activeSheet = null },
        )

        null -> Unit
    }

    if (showSecuritySetupDialog) {
        AlertDialog(
            onDismissRequest = { showSecuritySetupDialog = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ms_lock),
                    contentDescription = null,
                )
            },
            title = { Text(stringResource(R.string.device_security_required)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.device_security_required_description))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSecuritySetupDialog = false
                        authenticator.openSecuritySettings()
                    },
                ) {
                    Text(stringResource(R.string.open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSecuritySetupDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ThemePreviewSelector(
    selected: ThemeMode,
    lightScheme: ColorScheme,
    darkScheme: ColorScheme,
    onSelect: (ThemeMode) -> Unit,
) {
    val themeDescription = stringResource(R.string.theme)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .semantics { contentDescription = themeDescription },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            val isSelected = mode == selected
            Surface(
                onClick = { onSelect(mode) },
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = isSelected
                    },
                shape = MaterialTheme.shapes.largeIncreased,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        ThemePreviewArt(
                            mode = mode,
                            lightScheme = lightScheme,
                            darkScheme = darkScheme,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp),
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ms_check),
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = themePreviewLabel(mode),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewArt(
    mode: ThemeMode,
    lightScheme: ColorScheme,
    darkScheme: ColorScheme,
    modifier: Modifier = Modifier,
) {
    val frameShape = RoundedCornerShape(12.dp)
    val frameBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    when (mode) {
        ThemeMode.LIGHT -> MiniDenaroSurface(
            scheme = lightScheme,
            modifier = modifier
                .clip(frameShape)
                .border(1.dp, frameBorder, frameShape),
        )

        ThemeMode.DARK -> MiniDenaroSurface(
            scheme = darkScheme,
            modifier = modifier
                .clip(frameShape)
                .border(1.dp, frameBorder, frameShape),
        )

        ThemeMode.SYSTEM -> Row(
            modifier = modifier
                .clip(frameShape)
                .border(1.dp, frameBorder, frameShape),
        ) {
            MiniDenaroSurface(
                scheme = lightScheme,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                compact = true,
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(frameBorder),
            )
            MiniDenaroSurface(
                scheme = darkScheme,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                compact = true,
            )
        }
    }
}

@Composable
private fun MiniDenaroSurface(
    scheme: ColorScheme,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Column(
        modifier = modifier
            .background(scheme.surface)
            .padding(horizontal = if (compact) 5.dp else 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(scheme.primaryContainer)
                .padding(horizontal = if (compact) 5.dp else 7.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.45f)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(scheme.onPrimaryContainer.copy(alpha = 0.4f)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(scheme.onPrimaryContainer.copy(alpha = 0.85f)),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MiniListRow(
                scheme = scheme,
                shape = RoundedCornerShape(
                    topStart = 6.dp,
                    topEnd = 6.dp,
                    bottomStart = 2.dp,
                    bottomEnd = 2.dp,
                ),
                compact = compact,
            )
            MiniListRow(
                scheme = scheme,
                shape = RoundedCornerShape(
                    topStart = 2.dp,
                    topEnd = 2.dp,
                    bottomStart = 6.dp,
                    bottomEnd = 6.dp,
                ),
                compact = compact,
            )
        }
    }
}

@Composable
private fun MiniListRow(
    scheme: ColorScheme,
    shape: RoundedCornerShape,
    compact: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(shape)
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(scheme.secondaryContainer),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.65f)
                .height(3.5.dp)
                .clip(CircleShape)
                .background(scheme.onSurface.copy(alpha = 0.35f)),
        )
    }
}

@Composable
private fun <T> ChoiceBottomSheet(
    title: String,
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    supportingLabel: (@Composable (T) -> String?)? = null,
    leadingIcon: ((T) -> Int)? = null,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp),
            )
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                choices.forEachIndexed { index, choice ->
                    val isSelected = choice == selected
                    val supporting = supportingLabel?.invoke(choice)
                    SegmentedListItem(
                        selected = isSelected,
                        onClick = { onSelect(choice) },
                        shapes = ListItemDefaults.segmentedShapes(index, choices.size),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedLeadingContentColor =
                                MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedSupportingContentColor =
                                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                            selectedTrailingContentColor =
                                MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        leadingContent = leadingIcon?.let { iconProvider ->
                            {
                                SettingsIconBadge(
                                    icon = iconProvider(choice),
                                    containerColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    contentColor = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        },
                        supportingContent = supporting?.let { text ->
                            { Text(text) }
                        },
                        trailingContent = if (isSelected) {
                            {
                                Icon(
                                    painter = painterResource(R.drawable.ms_check),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.semantics {
                            role = Role.RadioButton
                        },
                    ) {
                        Text(
                            text = label(choice),
                            style = if (isSelected) {
                                MaterialTheme.typography.titleMediumEmphasized
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsSectionHeader(
    @StringRes label: Int,
    isFirst: Boolean = false,
) {
    Text(
        text = stringResource(label),
        modifier = Modifier.padding(
            start = 12.dp,
            top = if (isFirst) 8.dp else 24.dp,
            end = 12.dp,
            bottom = 10.dp,
        ),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun SettingsIconBadge(
    @DrawableRes icon: Int,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    DenaroIconBadge(
        icon = icon,
        containerColor = if (enabled) {
            containerColor
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
        },
        contentColor = if (enabled) {
            contentColor
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        },
        size = 40.dp,
        iconSize = 20.dp,
    )
}

@Composable
internal fun SettingsItem(
    @DrawableRes icon: Int,
    title: String,
    value: String,
    shapes: ListItemShapes,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showChevron: Boolean = false,
    titleColor: Color = Color.Unspecified,
    iconContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    iconContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val resolvedTrailing: (@Composable () -> Unit)? = trailingContent ?: if (showChevron) {
        {
            Icon(
                painter = painterResource(R.drawable.ms_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        null
    }
    SegmentedListItem(
        onClick = onClick,
        enabled = enabled,
        shapes = shapes,
        colors = denaroSegmentedItemColors(),
        leadingContent = {
            SettingsIconBadge(
                icon = icon,
                enabled = enabled,
                containerColor = iconContainerColor,
                contentColor = iconContentColor,
            )
        },
        supportingContent = { Text(value) },
        trailingContent = resolvedTrailing,
        modifier = modifier,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = titleColor,
        )
    }
}

@Composable
internal fun SwitchSettingsItem(
    @DrawableRes icon: Int,
    title: String,
    value: String,
    checked: Boolean,
    shapes: ListItemShapes,
    enabled: Boolean = true,
    iconContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    iconContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    onCheckedChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        onClick = { if (enabled) onCheckedChange(!checked) },
        enabled = enabled,
        shapes = shapes,
        colors = denaroSegmentedItemColors(),
        leadingContent = {
            SettingsIconBadge(
                icon = icon,
                enabled = enabled,
                containerColor = iconContainerColor,
                contentColor = iconContentColor,
            )
        },
        supportingContent = { Text(value) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                thumbContent = if (checked) {
                    {
                        Icon(
                            painter = painterResource(R.drawable.ms_check),
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
            )
        },
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

@Composable
private fun themePreviewLabel(value: ThemeMode): String = stringResource(
    when (value) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.light
        ThemeMode.DARK -> R.string.dark
    },
)

@Composable
private fun languageLabel(value: LanguageOption): String = when (value) {
    LanguageOption.SYSTEM -> stringResource(R.string.system_default)
    LanguageOption.ENGLISH -> stringResource(R.string.english)
    LanguageOption.ITALIAN -> stringResource(R.string.italian)
    LanguageOption.SPANISH -> "Español"
}

@Composable
private fun defaultScreenLabel(value: DefaultScreen): String = stringResource(
    when (value) {
        DefaultScreen.HOME -> R.string.home
        DefaultScreen.ACCOUNTS -> R.string.accounts
        DefaultScreen.ACTIVITY -> R.string.activity
        DefaultScreen.DEBTS -> R.string.debts_and_credits
    },
)

@DrawableRes
private fun defaultScreenIcon(value: DefaultScreen): Int = when (value) {
    DefaultScreen.HOME -> R.drawable.ms_home
    DefaultScreen.ACCOUNTS -> R.drawable.ms_account_balance_wallet
    DefaultScreen.ACTIVITY -> R.drawable.ms_receipt_long
    DefaultScreen.DEBTS -> R.drawable.ms_handshake
}

@Composable
private fun hideModeLabel(value: DefaultHideMode): String = stringResource(
    when (value) {
        DefaultHideMode.BALANCES_ONLY -> R.string.hide_mode_balances_only
        DefaultHideMode.ALL_AMOUNTS -> R.string.hide_mode_all_amounts
    },
)

@Composable
private fun hideModeSummary(value: DefaultHideMode): String = stringResource(
    when (value) {
        DefaultHideMode.BALANCES_ONLY -> R.string.hide_mode_balances_only_summary
        DefaultHideMode.ALL_AMOUNTS -> R.string.hide_mode_all_amounts_summary
    },
)

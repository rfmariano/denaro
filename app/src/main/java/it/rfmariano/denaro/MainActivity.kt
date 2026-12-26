package it.rfmariano.denaro

import android.graphics.Color as AndroidColor
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.ReportDrawn
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.rfmariano.denaro.data.finance.DatabaseInitializationError
import it.rfmariano.denaro.data.migration.MigrationResult
import it.rfmariano.denaro.data.migration.MigrationViewModel
import it.rfmariano.denaro.data.preferences.ThemeMode
import it.rfmariano.denaro.data.security.AndroidDeviceAuthenticator
import it.rfmariano.denaro.quickentry.QuickEntryAction
import it.rfmariano.denaro.quickentry.QuickEntryIntent
import it.rfmariano.denaro.quickentry.QuickEntryPrefill
import it.rfmariano.denaro.quickentry.QuickEntryRequest
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import it.rfmariano.denaro.ui.AppLockGate
import it.rfmariano.denaro.ui.DenaroApp
import it.rfmariano.denaro.ui.DenaroAppPreloader
import it.rfmariano.denaro.ui.DenaroIconBadge
import it.rfmariano.denaro.ui.StartupLoading
import it.rfmariano.denaro.ui.rememberDenaroAppState
import it.rfmariano.denaro.ui.theme.DenaroTheme

class MainActivity : AppCompatActivity() {
    private val migrationViewModel by viewModels<MigrationViewModel>()
    private var quickEntryRequest by mutableStateOf<QuickEntryRequest?>(null)
    private var quickEntrySequence = 0L
    private var lockOnStop = false

    override fun onStart() {
        lockOnStop = false
        val denaroApplication = application as DenaroApplication
        denaroApplication.processUnlockSession.onAppForegrounded(
            elapsedRealtimeMillis = SystemClock.elapsedRealtime(),
            appLockEnabled = denaroApplication.securityPreferencesRepository
                .state.value.appLockEnabled,
        )
        super.onStart()
    }

    override fun onStop() {
        super.onStop()
        val shouldLockNow = isFinishing || lockOnStop
        lockOnStop = false
        if (!isChangingConfigurations) {
            val session = (application as DenaroApplication).processUnlockSession
            if (shouldLockNow) {
                session.lock()
            } else {
                session.onAppBackgrounded(SystemClock.elapsedRealtime())
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            acceptQuickEntryIntent(intent)
        } else {
            restoreQuickEntryRequest(savedInstanceState)
        }
        val denaroApplication = application as DenaroApplication
        val financeSessionProvider = denaroApplication.financeSessionProvider
        val securityPreferencesRepository = denaroApplication.securityPreferencesRepository
        val processUnlockSession = denaroApplication.processUnlockSession
        denaroApplication.preferencesRepository.applyStoredLanguage()
        val initialSecurity = securityPreferencesRepository.state.value
        applyScreenSecurity(initialSecurity.screenSecurityEnabled || initialSecurity.appLockEnabled)
        splashScreen.setKeepOnScreenCondition {
            shouldKeepSplashVisible(
                migrationResult = migrationViewModel.result.value,
                hasFinanceSession = financeSessionProvider.session.value != null,
                appLocked = securityPreferencesRepository.state.value.appLockEnabled &&
                    !processUnlockSession.unlocked.value,
                hasInitializationError = financeSessionProvider.initializationError.value != null,
            )
        }
        enableEdgeToEdge()
        val rootBackLockCallback = object : OnBackPressedCallback(
            initialSecurity.appLockEnabled,
        ) {
            override fun handleOnBackPressed() {
                lockOnStop = true
                isEnabled = false
                try {
                    onBackPressedDispatcher.onBackPressed()
                } finally {
                    isEnabled = securityPreferencesRepository.state.value.appLockEnabled
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, rootBackLockCallback)
        setContent {
            val preferences by denaroApplication.preferencesRepository.state
                .collectAsStateWithLifecycle()
            val migrationResult by migrationViewModel.result.collectAsStateWithLifecycle()
            val financeSession by financeSessionProvider.session.collectAsStateWithLifecycle()
            val initializationError by financeSessionProvider.initializationError
                .collectAsStateWithLifecycle()
            val securityPreferences by securityPreferencesRepository.state
                .collectAsStateWithLifecycle()
            val processUnlocked by processUnlockSession.unlocked.collectAsStateWithLifecycle()
            val authenticator = remember { AndroidDeviceAuthenticator(this) }
            val screenProtected =
                securityPreferences.screenSecurityEnabled || securityPreferences.appLockEnabled
            val canInitializeAppData = shouldInitializeAppData(
                appLockEnabled = securityPreferences.appLockEnabled,
                processUnlocked = processUnlocked,
            )
            var pendingLaunchRestore by rememberSaveable { mutableStateOf(false) }
            var recoveryInProgress by remember { mutableStateOf(false) }
            val recoveryScope = rememberCoroutineScope()
            LaunchedEffect(securityPreferences.appLockEnabled) {
                rootBackLockCallback.isEnabled = securityPreferences.appLockEnabled
            }
            LaunchedEffect(screenProtected) {
                applyScreenSecurity(screenProtected)
            }
            LaunchedEffect(canInitializeAppData) {
                if (canInitializeAppData) {
                    migrationViewModel.startIfNeeded()
                }
            }
            LaunchedEffect(canInitializeAppData, migrationResult) {
                if (!canInitializeAppData) return@LaunchedEffect
                when (migrationResult) {
                    MigrationResult.NotNeeded, is MigrationResult.Success -> {
                        financeSessionProvider.initialize(
                            resources.configuration.locales[0].toLanguageTag(),
                        )
                    }

                    null, is MigrationResult.Failure -> Unit
                }
            }
            val useDarkTheme = when (preferences.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LaunchedEffect(useDarkTheme) {
                val barStyle = if (useDarkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }
            DenaroTheme(
                darkTheme = useDarkTheme,
                dynamicColor = preferences.dynamicColor,
                amoledBlack = preferences.amoledBlack,
            ) {
                val windowBackgroundColor = MaterialTheme.colorScheme.background
                LaunchedEffect(windowBackgroundColor) {
                    window.setBackgroundDrawable(windowBackgroundColor.toArgb().toDrawable())
                }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    AppLockGate(
                        appLockEnabled = securityPreferences.appLockEnabled,
                        processUnlocked = processUnlocked,
                        authenticator = authenticator,
                        processUnlockSession = processUnlockSession,
                    ) {
                        val session = financeSession
                        val currentAppState = session?.let {
                            rememberDenaroAppState(session = it)
                        }
                        if (currentAppState != null) {
                            DenaroAppPreloader(currentAppState)
                        }
                        MigrationGate(
                            result = migrationResult,
                            onRetry = migrationViewModel::retry,
                        ) {
                            val currentInitError = initializationError
                            when {
                                currentInitError != null -> {
                                    DatabaseRecoveryScreen(
                                        error = currentInitError,
                                        busy = recoveryInProgress,
                                        onRetry = {
                                            if (recoveryInProgress) return@DatabaseRecoveryScreen
                                            pendingLaunchRestore = false
                                            recoveryScope.launch {
                                                recoveryInProgress = true
                                                try {
                                                    financeSessionProvider.retryInitialization(
                                                        resources.configuration.locales[0]
                                                            .toLanguageTag(),
                                                    )
                                                } finally {
                                                    recoveryInProgress = false
                                                }
                                            }
                                        },
                                        onRestoreFromBackup = {
                                            if (recoveryInProgress) return@DatabaseRecoveryScreen
                                            pendingLaunchRestore = true
                                            recoveryScope.launch {
                                                recoveryInProgress = true
                                                try {
                                                    financeSessionProvider.resetDatabase(
                                                        resources.configuration.locales[0]
                                                            .toLanguageTag(),
                                                    )
                                                    if (financeSessionProvider.session.value == null) {
                                                        pendingLaunchRestore = false
                                                    }
                                                } finally {
                                                    recoveryInProgress = false
                                                }
                                            }
                                        },
                                        onResetDatabase = {
                                            if (recoveryInProgress) return@DatabaseRecoveryScreen
                                            pendingLaunchRestore = false
                                            recoveryScope.launch {
                                                recoveryInProgress = true
                                                try {
                                                    financeSessionProvider.resetDatabase(
                                                        resources.configuration.locales[0]
                                                            .toLanguageTag(),
                                                    )
                                                } finally {
                                                    recoveryInProgress = false
                                                }
                                            }
                                        },
                                    )
                                }

                                currentAppState == null -> StartupLoading()

                                else -> DenaroApp(
                                    state = currentAppState,
                                    financeSessionProvider = financeSessionProvider,
                                    preferencesRepository = denaroApplication.preferencesRepository,
                                    securityPreferencesRepository = securityPreferencesRepository,
                                    processUnlockSession = processUnlockSession,
                                    authenticator = authenticator,
                                    quickEntryRequest = quickEntryRequest,
                                    onQuickEntryConsumed = ::consumeQuickEntryRequest,
                                    initialLaunchRestore = pendingLaunchRestore,
                                    onInitialLaunchRestoreConsumed = {
                                        pendingLaunchRestore = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        quickEntryRequest?.let { pending ->
            outState.putLong(STATE_QUICK_ENTRY_ID, pending.id)
            outState.putString(STATE_QUICK_ENTRY_ACTION, pending.action.name)
            pending.prefill?.let { prefill ->
                outState.putString(STATE_QUICK_ENTRY_PREFILL, Json.encodeToString(prefill))
            }
        }
    }

    private fun restoreQuickEntryRequest(savedInstanceState: Bundle) {
        val actionName = savedInstanceState.getString(STATE_QUICK_ENTRY_ACTION) ?: return
        val action = runCatching { QuickEntryAction.valueOf(actionName) }.getOrNull() ?: return
        val id = savedInstanceState.getLong(STATE_QUICK_ENTRY_ID, 0L)
        if (id == 0L) return
        val prefill = savedInstanceState.getString(STATE_QUICK_ENTRY_PREFILL)?.let { json ->
            runCatching { Json.decodeFromString<QuickEntryPrefill>(json) }.getOrNull()
        }
        quickEntryRequest = QuickEntryRequest(
            id = id,
            action = action,
            prefill = prefill,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptQuickEntryIntent(intent)
    }

    private fun acceptQuickEntryIntent(intent: Intent?) {
        val parsed = QuickEntryIntent.parsePayload(intent) ?: return
        quickEntrySequence += 1
        quickEntryRequest = QuickEntryRequest(
            id = SystemClock.elapsedRealtimeNanos() + quickEntrySequence,
            action = parsed.action,
            prefill = parsed.prefill,
        )
    }

    private fun consumeQuickEntryRequest(requestId: Long) {
        if (quickEntryRequest?.id != requestId) return
        quickEntryRequest = null
        setIntent(QuickEntryIntent.clear(intent))
    }

    private fun applyScreenSecurity(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private companion object {
        const val STATE_QUICK_ENTRY_ID = "quick_entry_id"
        const val STATE_QUICK_ENTRY_ACTION = "quick_entry_action"
        const val STATE_QUICK_ENTRY_PREFILL = "quick_entry_prefill"
    }
}

internal fun shouldInitializeAppData(
    appLockEnabled: Boolean,
    processUnlocked: Boolean,
): Boolean = !appLockEnabled || processUnlocked

internal fun shouldKeepSplashVisible(
    migrationResult: MigrationResult?,
    hasFinanceSession: Boolean,
    appLocked: Boolean = false,
    hasInitializationError: Boolean = false,
): Boolean {
    if (appLocked || hasInitializationError) return false
    return when (migrationResult) {
        null -> true
        is MigrationResult.Failure -> false
        MigrationResult.NotNeeded, is MigrationResult.Success -> !hasFinanceSession
    }
}

@Composable
private fun MigrationGate(
    result: MigrationResult?,
    onRetry: () -> Unit,
    content: @Composable () -> Unit,
) {
    when (val current = result) {
        null -> StartupLoading()
        MigrationResult.NotNeeded,
        is MigrationResult.Success,
            -> content()

        is MigrationResult.Failure -> MigrationFailure(
            message = current.message,
            onRetry = onRetry,
        )
    }
}

@Composable
private fun DatabaseRecoveryScreen(
    error: DatabaseInitializationError,
    busy: Boolean,
    onRetry: () -> Unit,
    onRestoreFromBackup: () -> Unit,
    onResetDatabase: () -> Unit,
) {
    var showRestoreConfirm by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }

    ReportDrawn()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DenaroIconBadge(
                icon = R.drawable.ms_shield,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                size = 76.dp,
                iconSize = 36.dp,
            )
            Text(
                text = stringResource(R.string.database_recovery_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                text = stringResource(
                    if (error.keyUnavailable) {
                        R.string.database_recovery_key_unavailable_description
                    } else {
                        R.string.database_recovery_description
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onRetry,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.retry))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { showRestoreConfirm = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.database_recovery_restore_backup))
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = { showResetConfirm = true },
                enabled = !busy,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(stringResource(R.string.database_recovery_reset_database))
            }
        }
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ms_shield),
                    contentDescription = null,
                )
            },
            title = { Text(stringResource(R.string.database_recovery_restore_confirm_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.database_recovery_restore_confirm_message))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        showRestoreConfirm = false
                        onRestoreFromBackup()
                    },
                ) {
                    Text(stringResource(R.string.continue_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ms_shield),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(stringResource(R.string.database_recovery_reset_confirm_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.database_recovery_reset_confirm_message))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        showResetConfirm = false
                        onResetDatabase()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(stringResource(R.string.database_recovery_reset_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun MigrationFailure(
    message: String,
    onRetry: () -> Unit,
) {
    ReportDrawn()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DenaroIconBadge(
                icon = R.drawable.ms_shield,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                size = 76.dp,
                iconSize = 36.dp,
            )
            Text(
                text = stringResource(R.string.migration_failed),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp),
            )
            Button(
                onClick = onRetry,
                modifier = Modifier.padding(top = 24.dp),
            ) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package it.rfmariano.denaro.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.backup.BackupPreview
import it.rfmariano.denaro.data.backup.BackupRecordCounts
import it.rfmariano.denaro.data.finance.FinanceSessionProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class ExportProtectionIntent { PASSWORD, NONE }

internal sealed interface ExportDocumentAction {
    data class RequestPassword(val uri: Uri) : ExportDocumentAction
    data class CreatePlain(val uri: Uri) : ExportDocumentAction
}

internal fun exportDocumentAction(
    uri: Uri?,
    protection: ExportProtectionIntent?,
): ExportDocumentAction? = when {
    uri == null || protection == null -> null
    protection == ExportProtectionIntent.PASSWORD -> ExportDocumentAction.RequestPassword(uri)
    else -> ExportDocumentAction.CreatePlain(uri)
}

internal enum class BackupOperation {
    CREATE,
    CHECK_RESTORE,
    RESTORE,
    ERASE,
}

@Composable
internal fun BackupSettings(
    financeSessionProvider: FinanceSessionProvider,
    snackbarHostState: SnackbarHostState,
    exportStatementRow: @Composable () -> Unit,
    launchRestoreOnOpen: Boolean = false,
    onBackupRestored: () -> Unit = {},
) {
    val context = LocalContext.current
    val session by financeSessionProvider.session.collectAsStateWithLifecycle()
    val activeSession = session
    val service = activeSession?.backupService
    val backupViewModel: BackupSettingsViewModel = viewModel(
        key = "backup-settings-${activeSession?.id ?: "unavailable"}",
        factory = viewModelFactory {
            BackupSettingsViewModel(
                activeSession?.let { currentSession ->
                    currentSession.backupService?.let {
                        ContentResolverBackupTaskRunner(
                            service = it,
                            contentResolver = context.applicationContext.contentResolver,
                            cacheDirectory = context.applicationContext.cacheDir,
                            processDueRecurrences = currentSession.repository::processDueRecurrences,
                        )
                    }
                },
            )
        },
    )
    val uiState by backupViewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val restoreEnabled = service != null && session?.isDemo == false
    val busy = uiState.operation != null
    var pendingExportProtection by rememberSaveable {
        mutableStateOf<ExportProtectionIntent?>(null)
    }
    var launchRestoreHandled by rememberSaveable { mutableStateOf(false) }

    val backupFailed = stringResource(R.string.backup_failed)
    val backupCreated = stringResource(R.string.backup_created)
    val restoreFailed = stringResource(R.string.restore_failed)
    val restoreComplete = stringResource(R.string.restore_complete)
    val backupAlreadyCurrent = stringResource(R.string.backup_already_current)
    val chooseDenaroBackup = stringResource(R.string.choose_denaro_backup)
    val eraseComplete = stringResource(R.string.erase_data_complete)
    val eraseFailed = stringResource(R.string.erase_data_failed)
    val passwordRequired = stringResource(R.string.backup_password_required)
    val wrongPassword = stringResource(R.string.backup_wrong_password)
    val invalidBackup = stringResource(R.string.backup_invalid)

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE),
    ) { uri ->
        val protection = pendingExportProtection
        pendingExportProtection = null
        if (service != null) {
            when (val action = exportDocumentAction(uri, protection)) {
                is ExportDocumentAction.RequestPassword -> {
                    backupViewModel.requestExportPassword(action.uri)
                }

                is ExportDocumentAction.CreatePlain -> backupViewModel.create(action.uri, null)
                null -> Unit
            }
        }
    }

    val openDocument =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    val displayName = withContext(Dispatchers.IO) {
                        context.contentResolver.displayName(uri)
                    }
                    if (isDenaroBackupFileName(displayName)) {
                        backupViewModel.inspect(uri, null)
                    } else {
                        backupViewModel.publishResult(BackupResult.CHOOSE_DENARO_BACKUP)
                    }
                }
            }
        }

    LaunchedEffect(launchRestoreOnOpen, restoreEnabled, busy) {
        if (launchRestoreOnOpen && !launchRestoreHandled && restoreEnabled && !busy) {
            launchRestoreHandled = true
            openDocument.launch(arrayOf(BACKUP_MIME_TYPE))
        }
    }

    val resultMessage = when (uiState.result) {
        BackupResult.CREATED -> backupCreated
        BackupResult.CREATE_FAILED -> backupFailed
        BackupResult.ALREADY_CURRENT -> backupAlreadyCurrent
        BackupResult.RESTORE_COMPLETE -> restoreComplete
        BackupResult.RESTORE_FAILED -> restoreFailed
        BackupResult.ERASE_COMPLETE -> eraseComplete
        BackupResult.ERASE_FAILED -> eraseFailed
        BackupResult.PASSWORD_REQUIRED -> passwordRequired
        BackupResult.WRONG_PASSWORD -> wrongPassword
        BackupResult.INVALID_BACKUP -> invalidBackup
        BackupResult.CHOOSE_DENARO_BACKUP -> chooseDenaroBackup
        null -> null
    }
    LaunchedEffect(uiState.result, resultMessage) {
        val result = uiState.result ?: return@LaunchedEffect
        val message = resultMessage ?: return@LaunchedEffect
        if (result == BackupResult.RESTORE_COMPLETE) {
            onBackupRestored()
        }
        snackbarHostState.showSnackbar(message)
        backupViewModel.consumeResult(result)
    }

    val creatingBackup = uiState.operation == BackupOperation.CREATE
    val restoringBackup = uiState.operation == BackupOperation.CHECK_RESTORE ||
        uiState.operation == BackupOperation.RESTORE
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        exportStatementRow()
        SettingsItem(
            icon = R.drawable.ms_save,
            title = stringResource(R.string.create_backup),
            value = stringResource(R.string.create_backup_description),
            enabled = service != null && !busy,
            shapes = ListItemDefaults.segmentedShapes(1, 3),
            trailingContent = if (creatingBackup) {
                {
                    BackupOperationIndicator(
                        visible = true,
                        tag = "create_backup_progress",
                    )
                }
            } else {
                null
            },
            onClick = { backupViewModel.showDialog(BackupDialog.PROTECTION) },
        )
        SettingsItem(
            icon = R.drawable.ms_settings_backup_restore,
            title = stringResource(R.string.restore_backup),
            value = stringResource(
                if (session?.isDemo == true) {
                    R.string.restore_backup_demo_description
                } else {
                    R.string.restore_backup_description
                },
            ),
            enabled = restoreEnabled && !busy,
            shapes = ListItemDefaults.segmentedShapes(2, 3),
            trailingContent = if (restoringBackup) {
                {
                    BackupOperationIndicator(
                        visible = true,
                        tag = "restore_backup_progress",
                    )
                }
            } else {
                null
            },
            onClick = { openDocument.launch(arrayOf(BACKUP_MIME_TYPE)) },
        )
    }
    Spacer(Modifier.height(12.dp))
    EraseDataRow(
        enabled = restoreEnabled && !busy,
        isDemo = session?.isDemo == true,
        erasing = uiState.operation == BackupOperation.ERASE,
        onClick = { backupViewModel.showDialog(BackupDialog.ERASE_CONFIRM) },
    )

    when (uiState.dialog) {
        BackupDialog.PROTECTION -> AlertDialog(
            onDismissRequest = backupViewModel::dismissDialog,
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ms_lock),
                    contentDescription = null,
                )
            },
            title = { Text(stringResource(R.string.protect_backup)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.protect_backup_description))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingExportProtection = ExportProtectionIntent.PASSWORD
                    backupViewModel.showDialog(null)
                    createDocument.launch(defaultBackupName())
                }) { Text(stringResource(R.string.use_password)) }
            },
            dismissButton = {
                TextButton(onClick = { backupViewModel.showDialog(BackupDialog.PLAIN_WARNING) }) {
                    Text(stringResource(R.string.without_password))
                }
            },
        )

        BackupDialog.PLAIN_WARNING -> AlertDialog(
            onDismissRequest = backupViewModel::dismissDialog,
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ms_shield),
                    contentDescription = null,
                )
            },
            title = { Text(stringResource(R.string.unprotected_backup)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.unprotected_backup_warning))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingExportProtection = ExportProtectionIntent.NONE
                    backupViewModel.showDialog(null)
                    createDocument.launch(defaultBackupName())
                }) { Text(stringResource(R.string.continue_action)) }
            },
            dismissButton = {
                TextButton(onClick = backupViewModel::dismissDialog) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )

        BackupDialog.CREATE_PASSWORD -> PasswordDialog(
            title = stringResource(R.string.backup_password),
            description = stringResource(R.string.backup_password_description),
            showConfirmation = true,
            onDismiss = backupViewModel::cancelPendingExport,
            onConfirm = { enteredPassword ->
                val uri = uiState.pendingUri
                if (uri == null) {
                    enteredPassword.fill('\u0000')
                    backupViewModel.dismissDialog()
                } else {
                    backupViewModel.create(uri, enteredPassword)
                }
            },
        )

        BackupDialog.RESTORE_PASSWORD -> PasswordDialog(
            title = stringResource(R.string.enter_backup_password),
            description = stringResource(R.string.enter_backup_password_description),
            showConfirmation = false,
            errorMessage = if (uiState.restorePasswordError) wrongPassword else null,
            onInputChanged = backupViewModel::clearRestorePasswordError,
            onDismiss = backupViewModel::dismissDialog,
            onConfirm = { entered ->
                val uri = uiState.pendingUri
                backupViewModel.clearRestorePasswordError()
                if (uri != null) {
                    backupViewModel.inspect(uri, entered)
                } else {
                    entered.fill('\u0000')
                }
            },
        )

        BackupDialog.RESTORE_CONFIRM -> uiState.candidate?.let { value ->
            RestoreConfirmationDialog(
                preview = value.preview,
                currentCounts = value.currentCounts,
                busy = busy,
                onDismiss = backupViewModel::dismissDialog,
                onConfirm = backupViewModel::confirmRestore,
            )
        }

        BackupDialog.ERASE_CONFIRM -> EraseDataConfirmationDialog(
            onDismiss = backupViewModel::dismissDialog,
            onConfirm = backupViewModel::confirmErase,
        )

        null -> Unit
    }

    uiState.operation?.let { BackupProgressDialog(it) }
}

@Composable
internal fun RestoreConfirmationDialog(
    preview: BackupPreview,
    currentCounts: BackupRecordCounts,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val replacesCurrentData = currentCounts.total > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ms_settings_backup_restore),
                contentDescription = null,
            )
        },
        title = {
            Text(
                stringResource(
                    if (replacesCurrentData) R.string.restore_backup_question
                    else R.string.restore_backup_neutral_question,
                ),
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.backup_preview,
                        DateFormat.getDateTimeInstance().format(Date(preview.createdAt)),
                        preview.appVersion,
                        preview.counts.total,
                    ),
                )
                Text(
                    stringResource(
                        if (replacesCurrentData) R.string.restore_replaces_records
                        else R.string.restore_into_empty,
                        if (replacesCurrentData) currentCounts.total else preview.counts.total,
                    ),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onConfirm) {
                Text(stringResource(R.string.restore))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun BackupProgressDialog(operation: BackupOperation) {
    val title = when (operation) {
        BackupOperation.CREATE -> stringResource(R.string.creating_backup)
        BackupOperation.CHECK_RESTORE -> stringResource(R.string.checking_backup)
        BackupOperation.RESTORE -> stringResource(R.string.restoring_backup)
        BackupOperation.ERASE -> return
    }

    BackHandler { }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .testTag("backup_progress_dialog"),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier.padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DenaroLoadingIndicator(
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("backup_dialog_progress"),
                )
                Column(modifier = Modifier.padding(start = 18.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(
                        text = stringResource(R.string.backup_progress_description),
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun EraseDataRow(
    enabled: Boolean,
    isDemo: Boolean,
    erasing: Boolean,
    onClick: () -> Unit,
) {
    val actionColor = MaterialTheme.colorScheme.error.copy(alpha = if (enabled) 1f else 0.38f)
    SettingsItem(
        icon = R.drawable.ms_delete,
        title = stringResource(R.string.erase_data),
        value = stringResource(
            if (isDemo) R.string.erase_data_demo_description else R.string.erase_data_description,
        ),
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        titleColor = actionColor,
        iconContainerColor = MaterialTheme.colorScheme.errorContainer,
        iconContentColor = MaterialTheme.colorScheme.onErrorContainer,
        trailingContent = if (erasing) {
            { BackupOperationIndicator(visible = true, tag = "erase_data_progress") }
        } else {
            null
        },
        modifier = Modifier.testTag("erase_data_action"),
        onClick = onClick,
    )
}

@Composable
internal fun EraseDataConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ms_delete),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text(stringResource(R.string.erase_data_question)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.erase_data_warning))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.testTag("erase_data_confirm"),
            ) {
                Text(stringResource(R.string.erase))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun BackupOperationIndicator(visible: Boolean, tag: String) {
    if (visible) {
        CircularProgressIndicator(
            modifier = Modifier
                .size(24.dp)
                .testTag(tag),
            strokeWidth = 2.5.dp,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordDialog(
    title: String,
    description: String,
    showConfirmation: Boolean,
    errorMessage: String? = null,
    onInputChanged: () -> Unit = {},
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    val passwordState = remember { TextFieldState() }
    val confirmationState = remember { TextFieldState() }
    val passwordText: CharSequence = passwordState.text
    val confirmationText: CharSequence = confirmationState.text
    val hasPassword = passwordText.isNotEmpty()
    val hasConfirmation = confirmationText.isNotEmpty()
    val matches = !showConfirmation || charSequenceEquals(passwordText, confirmationText)
    val canConfirm = hasPassword && matches
    val passwordFocusRequester = remember { FocusRequester() }
    val confirmationFocusRequester = remember { FocusRequester() }

    fun submit() {
        if (!canConfirm) return
        val text = passwordState.text
        val passwordChars = CharArray(text.length) { text[it] }
        passwordState.clearText()
        confirmationState.clearText()
        onConfirm(passwordChars)
    }

    fun dismiss() {
        passwordState.clearText()
        confirmationState.clearText()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text(title) },
        text = {
            LaunchedEffect(Unit) {
                passwordFocusRequester.requestFocus()
            }
            LaunchedEffect(passwordState, confirmationState) {
                var initialValue = true
                snapshotFlow {
                    val password = passwordState.text
                    val confirmation = confirmationState.text
                    PasswordInputFingerprint(
                        passwordLength = password.length,
                        passwordHash = charSequenceHash(password),
                        confirmationLength = confirmation.length,
                        confirmationHash = charSequenceHash(confirmation),
                    )
                }.collect {
                    if (initialValue) initialValue = false else onInputChanged()
                }
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(description)
                OutlinedSecureTextField(
                    shape = MaterialTheme.shapes.large,
                    state = passwordState,
                    label = { Text(stringResource(R.string.password)) },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (showConfirmation) ImeAction.Next else ImeAction.Done,
                    ),
                    onKeyboardAction = {
                        if (showConfirmation) confirmationFocusRequester.requestFocus()
                        else submit()
                    },
                    isError = errorMessage != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(passwordFocusRequester)
                        .testTag("password_input"),
                )
                if (showConfirmation) {
                    OutlinedSecureTextField(
                        shape = MaterialTheme.shapes.large,
                        state = confirmationState,
                        label = { Text(stringResource(R.string.confirm_password)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        onKeyboardAction = { submit() },
                        isError = hasConfirmation && !matches,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(confirmationFocusRequester)
                            .testTag("password_confirmation_input"),
                    )
                }
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(
                        text = stringResource(
                            if (hasPassword) R.string.password_guidance else R.string.password_required,
                        ),
                    )
                }
                if (showConfirmation && hasConfirmation && !matches) {
                    Text(
                        text = stringResource(R.string.passwords_do_not_match),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canConfirm, onClick = ::submit) {
                Text(stringResource(R.string.continue_action))
            }
        },
        dismissButton = {
            TextButton(onClick = ::dismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private data class PasswordInputFingerprint(
    val passwordLength: Int,
    val passwordHash: Long,
    val confirmationLength: Int,
    val confirmationHash: Long,
)

private fun charSequenceEquals(a: CharSequence, b: CharSequence): Boolean {
    if (a.length != b.length) return false
    for (index in 0 until a.length) {
        if (a[index] != b[index]) return false
    }
    return true
}

private fun charSequenceHash(value: CharSequence): Long {
    var hash = -3750763034362895579L
    for (index in 0 until value.length) {
        hash = hash xor value[index].code.toLong()
        hash *= 1099511628211L
    }
    return hash
}

private fun defaultBackupName(): String =
    "denaro-backup-${SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ROOT).format(Date())}.denaro"

internal fun isDenaroBackupFileName(displayName: String?): Boolean =
    displayName?.endsWith(BACKUP_EXTENSION, ignoreCase = true) == true

private fun ContentResolver.displayName(uri: Uri): String? = runCatching {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
    }
}.getOrNull()

private const val BACKUP_MIME_TYPE = "application/octet-stream"
private const val BACKUP_EXTENSION = ".denaro"

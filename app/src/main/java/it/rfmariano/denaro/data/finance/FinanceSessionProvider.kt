package it.rfmariano.denaro.data.finance

import android.content.Context
import it.rfmariano.denaro.data.backup.DenaroBackupService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class DatabaseInitializationError(
    val message: String,
    val keyUnavailable: Boolean,
)

data class FinanceSession(
    val id: Long,
    val repository: FinanceRepository,
    val isDemo: Boolean,
    val initialDashboardMonth: String,
    val recurrenceStartupFailed: Boolean = false,
    val backupService: DenaroBackupService? = null,
)

private val NoInitializationError: StateFlow<DatabaseInitializationError?> = MutableStateFlow(null)

interface FinanceSessionProvider {
    val session: StateFlow<FinanceSession?>

    val initializationError: StateFlow<DatabaseInitializationError?>
        get() = NoInitializationError

    suspend fun initialize(localeTag: String)

    suspend fun retryInitialization(localeTag: String) = initialize(localeTag)

    suspend fun resetDatabase(localeTag: String) = Unit

    suspend fun setDemoMode(enabled: Boolean, localeTag: String)

    fun clearRecurrenceStartupFailure(sessionId: Long)
}

fun createFinanceSessionProvider(context: Context): FinanceSessionProvider =
    createBuildFinanceSessionProvider(context)

@Suppress("DEPRECATION")
internal fun installedAppVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"

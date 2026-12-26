package it.rfmariano.denaro.data.finance

import android.content.Context
import it.rfmariano.denaro.data.backup.DenaroBackupService
import it.rfmariano.denaro.data.local.DenaroDatabase
import it.rfmariano.denaro.data.local.EncryptedDatabaseFactory
import it.rfmariano.denaro.data.security.DatabaseKeyUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.YearMonth

internal fun createBuildFinanceSessionProvider(context: Context): FinanceSessionProvider =
    ReleaseFinanceSessionProvider(context)

private class ReleaseFinanceSessionProvider(
    private val context: Context,
) : FinanceSessionProvider {
    private val mutex = Mutex()
    private val recurrenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _session = MutableStateFlow<FinanceSession?>(null)
    private val _initializationError = MutableStateFlow<DatabaseInitializationError?>(null)
    private var nextSessionId = 0L
    private var productionDatabase: DenaroDatabase? = null

    override val session: StateFlow<FinanceSession?> = _session.asStateFlow()
    override val initializationError: StateFlow<DatabaseInitializationError?> =
        _initializationError.asStateFlow()

    override suspend fun initialize(localeTag: String) {
        mutex.withLock {
            initializeLocked()
        }
    }

    override suspend fun retryInitialization(localeTag: String) {
        mutex.withLock {
            if (_session.value != null) return
            _initializationError.value = null
            initializeLocked()
        }
    }

    override suspend fun resetDatabase(localeTag: String) {
        mutex.withLock {
            _session.value = null
            _initializationError.value = null
            try {
                withContext(Dispatchers.IO) {
                    runCatching { productionDatabase?.close() }
                    productionDatabase = null
                    EncryptedDatabaseFactory(context).deleteDatabaseAndKey()
                }
                val next = productionSession()
                _initializationError.value = null
                _session.value = next
                processStartupRecurrences(next)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _initializationError.value = DatabaseInitializationError(
                    message = error.message.orEmpty(),
                    keyUnavailable = error is DatabaseKeyUnavailableException,
                )
            }
        }
    }

    override suspend fun setDemoMode(enabled: Boolean, localeTag: String) = Unit

    override fun clearRecurrenceStartupFailure(sessionId: Long) {
        _session.update { current ->
            if (current?.id == sessionId && current.recurrenceStartupFailed) {
                current.copy(recurrenceStartupFailed = false)
            } else {
                current
            }
        }
    }

    private suspend fun initializeLocked() {
        if (_session.value != null) return
        try {
            val next = productionSession()
            _initializationError.value = null
            _session.value = next
            processStartupRecurrences(next)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            _initializationError.value = DatabaseInitializationError(
                message = error.message.orEmpty(),
                keyUnavailable = error is DatabaseKeyUnavailableException,
            )
        }
    }

    private suspend fun productionSession(): FinanceSession = withContext(Dispatchers.IO) {
        val database = productionDatabase ?: EncryptedDatabaseFactory(context).open().also {
            productionDatabase = it
        }
        val repository = FinanceRepository(database)
        FinanceSession(
            id = ++nextSessionId,
            repository = repository,
            isDemo = false,
            initialDashboardMonth = YearMonth.now().toString(),
            backupService = DenaroBackupService(
                database,
                installedAppVersion(context),
                context.cacheDir,
            ),
        )
    }

    private fun processStartupRecurrences(initialSession: FinanceSession) {
        recurrenceScope.launch {
            try {
                initialSession.repository.processDueRecurrences()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                _session.update { current ->
                    if (current?.id == initialSession.id) {
                        current.copy(recurrenceStartupFailed = true)
                    } else {
                        current
                    }
                }
            }
        }
    }
}

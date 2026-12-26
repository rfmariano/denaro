package it.rfmariano.denaro.data.local

import android.database.sqlite.SQLiteException

/**
 * Deletes every finance record in FK-safe order, leaving the schema and the legacy import
 * history untouched.
 *
 * Backup restore, data erasure, and the debug demo seeder clear finance tables through this
 * function so table lists never drift apart.
 */
suspend fun DenaroDatabase.clearFinanceRecords() {
    val dao = backupDao()
    dao.deleteDebtRepayments()
    dao.deleteDebts()
    dao.deleteTransactions()
    dao.deleteTransfers()
    dao.deleteBalanceAdjustments()
    dao.deleteRecurringRules()
    dao.deleteBudgets()
    dao.deleteCategories()
    dao.deleteCounterparties()
    dao.deleteAccounts()
}

/**
 * Removes legacy import audit metadata inside an active erase transaction.
 */
internal fun DenaroDatabase.clearLegacyImports() {
    openHelper.writableDatabase.execSQL("DELETE FROM legacy_imports")
}

/**
 * Best-effort compaction and WAL truncation outside any transaction so erased records do not
 * linger in unallocated pages or WAL frames. Transient SQLite busy locks from live observers
 * must not fail an already-committed erase or skip WAL truncation.
 */
internal fun DenaroDatabase.compactAndTruncateWal() {
    val db = openHelper.writableDatabase
    try {
        db.execSQL("VACUUM")
    } catch (_: SQLiteException) {
        // Live readers may temporarily block VACUUM; PRAGMA secure_delete already zeroed rows.
    }
    try {
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
            cursor.moveToFirst()
        }
    } catch (_: SQLiteException) {
        // Best-effort WAL truncation.
    }
}

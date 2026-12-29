package it.rfmariano.denaro.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import it.rfmariano.denaro.data.security.DatabaseKeyManager
import it.rfmariano.denaro.data.security.SqlCipherLoader
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

class EncryptedDatabaseFactory(
    private val context: Context,
    private val keyManager: DatabaseKeyManager = DatabaseKeyManager(context),
    private val databaseName: String = DATABASE_NAME,
) {
    fun open(): DenaroDatabase {
        SqlCipherLoader.load()
        val databaseExists = context.getDatabasePath(databaseName).exists()
        val passphrase = keyManager.getOrCreatePassphrase(databaseExists = databaseExists)
        val database = try {
            val factory = SupportOpenHelperFactory(passphrase)
            Room.databaseBuilder(
                context.applicationContext,
                DenaroDatabase::class.java,
                databaseName,
            )
                .openHelperFactory(factory)
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            db.query("PRAGMA secure_delete = ON").use { it.moveToFirst() }
                        }
                    },
                )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                )
                .build()
        } catch (error: Throwable) {
            passphrase.fill(0)
            throw error
        }
        try {
            database.openHelper.writableDatabase
            return database
        } catch (error: Throwable) {
            runCatching { database.close() }
            passphrase.fill(0)
            throw error
        }
    }

    fun deleteDatabaseAndKey() {
        context.deleteDatabase(databaseName)
        keyManager.deleteKeyMaterial()
    }

    companion object {
        const val DATABASE_NAME = "denaro_native.db"
    }
}

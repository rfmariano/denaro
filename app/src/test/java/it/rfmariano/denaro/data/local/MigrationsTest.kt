package it.rfmariano.denaro.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class MigrationsTest {
    @Test
    fun migration7To8DropsAccountBalancesViewBeforeDroppingAndRenamingDebts() {
        val statements = mutableListOf<String>()
        val recordingDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty() && args[0] is String) {
                statements += (args[0] as String).trim()
                return@newProxyInstance null
            }
            throw UnsupportedOperationException("Unexpected call: ${method.name}")
        } as SupportSQLiteDatabase

        MIGRATION_7_8.migrate(recordingDb)

        val dropViewIndex = statements.indexOfFirst {
            it.startsWith("DROP VIEW", ignoreCase = true) && it.contains("account_balances")
        }
        val dropDebtsIndex = statements.indexOfFirst {
            it.startsWith("DROP TABLE", ignoreCase = true) && it.contains("debts")
        }
        val renameDebtsIndex = statements.indexOfFirst {
            it.startsWith("ALTER TABLE", ignoreCase = true) && it.contains("RENAME TO `debts`")
        }
        val createViewIndex = statements.indexOfFirst {
            it.startsWith("CREATE VIEW", ignoreCase = true) && it.contains("account_balances")
        }

        assertTrue("Expected DROP VIEW account_balances", dropViewIndex >= 0)
        assertTrue("Expected DROP TABLE debts", dropDebtsIndex >= 0)
        assertTrue("Expected ALTER TABLE debts_new RENAME TO debts", renameDebtsIndex >= 0)
        assertTrue("Expected CREATE VIEW account_balances", createViewIndex >= 0)
        assertTrue(
            "DROP VIEW account_balances must run before DROP TABLE debts",
            dropViewIndex < dropDebtsIndex,
        )
        assertTrue(
            "DROP TABLE debts must run before ALTER TABLE debts_new RENAME TO debts",
            dropDebtsIndex < renameDebtsIndex,
        )
        assertTrue(
            "CREATE VIEW account_balances must run after ALTER TABLE debts_new RENAME TO debts",
            renameDebtsIndex < createViewIndex,
        )
    }
}

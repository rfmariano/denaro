package it.rfmariano.denaro.data.backup

import android.util.Base64
import androidx.room.withTransaction
import it.rfmariano.denaro.data.finance.CurrencyCatalog
import it.rfmariano.denaro.data.finance.Money
import it.rfmariano.denaro.data.finance.RecurrenceCalculator
import it.rfmariano.denaro.data.finance.RecurrenceProcessor
import it.rfmariano.denaro.data.local.AccountEntity
import it.rfmariano.denaro.data.local.BalanceAdjustmentEntity
import it.rfmariano.denaro.data.local.BudgetEntity
import it.rfmariano.denaro.data.local.CategoryEntity
import it.rfmariano.denaro.data.local.CounterpartyEntity
import it.rfmariano.denaro.data.local.DebtDirection
import it.rfmariano.denaro.data.local.DebtEntity
import it.rfmariano.denaro.data.local.DebtRepaymentEntity
import it.rfmariano.denaro.data.local.DenaroDatabase
import it.rfmariano.denaro.data.local.RecurrenceFrequency
import it.rfmariano.denaro.data.local.RecurringRuleEntity
import it.rfmariano.denaro.data.local.TransactionEntity
import it.rfmariano.denaro.data.local.TransactionType
import it.rfmariano.denaro.data.local.TransferEntity
import it.rfmariano.denaro.data.local.clearFinanceRecords
import it.rfmariano.denaro.data.local.clearLegacyImports
import it.rfmariano.denaro.data.local.compactAndTruncateWal
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class BackupProtection { PASSWORD, NONE }

data class BackupRecordCounts(
    val accounts: Int,
    val categories: Int,
    val recurringRules: Int,
    val transactions: Int,
    val balanceAdjustments: Int,
    val transfers: Int,
    val counterparties: Int,
    val debts: Int,
    val debtRepayments: Int,
    val budgets: Int = 0,
) {
    val total: Int
        get() = accounts + categories + recurringRules + transactions + balanceAdjustments +
                transfers + counterparties + debts + debtRepayments + budgets
}

data class BackupPreview(
    val createdAt: Long,
    val appVersion: String,
    val protection: BackupProtection,
    val counts: BackupRecordCounts,
)

data class BackupInspection(
    val preview: BackupPreview,
    val currentCounts: BackupRecordCounts,
    val hasFinanceChanges: Boolean,
    val contentDigest: String,
)

sealed class BackupException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    class PasswordRequired : BackupException("This backup requires a password")
    class EmptyPassword : BackupException("The backup password cannot be empty")
    class AuthenticationFailed(cause: Throwable? = null) :
        BackupException("The password is incorrect or the backup is damaged", cause)

    class InvalidBackup(message: String, cause: Throwable? = null) : BackupException(message, cause)
    class UnsupportedVersion(val version: Int) :
        BackupException("Backup version $version is newer than this app supports")
}

class DenaroBackupService(
    private val database: DenaroDatabase,
    private val appVersion: String,
    private val cacheDirectory: File = File(requireNotNull(System.getProperty("java.io.tmpdir"))),
    private val now: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    init {
        BackupTemporaryFiles.deleteStale(cacheDirectory)
    }

    suspend fun create(
        output: OutputStream,
        password: CharArray?,
    ): BackupPreview {
        if (password != null && password.isEmpty()) {
            throw BackupException.EmptyPassword()
        }
        val payload = database.withTransaction { snapshot() }
        if (payload.counts().total > MAX_RECORDS) invalid("Backup contains too many records")
        val protection = if (password == null) BackupProtection.NONE else BackupProtection.PASSWORD
        writeEnvelope(output, payload, protection, password)
        return payload.preview(protection)
    }

    suspend fun inspect(input: InputStream, password: CharArray?): BackupInspection {
        val decoded = readEnvelope(input, password)
        val upgraded = validateAndUpgradeBackupPayload(decoded.payload, now())
        val current = database.withTransaction { snapshot() }
        return BackupInspection(
            preview = upgraded.preview(decoded.protection),
            currentCounts = current.counts(),
            hasFinanceChanges = !upgraded.sameFinanceDataAs(current),
            contentDigest = decoded.contentDigest.base64(),
        )
    }

    suspend fun restore(
        input: InputStream,
        password: CharArray?,
        expectedContentDigest: String,
        postRestoreInTransaction: suspend () -> Unit,
    ) {
        val decoded = readEnvelope(input, password)
        val expectedDigest = expectedContentDigest.decodeBase64()
        if (!MessageDigest.isEqual(expectedDigest, decoded.contentDigest)) {
            throw BackupException.InvalidBackup("The backup changed after it was inspected")
        }
        val payload = validateAndUpgradeBackupPayload(decoded.payload, now())
        database.withTransaction {
            database.clearFinanceRecords()
            val dao = database.backupDao()

            payload.accounts.map { it.toEntity(payload.schemaVersion) }.also {
                if (it.isNotEmpty()) database.accountDao().insertAll(it)
            }
            topologicallySortedCategories(payload.categories).map(BackupCategory::toEntity).also {
                if (it.isNotEmpty()) database.categoryDao().insertAll(it)
            }
            payload.counterparties.map(BackupCounterparty::toEntity).also {
                if (it.isNotEmpty()) dao.insertCounterparties(it)
            }
            payload.recurringRules.map(BackupRecurringRule::toEntity).also {
                if (it.isNotEmpty()) database.recurringRuleDao().insertAll(it)
            }
            payload.transactions.map(BackupTransaction::toEntity).also {
                if (it.isNotEmpty()) database.transactionDao().insertAll(it)
            }
            payload.balanceAdjustments.map(BackupBalanceAdjustment::toEntity).also {
                if (it.isNotEmpty()) dao.insertBalanceAdjustments(it)
            }
            payload.transfers.map(BackupTransfer::toEntity).also {
                if (it.isNotEmpty()) database.transferDao().insertAll(it)
            }
            payload.debts.map(BackupDebt::toEntity).also {
                if (it.isNotEmpty()) dao.insertDebts(it)
            }
            payload.debtRepayments.map(BackupDebtRepayment::toEntity).also {
                if (it.isNotEmpty()) dao.insertDebtRepayments(it)
            }
            payload.budgets.map(BackupBudget::toEntity).also {
                if (it.isNotEmpty()) dao.insertBudgets(it)
            }
            postRestoreInTransaction()
        }
    }

    suspend fun eraseFinanceData() {
        database.withTransaction {
            database.clearFinanceRecords()
            database.clearLegacyImports()
        }
        database.compactAndTruncateWal()
    }

    private suspend fun snapshot(): BackupPayload {
        val dao = database.backupDao()
        return BackupPayload(
            schemaVersion = PAYLOAD_VERSION,
            createdAt = now(),
            appVersion = appVersion,
            accounts = dao.accounts().map(BackupAccount::from),
            categories = dao.categories().map(BackupCategory::from),
            recurringRules = dao.recurringRules().map(BackupRecurringRule::from),
            transactions = dao.transactions().map(BackupTransaction::from),
            balanceAdjustments = dao.balanceAdjustments().map(BackupBalanceAdjustment::from),
            transfers = dao.transfers().map(BackupTransfer::from),
            counterparties = dao.counterparties().map(BackupCounterparty::from),
            debts = dao.debts().map(BackupDebt::from),
            debtRepayments = dao.debtRepayments().map(BackupDebtRepayment::from),
            budgets = dao.budgets().map(BackupBudget::from),
        )
    }

    private fun writeEnvelope(
        output: OutputStream,
        payload: BackupPayload,
        protection: BackupProtection,
        password: CharArray?,
    ) {
        val serialized = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        if (serialized.size > MAX_UNCOMPRESSED_BYTES) invalid("Backup is too large")
        val compressed = gzip(serialized)
        val salt = if (protection == BackupProtection.PASSWORD) randomBytes(SALT_BYTES) else null
        val iv = if (protection == BackupProtection.PASSWORD) randomBytes(IV_BYTES) else null
        val header = BackupHeader(
            protection = protection.name,
            iterations = if (protection == BackupProtection.PASSWORD) PBKDF2_ITERATIONS else null,
            salt = salt?.base64(),
            iv = iv?.base64(),
            checksum = if (protection == BackupProtection.NONE) sha256(compressed).base64() else null,
        )
        val headerBytes = json.encodeToString(header).toByteArray(Charsets.UTF_8)
        val storedPayload = if (protection == BackupProtection.PASSWORD) {
            encrypt(
                compressed,
                requireNotNull(password),
                requireNotNull(salt),
                requireNotNull(iv),
                headerBytes
            )
        } else {
            compressed
        }
        if (storedPayload.size > MAX_STORED_PAYLOAD_BYTES) invalid("Backup is too large")
        DataOutputStream(output.buffered()).use { data ->
            data.write(MAGIC)
            data.writeInt(headerBytes.size)
            data.write(headerBytes)
            data.write(storedPayload)
        }
    }

    private fun readEnvelope(input: InputStream, password: CharArray?): DecodedBackup {
        try {
            val contentDigest = MessageDigest.getInstance("SHA-256")
            DataInputStream(DigestInputStream(input.buffered(), contentDigest)).use { data ->
                val magic = ByteArray(MAGIC.size)
                data.readFully(magic)
                if (!magic.contentEquals(MAGIC)) throw BackupException.InvalidBackup("Not a Denaro backup")
                val headerLength = data.readInt()
                if (headerLength !in 1..MAX_HEADER_BYTES) {
                    throw BackupException.InvalidBackup("Invalid backup header")
                }
                val headerBytes = ByteArray(headerLength).also(data::readFully)
                val header = runCatching {
                    json.decodeFromString<BackupHeader>(headerBytes.toString(Charsets.UTF_8))
                }.getOrElse { throw BackupException.InvalidBackup("Invalid backup header", it) }
                val protection = validateBackupHeader(header)
                if (protection == BackupProtection.PASSWORD && password == null) {
                    throw BackupException.PasswordRequired()
                }
                val stored = LimitedInputStream(data, MAX_STORED_PAYLOAD_BYTES)
                val compressedBytes = when (protection) {
                    BackupProtection.NONE -> readAndVerifyPlain(stored, header)
                    BackupProtection.PASSWORD -> decryptInMemory(
                        stored,
                        requireNotNull(password),
                        header,
                        headerBytes,
                    )
                }
                val payload = try {
                    runCatching {
                        ByteArrayInputStream(compressedBytes).use {
                            decodePayload(it, MAX_UNCOMPRESSED_BYTES, json)
                        }
                    }.getOrElse { error ->
                        if (error is BackupException) throw error
                        throw BackupException.InvalidBackup("Invalid backup data", error)
                    }
                } finally {
                    compressedBytes.fill(0)
                }
                if (payload.schemaVersion > PAYLOAD_VERSION) {
                    throw BackupException.UnsupportedVersion(payload.schemaVersion)
                }
                return DecodedBackup(protection, payload, contentDigest.digest())
            }
        } catch (error: BackupException) {
            throw error
        } catch (error: Exception) {
            throw BackupException.InvalidBackup("Could not read the backup", error)
        }
    }

    private fun readAndVerifyPlain(
        input: InputStream,
        header: BackupHeader,
    ): ByteArray {
        val expected = header.checksum?.decodeBase64()
            ?: throw BackupException.InvalidBackup("Missing backup checksum")
        val digest = MessageDigest.getInstance("SHA-256")
        val output = ByteArrayOutputStream()
        copyInChunks(input) { bytes, count ->
            digest.update(bytes, 0, count)
            output.write(bytes, 0, count)
        }
        if (!MessageDigest.isEqual(expected, digest.digest())) {
            throw BackupException.InvalidBackup("The backup is damaged")
        }
        return output.toByteArray()
    }

    private fun decryptInMemory(
        input: InputStream,
        password: CharArray,
        header: BackupHeader,
        headerBytes: ByteArray,
    ): ByteArray {
        val salt = header.salt?.decodeBase64()
            ?: throw BackupException.InvalidBackup("Missing encryption salt")
        val iv = header.iv?.decodeBase64()
            ?: throw BackupException.InvalidBackup("Missing encryption nonce")
        if (header.iterations != PBKDF2_ITERATIONS || salt.size != SALT_BYTES || iv.size != IV_BYTES) {
            throw BackupException.InvalidBackup("Unsupported encryption parameters")
        }
        val output = ZeroableByteArrayOutputStream()
        try {
            val cipher = Cipher.getInstance(AES_GCM).apply {
                init(
                    Cipher.DECRYPT_MODE,
                    deriveKey(password, salt),
                    GCMParameterSpec(GCM_TAG_BITS, iv),
                )
                updateAAD(headerBytes)
            }
            copyInChunks(input) { bytes, count ->
                val chunk = cipher.update(bytes, 0, count)
                if (chunk != null) {
                    try {
                        output.write(chunk)
                    } finally {
                        chunk.fill(0)
                    }
                }
            }
            val finalBlock = cipher.doFinal()
            try {
                output.write(finalBlock)
            } finally {
                finalBlock.fill(0)
            }
            return output.toByteArray()
        } catch (error: AEADBadTagException) {
            throw BackupException.AuthenticationFailed(error)
        } finally {
            output.zero()
        }
    }

    private fun encrypt(
        data: ByteArray,
        password: CharArray,
        salt: ByteArray,
        iv: ByteArray,
        aad: ByteArray
    ): ByteArray {
        val key = deriveKey(password, salt)
        return Cipher.getInstance(AES_GCM).run {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            updateAAD(aad)
            doFinal(data)
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, AES_KEY_BITS)
        var encoded: ByteArray? = null
        return try {
            encoded = SecretKeyFactory.getInstance(PBKDF2).generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
            encoded?.fill(0)
        }
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    private fun BackupPayload.preview(protection: BackupProtection) =
        BackupPreview(createdAt, appVersion, protection, counts())

    private fun BackupPayload.sameFinanceDataAs(other: BackupPayload): Boolean =
        normalizedAccounts() == other.normalizedAccounts() &&
                categories.associateBy { it.id } == other.categories.associateBy { it.id } &&
                recurringRules.associateBy { it.id } == other.recurringRules.associateBy { it.id } &&
                transactions.associateBy { it.id } == other.transactions.associateBy { it.id } &&
                balanceAdjustments.associateBy { it.id } == other.balanceAdjustments.associateBy { it.id } &&
                transfers.associateBy { it.id } == other.transfers.associateBy { it.id } &&
                counterparties.associateBy { it.id } == other.counterparties.associateBy { it.id } &&
                debts.associateBy { it.id } == other.debts.associateBy { it.id } &&
                debtRepayments.associateBy { it.id } == other.debtRepayments.associateBy { it.id } &&
                budgets.associateBy { it.id } == other.budgets.associateBy { it.id }

    private fun BackupPayload.normalizedAccounts(): Map<String, BackupAccount> =
        accounts.associate { account ->
            account.id to account.copy(
                fractionDigits = account.resolvedFractionDigits(schemaVersion),
            )
        }

    private companion object {
        val MAGIC = "DENARO_BACKUP\n".toByteArray(Charsets.US_ASCII)
        const val PBKDF2_ITERATIONS = 600_000
        const val SALT_BYTES = 16
        const val IV_BYTES = 12
        const val AES_KEY_BITS = 256
        const val GCM_TAG_BITS = 128
        const val PBKDF2 = "PBKDF2WithHmacSHA256"
        const val AES_GCM = "AES/GCM/NoPadding"
        const val MAX_HEADER_BYTES = 16 * 1024
        const val MAX_STORED_PAYLOAD_BYTES = 16 * 1024 * 1024
        const val MAX_UNCOMPRESSED_BYTES = 16 * 1024 * 1024
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    }
}

private const val ENVELOPE_VERSION = 1
private const val LEGACY_PAYLOAD_VERSION = 1
internal const val PAYLOAD_VERSION = 4
internal const val MAX_RECORDS = 50_000

private class ZeroableByteArrayOutputStream : ByteArrayOutputStream() {
    fun zero() {
        buf.fill(0)
        reset()
    }
}

private class AccountBalanceAccumulator {
    var txIncome: Long = 0L
    var txExpense: Long = 0L
    var adjPositive: Long = 0L
    var adjNegative: Long = 0L
    var transferOut: Long = 0L
    var transferIn: Long = 0L
    var debtBorrowed: Long = 0L
    var debtLent: Long = 0L
    var repaymentLent: Long = 0L
    var repaymentBorrowed: Long = 0L
}

internal fun validateBackupHeader(header: BackupHeader): BackupProtection {
    if (header.envelopeVersion <= 0) {
        invalid("Unsupported backup envelope version")
    }
    if (header.envelopeVersion > ENVELOPE_VERSION) {
        throw BackupException.UnsupportedVersion(header.envelopeVersion)
    }
    return runCatching { BackupProtection.valueOf(header.protection) }
        .getOrElse { invalid("Unsupported backup protection") }
}

internal fun validateAndUpgradeBackupPayload(
    payload: BackupPayload,
    nowMillis: Long = System.currentTimeMillis(),
): BackupPayload {
    validateRawStructure(payload)
    val upgraded = try {
        payload.upgradedToCurrentVersion()
    } catch (error: ArithmeticException) {
        throw BackupException.InvalidBackup(
            "Backup contains an amount that overflows during currency conversion",
            error,
        )
    }
    validateUpgraded(upgraded, nowMillis)
    return upgraded
}

private fun validateRawStructure(payload: BackupPayload) {
    if (payload.schemaVersion > PAYLOAD_VERSION) {
        throw BackupException.UnsupportedVersion(payload.schemaVersion)
    }
    if (payload.schemaVersion < LEGACY_PAYLOAD_VERSION) {
        invalid("Unsupported backup data version")
    }

    val counts = payload.counts()
    if (counts.total > MAX_RECORDS) invalid("Backup contains too many records")
    if (payload.createdAt < 0L || payload.appVersion.isBlank()) invalid("Invalid backup metadata")
    val accountIds = uniqueIds("account", payload.accounts.map { it.id })
    val categoryIds = uniqueIds("category", payload.categories.map { it.id })
    val ruleIds = uniqueIds("recurring rule", payload.recurringRules.map { it.id })
    uniqueIds("transaction", payload.transactions.map { it.id })
    uniqueIds("adjustment", payload.balanceAdjustments.map { it.id })
    uniqueIds("transfer", payload.transfers.map { it.id })
    val counterpartyIds = uniqueIds("counterparty", payload.counterparties.map { it.id })
    val debtIds = uniqueIds("debt", payload.debts.map { it.id })
    uniqueIds("repayment", payload.debtRepayments.map { it.id })
    uniqueIds("budget", payload.budgets.map { it.id })

    payload.accounts.forEach {
        val fractionDigits = it.resolvedFractionDigits(payload.schemaVersion)
        if (it.name.isBlank() || !CurrencyCatalog.isValid(it.currency) ||
            !Money.isValidFractionDigits(fractionDigits)
        ) {
            invalid("Invalid account")
        }
        if (it.openingBalanceMinor == Long.MIN_VALUE) {
            invalid("Invalid account opening balance")
        }
        if (it.savingsTargetMinor != null && it.savingsTargetMinor <= 0L) {
            invalid("Invalid savings target")
        }
    }
    payload.accounts.groupBy(BackupAccount::currency).forEach { (_, accounts) ->
        if (accounts.map { it.resolvedFractionDigits(payload.schemaVersion) }
                .distinct().size > 1
        ) {
            invalid("Accounts using one currency must use the same fraction digits")
        }
    }
    val accountsById = payload.accounts.associateBy { it.id }
    val categoriesById = payload.categories.associateBy { it.id }
    payload.categories.forEach {
        parseTransactionType(it.type)
        if (it.name.isBlank() || it.parentId != null && it.parentId !in categoryIds) invalid("Invalid category")
        if (it.parentId != null && categoriesById[it.parentId]?.type != it.type) invalid("Invalid category hierarchy")
        if (it.parentId != null && categoriesById[it.parentId]?.parentId != null) invalid("Invalid category hierarchy")
    }
    payload.recurringRules.forEach {
        val type = parseTransactionType(it.transactionType)
        if (it.accountId !in accountIds || it.categoryId != null && it.categoryId !in categoryIds) {
            invalid("Invalid recurring rule")
        }
        if (it.categoryId != null && categoriesById[it.categoryId]?.type != type.name) {
            invalid("Invalid recurring category")
        }
        if (it.isActive && accountsById.getValue(it.accountId).archivedAt != null) {
            invalid("Active recurring rule cannot belong to an archived account")
        }
        val frequency = parseFrequency(it.frequency)
        val hasValidAnchors = when (frequency) {
            RecurrenceFrequency.DAILY, RecurrenceFrequency.WEEKLY ->
                it.anchorDay == null && it.anchorMonth == null

            RecurrenceFrequency.MONTHLY ->
                it.anchorDay in 1..31 && it.anchorMonth == null

            RecurrenceFrequency.YEARLY ->
                it.anchorDay in 1..31 && it.anchorMonth in 1..12
        }
        if (!hasValidAnchors) invalid("Invalid recurring rule anchors")
        runCatching { ZoneId.of(it.timezoneId) }.getOrElse { invalid("Invalid recurring timezone") }
        if (it.intervalCount !in 1..RecurrenceCalculator.MAX_INTERVAL_COUNT) {
            invalid("Invalid recurring interval")
        }
        if (it.startAt !in RecurrenceCalculator.MIN_OCCURRENCE_EPOCH_MILLIS..RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS) {
            invalid("Invalid recurring start date")
        }
        if (it.nextOccurrenceAt !in RecurrenceCalculator.MIN_OCCURRENCE_EPOCH_MILLIS..RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS) {
            invalid("Invalid recurring next occurrence")
        }
        if (it.amountMinor <= 0L) {
            invalid("Invalid recurring rule")
        }
    }
    val ruleOccurrencePairs = mutableSetOf<Pair<String, String>>()
    payload.transactions.forEach {
        val type = parseTransactionType(it.type)
        if (it.accountId !in accountIds || it.categoryId != null && it.categoryId !in categoryIds) {
            invalid("Invalid transaction")
        }
        if (it.recurringRuleId != null && it.recurringRuleId !in ruleIds) {
            invalid("Invalid recurring transaction")
        }
        if (it.recurringRuleId != null && it.occurrenceKey != null &&
            !ruleOccurrencePairs.add(it.recurringRuleId to it.occurrenceKey)
        ) {
            invalid("Duplicate recurring transaction occurrence")
        }
        if (it.categoryId != null && categoriesById[it.categoryId]?.type != type.name) {
            invalid("Invalid transaction category")
        }
        validDate(it.localDate)
        if (it.amountMinor <= 0L) invalid("Invalid transaction amount")
    }
    payload.balanceAdjustments.forEach {
        if (it.accountId !in accountIds) invalid("Invalid balance adjustment")
        validDate(it.localDate)
        if (it.deltaMinor == 0L || it.deltaMinor == Long.MIN_VALUE) {
            invalid("Invalid balance adjustment amount")
        }
    }
    payload.transfers.forEach {
        if (it.fromAccountId !in accountIds || it.toAccountId !in accountIds || it.fromAccountId == it.toAccountId) {
            invalid("Invalid transfer")
        }
        if (accountsById.getValue(it.fromAccountId).currency !=
            accountsById.getValue(it.toAccountId).currency
        ) {
            invalid("Transfer accounts use different currencies")
        }
        validDate(it.localDate)
        if (it.amountMinor <= 0L) invalid("Invalid transfer amount")
    }
    payload.counterparties.forEach { if (it.name.isBlank()) invalid("Invalid counterparty") }
    payload.debts.forEach {
        parseDebtDirection(it.direction)
        if (it.counterpartyId !in counterpartyIds ||
            (it.accountId != null && it.accountId !in accountIds) ||
            !CurrencyCatalog.isValid(it.currency)
        ) {
            invalid("Invalid debt")
        }
        if (it.accountId != null && accountsById.getValue(it.accountId).currency != it.currency) {
            invalid("Debt currency does not match its account")
        }
        validDate(it.localDate)
        it.dueDate?.let(::validDate)
        if (it.principalMinor <= 0L) invalid("Invalid debt amount")
    }
    val debtsById = payload.debts.associateBy { it.id }
    payload.debtRepayments.forEach {
        if (it.debtId !in debtIds || it.accountId !in accountIds) invalid("Invalid debt repayment")
        val debt = debtsById.getValue(it.debtId)
        val account = accountsById.getValue(it.accountId)
        validDate(it.localDate)
        if (it.amountMinor <= 0L) invalid("Invalid repayment amount")
        if (it.occurredAt < debt.openedAt) invalid("Repayment is before the debt opening")
        if (account.currency != debt.currency) invalid("Repayment currency does not match the debt")
    }

    val budgetPairs = mutableSetOf<Pair<String, String>>()
    payload.budgets.forEach {
        if (it.categoryId !in categoryIds) invalid("Invalid budget")
        val category = categoriesById.getValue(it.categoryId)
        if (category.type != TransactionType.EXPENSE.name || category.parentId != null) {
            invalid("Budget category must be a top-level expense category")
        }
        if (!CurrencyCatalog.isValid(it.currency)) invalid("Invalid budget currency")
        if (it.amountMinor <= 0L) invalid("Invalid budget amount")
        if (!budgetPairs.add(it.categoryId to it.currency)) {
            invalid("Duplicate budget for category and currency")
        }
    }
}

private fun validateUpgraded(payload: BackupPayload, nowMillis: Long) {
    val accountsById = payload.accounts.associateBy { it.id }
    val debtsById = payload.debts.associateBy { it.id }

    payload.accounts.forEach {
        if (it.openingBalanceMinor == Long.MIN_VALUE) invalid("Invalid account opening balance")
        if (it.savingsTargetMinor != null && it.savingsTargetMinor <= 0L) {
            invalid("Invalid savings target")
        }
    }
    payload.recurringRules.forEach {
        if (it.amountMinor <= 0L) invalid("Invalid recurring rule amount")
    }
    payload.transactions.forEach {
        if (it.amountMinor <= 0L) invalid("Invalid transaction amount")
    }
    payload.balanceAdjustments.forEach {
        if (it.deltaMinor == 0L || it.deltaMinor == Long.MIN_VALUE) {
            invalid("Invalid balance adjustment amount")
        }
    }
    payload.transfers.forEach {
        if (it.amountMinor <= 0L) invalid("Invalid transfer amount")
    }
    payload.debts.forEach {
        if (it.principalMinor <= 0L) invalid("Invalid debt amount")
    }
    payload.debtRepayments.forEach {
        if (it.amountMinor <= 0L) invalid("Invalid repayment amount")
    }
    payload.budgets.forEach {
        if (it.amountMinor <= 0L) invalid("Invalid budget amount")
    }

    val repaidByDebt = mutableMapOf<String, Long>()
    payload.debtRepayments.forEach { repayment ->
        repaidByDebt[repayment.debtId] = try {
            Math.addExact(repaidByDebt[repayment.debtId] ?: 0L, repayment.amountMinor)
        } catch (error: ArithmeticException) {
            throw BackupException.InvalidBackup("Invalid repayment total", error)
        }
    }

    val accumulators = payload.accounts.associate { it.id to AccountBalanceAccumulator() }
    val dashboardCurrencyMonthTypeSums = mutableMapOf<Triple<String, String, String>, Long>()
    try {
        payload.transactions.forEach { tx ->
            val acc = accumulators.getValue(tx.accountId)
            if (tx.type == TransactionType.INCOME.name) {
                acc.txIncome = Math.addExact(acc.txIncome, tx.amountMinor)
            } else {
                acc.txExpense = Math.addExact(acc.txExpense, tx.amountMinor)
                Math.negateExact(acc.txExpense)
            }
            val currency = accountsById.getValue(tx.accountId).currency
            val month = tx.localDate.take(7)
            val key = Triple(currency, month, tx.type)
            dashboardCurrencyMonthTypeSums[key] = Math.addExact(
                dashboardCurrencyMonthTypeSums[key] ?: 0L,
                tx.amountMinor,
            )
        }
        payload.balanceAdjustments.forEach { adj ->
            val acc = accumulators.getValue(adj.accountId)
            if (adj.deltaMinor > 0L) {
                acc.adjPositive = Math.addExact(acc.adjPositive, adj.deltaMinor)
            } else {
                acc.adjNegative = Math.addExact(acc.adjNegative, adj.deltaMinor)
            }
        }
        payload.transfers.forEach { transfer ->
            val fromAcc = accumulators.getValue(transfer.fromAccountId)
            fromAcc.transferOut = Math.addExact(fromAcc.transferOut, transfer.amountMinor)
            Math.negateExact(fromAcc.transferOut)
            val toAcc = accumulators.getValue(transfer.toAccountId)
            toAcc.transferIn = Math.addExact(toAcc.transferIn, transfer.amountMinor)
        }
        payload.debts.forEach { debt ->
            val accountId = debt.accountId ?: return@forEach
            val acc = accumulators.getValue(accountId)
            if (debt.direction == DebtDirection.BORROWED.name) {
                acc.debtBorrowed = Math.addExact(acc.debtBorrowed, debt.principalMinor)
            } else {
                acc.debtLent = Math.addExact(acc.debtLent, debt.principalMinor)
                Math.negateExact(acc.debtLent)
            }
        }
        payload.debtRepayments.forEach { repayment ->
            val debt = debtsById.getValue(repayment.debtId)
            val acc = accumulators.getValue(repayment.accountId)
            if (debt.direction == DebtDirection.BORROWED.name) {
                acc.repaymentBorrowed = Math.addExact(acc.repaymentBorrowed, repayment.amountMinor)
                Math.negateExact(acc.repaymentBorrowed)
            } else {
                acc.repaymentLent = Math.addExact(acc.repaymentLent, repayment.amountMinor)
            }
        }

        val existingRuleOccurrences = payload.transactions
            .mapNotNullTo(mutableSetOf()) { tx ->
                if (tx.recurringRuleId != null && tx.occurrenceKey != null) {
                    tx.recurringRuleId to tx.occurrenceKey
                } else {
                    null
                }
            }
        val counts = payload.counts()
        val maxAllowedDueOccurrences = minOf(
            RecurrenceProcessor.MAX_TOTAL_OCCURRENCES_PER_PASS,
            MAX_RECORDS - counts.total,
        )
        val effectiveNow = minOf(nowMillis, RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS)
        var totalDueOccurrences = 0
        payload.recurringRules.forEach { backupRule ->
            if (!backupRule.isActive || backupRule.nextOccurrenceAt > effectiveNow) return@forEach
            val entity = backupRule.toEntity()
            val zoneId = ZoneId.of(entity.timezoneId)
            val currency = accountsById.getValue(entity.accountId).currency
            val acc = accumulators.getValue(entity.accountId)
            var occurrenceAt = entity.nextOccurrenceAt
            while (occurrenceAt <= effectiveNow) {
                totalDueOccurrences++
                if (totalDueOccurrences > maxAllowedDueOccurrences) {
                    invalid("Backup contains too many due recurring transactions")
                }
                val pair = entity.id to occurrenceAt.toString()
                if (existingRuleOccurrences.add(pair)) {
                    if (entity.transactionType == TransactionType.INCOME) {
                        acc.txIncome = Math.addExact(acc.txIncome, entity.amountMinor)
                    } else {
                        acc.txExpense = Math.addExact(acc.txExpense, entity.amountMinor)
                        Math.negateExact(acc.txExpense)
                    }
                    val month = Instant.ofEpochMilli(occurrenceAt)
                        .atZone(zoneId)
                        .toLocalDate()
                        .toString()
                        .take(7)
                    val key = Triple(currency, month, entity.transactionType.name)
                    dashboardCurrencyMonthTypeSums[key] = Math.addExact(
                        dashboardCurrencyMonthTypeSums[key] ?: 0L,
                        entity.amountMinor,
                    )
                }
                val next = try {
                    RecurrenceCalculator.nextOccurrence(entity, occurrenceAt)
                } catch (error: IllegalArgumentException) {
                    throw BackupException.InvalidBackup("Recurring rule overflows valid dates", error)
                }
                if (next <= occurrenceAt) {
                    invalid("Recurring rule does not advance")
                }
                if (next > RecurrenceCalculator.MAX_OCCURRENCE_EPOCH_MILLIS) break
                occurrenceAt = next
            }
        }

        payload.accounts.forEach { account ->
            val acc = accumulators.getValue(account.id)
            val txSigned = Math.subtractExact(acc.txIncome, acc.txExpense)
            val adjSigned = Math.addExact(acc.adjPositive, acc.adjNegative)
            val transferOutSigned = Math.negateExact(acc.transferOut)
            val transferInSigned = acc.transferIn
            val debtSigned = Math.subtractExact(acc.debtBorrowed, acc.debtLent)
            val repaymentSigned = Math.subtractExact(acc.repaymentLent, acc.repaymentBorrowed)

            // Verify sequential additions performed by ACCOUNT_WITH_BALANCE_QUERY.
            var running = account.openingBalanceMinor
            running = Math.addExact(running, txSigned)
            running = Math.addExact(running, adjSigned)
            running = Math.addExact(running, transferOutSigned)
            running = Math.addExact(running, transferInSigned)
            running = Math.addExact(running, debtSigned)
            Math.addExact(running, repaymentSigned)

            // Verify UNION ALL partial/total movement sums performed by account_balances view.
            var totalPositive = acc.txIncome
            totalPositive = Math.addExact(totalPositive, acc.adjPositive)
            totalPositive = Math.addExact(totalPositive, acc.transferIn)
            totalPositive = Math.addExact(totalPositive, acc.debtBorrowed)
            totalPositive = Math.addExact(totalPositive, acc.repaymentLent)

            var totalNegative = Math.negateExact(acc.txExpense)
            totalNegative = Math.addExact(totalNegative, acc.adjNegative)
            totalNegative = Math.addExact(totalNegative, transferOutSigned)
            totalNegative = Math.addExact(totalNegative, Math.negateExact(acc.debtLent))
            totalNegative = Math.addExact(totalNegative, Math.negateExact(acc.repaymentBorrowed))

            val combinedMovements = Math.addExact(totalPositive, totalNegative)
            Math.addExact(account.openingBalanceMinor, combinedMovements)
        }
    } catch (error: ArithmeticException) {
        throw BackupException.InvalidBackup("Account balance overflow", error)
    }
}

private fun BackupPayload.counts() = BackupRecordCounts(
    accounts.size, categories.size, recurringRules.size, transactions.size,
    balanceAdjustments.size, transfers.size, counterparties.size, debts.size,
    debtRepayments.size, budgets.size,
)

private fun BackupPayload.upgradedToCurrentVersion(): BackupPayload {
    // Only legacy v1 payloads carry fixed-scale-2 amounts. v2 and later already store
    // amounts in each currency's natural scale, so rescaling them would corrupt data.
    if (schemaVersion != LEGACY_PAYLOAD_VERSION) return this
    val accountsByCurrency =
        accounts.associate { it.currency to Money.fractionDigitsForCurrency(it.currency) }
    val accountCurrencyById = accounts.associate { it.id to it.currency }
    val debtCurrencyById = debts.associate { it.id to it.currency }
    fun scaled(currency: String, value: Long): Long {
        val target = accountsByCurrency[currency] ?: Money.fractionDigitsForCurrency(currency)
        return Money.convertMinorUnits(value, 2, target)
    }
    return copy(
        schemaVersion = PAYLOAD_VERSION,
        accounts = accounts.map { account ->
            val target = accountsByCurrency[account.currency] ?: 2
            account.copy(
                fractionDigits = target,
                openingBalanceMinor = scaled(account.currency, account.openingBalanceMinor),
                savingsTargetMinor = account.savingsTargetMinor?.let { scaled(account.currency, it) },
            )
        },
        transactions = transactions.map { transaction ->
            val currency = accountCurrencyById[transaction.accountId] ?: return@map transaction
            transaction.copy(amountMinor = scaled(currency, transaction.amountMinor))
        },
        transfers = transfers.map { transfer ->
            val currency = accountCurrencyById[transfer.fromAccountId] ?: return@map transfer
            transfer.copy(amountMinor = scaled(currency, transfer.amountMinor))
        },
        balanceAdjustments = balanceAdjustments.map { adjustment ->
            val currency = accountCurrencyById[adjustment.accountId] ?: return@map adjustment
            adjustment.copy(
                deltaMinor = scaled(currency, adjustment.deltaMinor),
                balanceBeforeMinor = scaled(currency, adjustment.balanceBeforeMinor),
                balanceAfterMinor = scaled(currency, adjustment.balanceAfterMinor),
            )
        },
        recurringRules = recurringRules.map { rule ->
            val currency = accountCurrencyById[rule.accountId] ?: return@map rule
            rule.copy(amountMinor = scaled(currency, rule.amountMinor))
        },
        debts = debts.map { debt ->
            debt.copy(principalMinor = scaled(debt.currency, debt.principalMinor))
        },
        debtRepayments = debtRepayments.map { repayment ->
            val currency = debtCurrencyById[repayment.debtId] ?: return@map repayment
            repayment.copy(amountMinor = scaled(currency, repayment.amountMinor))
        },
        budgets = budgets.map { budget ->
            budget.copy(amountMinor = scaled(budget.currency, budget.amountMinor))
        },
    )
}

private data class DecodedBackup(
    val protection: BackupProtection,
    val payload: BackupPayload,
    val contentDigest: ByteArray,
)

@Serializable
internal data class BackupHeader(
    val envelopeVersion: Int = 1,
    val protection: String,
    val iterations: Int? = null,
    val salt: String? = null,
    val iv: String? = null,
    val checksum: String? = null,
)

@Serializable
internal data class BackupPayload(
    val schemaVersion: Int = 1,
    val createdAt: Long,
    val appVersion: String,
    val accounts: List<BackupAccount> = emptyList(),
    val categories: List<BackupCategory> = emptyList(),
    val recurringRules: List<BackupRecurringRule> = emptyList(),
    val transactions: List<BackupTransaction> = emptyList(),
    val balanceAdjustments: List<BackupBalanceAdjustment> = emptyList(),
    val transfers: List<BackupTransfer> = emptyList(),
    val counterparties: List<BackupCounterparty> = emptyList(),
    val debts: List<BackupDebt> = emptyList(),
    val debtRepayments: List<BackupDebtRepayment> = emptyList(),
    val budgets: List<BackupBudget> = emptyList(),
)

@Serializable
internal data class BackupAccount(
    val id: String,
    val name: String,
    val description: String?,
    val openingBalanceMinor: Long,
    val currency: String,
    val archivedAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val fractionDigits: Int? = null,
    val isSavings: Boolean = false,
    val savingsTargetMinor: Long? = null,
) {
    fun resolvedFractionDigits(schemaVersion: Int): Int =
        if (schemaVersion == 1) 2 else fractionDigits ?: invalid("Missing account fraction digits")

    fun toEntity(schemaVersion: Int) = AccountEntity(
        id = id,
        name = name,
        description = description,
        openingBalanceMinor = openingBalanceMinor,
        currency = currency,
        archivedAt = archivedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        fractionDigits = resolvedFractionDigits(schemaVersion),
        isSavings = isSavings,
        savingsTargetMinor = savingsTargetMinor,
    )

    companion object {
        fun from(v: AccountEntity) = BackupAccount(
            id = v.id,
            name = v.name,
            description = v.description,
            openingBalanceMinor = v.openingBalanceMinor,
            currency = v.currency,
            archivedAt = v.archivedAt,
            createdAt = v.createdAt,
            updatedAt = v.updatedAt,
            fractionDigits = v.fractionDigits,
            isSavings = v.isSavings,
            savingsTargetMinor = v.savingsTargetMinor,
        )
    }
}

@Serializable
internal data class BackupCategory(
    val id: String,
    val type: String,
    val parentId: String?,
    val name: String,
    val iconName: String,
    val colorIndex: Int,
    val archivedAt: Long?,
    val archivedByParentId: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = CategoryEntity(
        id,
        parseTransactionType(type),
        parentId,
        name,
        iconName,
        colorIndex,
        archivedAt,
        archivedByParentId,
        createdAt,
        updatedAt
    )

    companion object {
        fun from(v: CategoryEntity) = BackupCategory(
            v.id,
            v.type.name,
            v.parentId,
            v.name,
            v.iconName,
            v.colorIndex,
            v.archivedAt,
            v.archivedByParentId,
            v.createdAt,
            v.updatedAt
        )
    }
}

@Serializable
internal data class BackupRecurringRule(
    val id: String,
    val accountId: String,
    val categoryId: String?,
    val amountMinor: Long,
    val transactionType: String,
    val description: String?,
    val frequency: String,
    val intervalCount: Int,
    val timezoneId: String,
    val anchorDay: Int?,
    val anchorMonth: Int?,
    val startAt: Long,
    val lastGeneratedAt: Long?,
    val nextOccurrenceAt: Long,
    val isActive: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = RecurringRuleEntity(
        id,
        accountId,
        categoryId,
        amountMinor,
        parseTransactionType(transactionType),
        description,
        parseFrequency(frequency),
        intervalCount,
        timezoneId,
        anchorDay,
        anchorMonth,
        startAt,
        lastGeneratedAt,
        nextOccurrenceAt,
        isActive,
        createdAt,
        updatedAt
    )

    companion object {
        fun from(v: RecurringRuleEntity) = BackupRecurringRule(
            v.id,
            v.accountId,
            v.categoryId,
            v.amountMinor,
            v.transactionType.name,
            v.description,
            v.frequency.name,
            v.intervalCount,
            v.timezoneId,
            v.anchorDay,
            v.anchorMonth,
            v.startAt,
            v.lastGeneratedAt,
            v.nextOccurrenceAt,
            v.isActive,
            v.createdAt,
            v.updatedAt
        )
    }
}

@Serializable
internal data class BackupTransaction(
    val id: String, val accountId: String, val recurringRuleId: String?, val categoryId: String?,
    val occurrenceKey: String?, val amountMinor: Long, val type: String, val occurredAt: Long,
    val localDate: String, val description: String?, val createdAt: Long, val updatedAt: Long,
) {
    fun toEntity() = TransactionEntity(
        id,
        accountId,
        recurringRuleId,
        categoryId,
        occurrenceKey,
        amountMinor,
        parseTransactionType(type),
        occurredAt,
        localDate,
        description,
        createdAt,
        updatedAt
    )

    companion object {
        fun from(v: TransactionEntity) = BackupTransaction(
            v.id,
            v.accountId,
            v.recurringRuleId,
            v.categoryId,
            v.occurrenceKey,
            v.amountMinor,
            v.type.name,
            v.occurredAt,
            v.localDate,
            v.description,
            v.createdAt,
            v.updatedAt
        )
    }
}

@Serializable
internal data class BackupBalanceAdjustment(
    val id: String, val accountId: String, val deltaMinor: Long, val balanceBeforeMinor: Long,
    val balanceAfterMinor: Long, val occurredAt: Long, val localDate: String, val createdAt: Long,
) {
    fun toEntity() = BalanceAdjustmentEntity(
        id,
        accountId,
        deltaMinor,
        balanceBeforeMinor,
        balanceAfterMinor,
        occurredAt,
        localDate,
        createdAt
    )

    companion object {
        fun from(v: BalanceAdjustmentEntity) = BackupBalanceAdjustment(
            v.id,
            v.accountId,
            v.deltaMinor,
            v.balanceBeforeMinor,
            v.balanceAfterMinor,
            v.occurredAt,
            v.localDate,
            v.createdAt
        )
    }
}

@Serializable
internal data class BackupTransfer(
    val id: String, val fromAccountId: String, val toAccountId: String, val amountMinor: Long,
    val occurredAt: Long, val localDate: String, val description: String?, val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = TransferEntity(
        id,
        fromAccountId,
        toAccountId,
        amountMinor,
        occurredAt,
        localDate,
        description,
        createdAt,
        updatedAt
    )

    companion object {
        fun from(v: TransferEntity) = BackupTransfer(
            v.id,
            v.fromAccountId,
            v.toAccountId,
            v.amountMinor,
            v.occurredAt,
            v.localDate,
            v.description,
            v.createdAt,
            v.updatedAt
        )
    }
}

@Serializable
internal data class BackupCounterparty(
    val id: String, val name: String, val note: String?, val archivedAt: Long?, val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = CounterpartyEntity(id, name, note, archivedAt, createdAt, updatedAt)

    companion object {
        fun from(v: CounterpartyEntity) =
            BackupCounterparty(v.id, v.name, v.note, v.archivedAt, v.createdAt, v.updatedAt)
    }
}

@Serializable
internal data class BackupDebt(
    val id: String, val counterpartyId: String, val accountId: String? = null, val direction: String,
    val principalMinor: Long, val currency: String, val openedAt: Long, val localDate: String,
    val dueDate: String?, val note: String?, val createdAt: Long, val updatedAt: Long,
) {
    fun toEntity() = DebtEntity(
        id,
        counterpartyId,
        accountId,
        parseDebtDirection(direction),
        principalMinor,
        currency,
        openedAt,
        localDate,
        dueDate,
        note,
        createdAt,
        updatedAt
    )

    companion object {
        fun from(v: DebtEntity) = BackupDebt(
            v.id,
            v.counterpartyId,
            v.accountId,
            v.direction.name,
            v.principalMinor,
            v.currency,
            v.openedAt,
            v.localDate,
            v.dueDate,
            v.note,
            v.createdAt,
            v.updatedAt
        )
    }
}

@Serializable
internal data class BackupDebtRepayment(
    val id: String, val debtId: String, val accountId: String, val amountMinor: Long,
    val occurredAt: Long, val localDate: String, val note: String?, val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = DebtRepaymentEntity(
        id,
        debtId,
        accountId,
        amountMinor,
        occurredAt,
        localDate,
        note,
        createdAt,
        updatedAt
    )

    companion object {
        fun from(v: DebtRepaymentEntity) = BackupDebtRepayment(
            v.id,
            v.debtId,
            v.accountId,
            v.amountMinor,
            v.occurredAt,
            v.localDate,
            v.note,
            v.createdAt,
            v.updatedAt
        )
    }
}

private fun parseTransactionType(value: String) = runCatching { TransactionType.valueOf(value) }
    .getOrElse { invalid("Invalid transaction type") }

@Serializable
internal data class BackupBudget(
    val id: String,
    val categoryId: String,
    val currency: String,
    val amountMinor: Long,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = BudgetEntity(
        id = id,
        categoryId = categoryId,
        currency = currency,
        amountMinor = amountMinor,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun from(v: BudgetEntity) = BackupBudget(
            id = v.id,
            categoryId = v.categoryId,
            currency = v.currency,
            amountMinor = v.amountMinor,
            createdAt = v.createdAt,
            updatedAt = v.updatedAt,
        )
    }
}

private fun parseFrequency(value: String) = runCatching { RecurrenceFrequency.valueOf(value) }
    .getOrElse { invalid("Invalid recurrence frequency") }

private fun parseDebtDirection(value: String) = runCatching { DebtDirection.valueOf(value) }
    .getOrElse { invalid("Invalid debt direction") }

private fun validDate(value: String) {
    runCatching { LocalDate.parse(value) }.getOrElse { invalid("Invalid date") }
}

private fun invalid(message: String): Nothing = throw BackupException.InvalidBackup(message)

private fun uniqueIds(kind: String, values: List<String>): Set<String> {
    if (values.any(String::isBlank) || values.toSet().size != values.size) invalid("Duplicate or empty $kind ID")
    return values.toSet()
}

private fun topologicallySortedCategories(values: List<BackupCategory>): List<BackupCategory> =
    values.sortedWith(
        compareBy<BackupCategory> { it.parentId != null }
            .thenBy { it.createdAt }
            .thenBy { it.id },
    )

private fun gzip(value: ByteArray): ByteArray = ByteArrayOutputStream().use { output ->
    GZIPOutputStream(output).use { it.write(value) }
    output.toByteArray()
}

@OptIn(ExperimentalSerializationApi::class)
private fun decodePayload(
    value: InputStream,
    uncompressedLimit: Int,
    json: Json,
): BackupPayload = try {
    GZIPInputStream(value).use { compressed ->
        LimitedInputStream(compressed, uncompressedLimit).use { bounded ->
            val payload = json.decodeFromStream<BackupPayload>(bounded)
            bounded.drain()
            payload
        }
    }
} catch (error: BackupException) {
    throw error
} catch (error: Exception) {
    throw BackupException.InvalidBackup("The backup payload is damaged", error)
}

private fun InputStream.drain() {
    val buffer = ByteArray(16 * 1024)
    while (read(buffer) >= 0) {
        // Consume the complete stream so bounds and gzip integrity are finalized.
    }
}

internal class LimitedInputStream(
    private val delegate: InputStream,
    limit: Int,
) : InputStream() {
    private var remaining = limit.toLong()

    override fun read(): Int {
        if (remaining == 0L) return checkForOverflow()
        val value = delegate.read()
        if (value >= 0) remaining--
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return checkForOverflow()
        val count = delegate.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (count > 0) remaining -= count
        return count
    }

    override fun close() = delegate.close()

    private fun checkForOverflow(): Int {
        if (delegate.read() < 0) return -1
        throw BackupException.InvalidBackup("Backup is too large")
    }
}

private inline fun copyInChunks(input: InputStream, consume: (ByteArray, Int) -> Unit) {
    val buffer = ByteArray(16 * 1024)
    try {
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            consume(buffer, count)
        }
    } finally {
        buffer.fill(0)
    }
}

private fun sha256(value: ByteArray) = MessageDigest.getInstance("SHA-256").digest(value)
private fun ByteArray.base64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
private fun String.decodeBase64(): ByteArray = try {
    Base64.decode(this, Base64.NO_WRAP)
} catch (error: IllegalArgumentException) {
    throw BackupException.InvalidBackup("Invalid encoded backup header", error)
}

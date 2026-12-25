package it.rfmariano.denaro.quickentry

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.AccountInput
import it.rfmariano.denaro.data.finance.ActivityKind
import it.rfmariano.denaro.data.finance.CategoryInput
import it.rfmariano.denaro.data.finance.CounterpartyInput
import it.rfmariano.denaro.data.finance.DebtInput
import it.rfmariano.denaro.data.finance.FinanceRepository
import it.rfmariano.denaro.data.finance.FinanceSession
import it.rfmariano.denaro.data.finance.FinanceSessionProvider
import it.rfmariano.denaro.data.finance.TransactionInput
import it.rfmariano.denaro.data.finance.TransferInput
import it.rfmariano.denaro.data.local.DebtDirection
import it.rfmariano.denaro.data.local.DenaroDatabase
import it.rfmariano.denaro.data.local.TransactionType
import it.rfmariano.denaro.data.preferences.AppPreferencesRepository
import it.rfmariano.denaro.data.security.DeviceAuthenticationResult
import it.rfmariano.denaro.data.security.DeviceAuthenticator
import it.rfmariano.denaro.data.security.ProcessUnlockSession
import it.rfmariano.denaro.data.security.SecurityPreferencesRepository
import it.rfmariano.denaro.ui.ActivityEditorRoute
import it.rfmariano.denaro.ui.ActivityEditorScreen
import it.rfmariano.denaro.ui.AppLockGate
import it.rfmariano.denaro.ui.DebtEditorScreen
import it.rfmariano.denaro.ui.DenaroApp
import it.rfmariano.denaro.ui.SettingsScreen
import it.rfmariano.denaro.ui.rememberDenaroAppState
import it.rfmariano.denaro.ui.theme.DenaroTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class QuickEntryIntegrationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: DenaroDatabase
    private lateinit var repository: FinanceRepository
    private var savedDynamicShortcuts: List<ShortcutInfoCompat>? = null

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        savedDynamicShortcuts = runCatching {
            ShortcutManagerCompat.getDynamicShortcuts(context)
        }.getOrNull()
        database = Room.inMemoryDatabaseBuilder(context, DenaroDatabase::class.java).build()
        repository = FinanceRepository(database, clock = { 10 })
    }

    @After
    fun tearDown() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {}
        }
        composeRule.waitForIdle()
        database.close()
        savedDynamicShortcuts?.let { previous ->
            runCatching {
                ShortcutManagerCompat.setDynamicShortcuts(context, previous)
            }
        }
    }

    @Test
    fun clearIntentRemovesActionDataTypeClipDataAndShareExtras() {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Paid €14.50 at Esselunga")
            putExtra(Intent.EXTRA_SUBJECT, "Receipt")
            clipData = ClipData.newPlainText("receipt", "Paid €14.50 at Esselunga")
        }

        val parsedShare = QuickEntryIntent.parsePayload(shareIntent)
        assertEquals(QuickEntryAction.EXPENSE, parsedShare?.action)
        assertEquals("14.50", parsedShare?.prefill?.amount)

        val clearedShare = QuickEntryIntent.clear(shareIntent)
        assertNull(clearedShare.action)
        assertNull(clearedShare.type)
        assertNull(clearedShare.clipData)
        assertNull(clearedShare.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(clearedShare.getStringExtra(Intent.EXTRA_SUBJECT))
        assertNull(QuickEntryIntent.parsePayload(clearedShare))

        val blankExtraFallbackIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "   ")
            clipData = ClipData.newPlainText("receipt", "Paid €9.99 at Pret")
        }
        val parsedFallback = QuickEntryIntent.parsePayload(blankExtraFallbackIntent)
        assertEquals(QuickEntryAction.EXPENSE, parsedFallback?.action)
        assertEquals("9.99", parsedFallback?.prefill?.amount)
        assertEquals("Pret", parsedFallback?.prefill?.description)

        val uriOnlyClipIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri("file", Uri.parse("content://example.invalid/large"))
        }
        assertNull(QuickEntryIntent.parsePayload(uriOnlyClipIntent))

        val deepLinkIntent = Intent(Intent.ACTION_VIEW, Uri.parse("denaro://expense?amount=10"))
        val parsedDeepLink = QuickEntryIntent.parsePayload(deepLinkIntent)
        assertEquals(QuickEntryAction.EXPENSE, parsedDeepLink?.action)
        assertEquals("10", parsedDeepLink?.prefill?.amount)

        val clearedDeepLink = QuickEntryIntent.clear(deepLinkIntent)
        assertNull(clearedDeepLink.action)
        assertNull(clearedDeepLink.data)
        assertNull(QuickEntryIntent.parsePayload(clearedDeepLink))

        val historyIntent = Intent(Intent.ACTION_VIEW, Uri.parse("denaro://expense?amount=10"))
            .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(QuickEntryIntent.parsePayload(historyIntent))
    }

    @Test
    fun activityEditorPrefillsWithoutSilentlySavingUntilUserTapsSave() = runBlocking {
        repository.createAccount(AccountInput("Cash", null, 0, "EUR"))
        val walletId = repository.createAccount(AccountInput("Wallet", null, 0, "EUR"))
        val groceriesId = repository.createCategory(
            CategoryInput(TransactionType.EXPENSE, null, "Groceries", "shopping_basket", 1),
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val completions = AtomicInteger()

        composeRule.setContent {
            DenaroTheme {
                ActivityEditorScreen(
                    repository = repository,
                    route = ActivityEditorRoute(
                        kind = ActivityKind.EXPENSE,
                        entryId = 99L,
                        prefill = QuickEntryPrefill(
                            amount = "14.50",
                            description = "Esselunga",
                            accountQuery = "wallet",
                            categoryQuery = "groceries",
                        ),
                    ),
                    onFinished = { completions.incrementAndGet() },
                    onBack = {},
                    onMessage = {},
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Wallet").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Groceries").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.amount))
            .assertTextContains("14.50")
        composeRule.onNodeWithText(context.getString(R.string.description))
            .assertTextContains("Esselunga")

        // Must NEVER silently insert before Save is tapped.
        assertEquals(0, database.transactionDao().count())

        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitUntil(5_000) { completions.get() == 1 }

        val saved = database.transactionDao().observeAll().first().single()
        assertEquals(walletId, saved.accountId)
        assertEquals(groceriesId, saved.categoryId)
        assertEquals(1_450L, saved.amountMinor)
        assertEquals("Esselunga", saved.description)
    }

    @Test
    fun debtEditorPrefillsAmountNoteAccountAndCounterparty() = runBlocking {
        val bankId = repository.createAccount(AccountInput("Bank", null, 0, "EUR"))
        val marcoId = repository.createCounterparty(CounterpartyInput("Marco", null))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val completions = AtomicInteger()

        composeRule.setContent {
            DenaroTheme {
                DebtEditorScreen(
                    repository = repository,
                    debtId = null,
                    initialDirection = DebtDirection.BORROWED,
                    prefill = QuickEntryPrefill(
                        amount = "25.00",
                        description = "Dinner split",
                        accountQuery = "Bank",
                        counterpartyQuery = "Marco",
                    ),
                    onBack = {},
                    onFinished = { completions.incrementAndGet() },
                    onDeleted = {},
                    onMessage = {},
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Bank").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Marco").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.amount))
            .assertTextContains("25.00")
        composeRule.onNodeWithText(context.getString(R.string.description))
            .assertTextContains("Dinner split")
        assertEquals(0, repository.observeDebts().first().size)

        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitUntil(5_000) { completions.get() == 1 }

        val saved = repository.observeDebts().first().single()
        assertEquals(bankId, saved.accountId)
        assertEquals(marcoId, saved.counterpartyId)
        assertEquals(2_500L, saved.principalMinor)
        assertEquals("Dinner split", saved.note)
    }

    @Test
    fun appLockBlocksPrefilledQuickEntryUntilAuthenticated() = runBlocking {
        repository.createAccount(AccountInput("Cash", null, 0, "EUR"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = FinanceSession(
            id = 1,
            repository = repository,
            isDemo = false,
            initialDashboardMonth = YearMonth.now().toString(),
        )
        val financeSessionProvider = FakeFinanceSessionProvider(session)
        val preferencesRepository = AppPreferencesRepository(context)
        val securityPreferencesRepository = SecurityPreferencesRepository(context)
        val processUnlockSession = ProcessUnlockSession(appLockEnabledAtProcessStart = true)
        var nextAuthResult: DeviceAuthenticationResult = DeviceAuthenticationResult.Canceled
        val authenticator = object : DeviceAuthenticator {
            override suspend fun authenticate(title: String, subtitle: String) = nextAuthResult
            override fun openSecuritySettings() = Unit
        }
        val request = QuickEntryRequest(
            id = 42L,
            action = QuickEntryAction.EXPENSE,
            prefill = QuickEntryPrefill(amount = "14.50", description = "Esselunga"),
        )

        composeRule.setContent {
            val processUnlocked by processUnlockSession.unlocked.collectAsStateWithLifecycle()
            DenaroTheme {
                AppLockGate(
                    appLockEnabled = true,
                    processUnlocked = processUnlocked,
                    authenticator = authenticator,
                    processUnlockSession = processUnlockSession,
                ) {
                    DenaroApp(
                        state = rememberDenaroAppState(session),
                        financeSessionProvider = financeSessionProvider,
                        preferencesRepository = preferencesRepository,
                        securityPreferencesRepository = securityPreferencesRepository,
                        processUnlockSession = processUnlockSession,
                        authenticator = authenticator,
                        quickEntryRequest = request,
                        onQuickEntryConsumed = {},
                    )
                }
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(context.getString(R.string.denaro_locked))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Esselunga").assertDoesNotExist()
        assertEquals(0, database.transactionDao().count())

        nextAuthResult = DeviceAuthenticationResult.Success
        composeRule.onNodeWithText(context.getString(R.string.unlock)).performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Esselunga")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.expense)).assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.amount))
            .assertTextContains("14.50")
        composeRule.onNodeWithText("Esselunga").performScrollTo().assertIsDisplayed()
        assertEquals(0, database.transactionDao().count())
    }

    @Test
    fun coldStartQuickEntrySurvivesStateRestorationAfterConsumption(): Unit = runBlocking {
        repository.createAccount(AccountInput("Cash", null, 0, "EUR"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = FinanceSession(
            id = 1,
            repository = repository,
            isDemo = true,
            initialDashboardMonth = YearMonth.now().toString(),
        )
        val financeSessionProvider = FakeFinanceSessionProvider(session)
        val preferencesRepository = AppPreferencesRepository(context)
        val securityPreferencesRepository = SecurityPreferencesRepository(context)
        val processUnlockSession = ProcessUnlockSession(appLockEnabledAtProcessStart = false)
        var pendingRequest by mutableStateOf<QuickEntryRequest?>(
            QuickEntryRequest(
                id = 77L,
                action = QuickEntryAction.EXPENSE,
                prefill = QuickEntryPrefill(amount = "14.50", description = "Esselunga"),
            ),
        )
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            DenaroTheme {
                DenaroApp(
                    state = rememberDenaroAppState(session),
                    financeSessionProvider = financeSessionProvider,
                    preferencesRepository = preferencesRepository,
                    securityPreferencesRepository = securityPreferencesRepository,
                    processUnlockSession = processUnlockSession,
                    authenticator = object : DeviceAuthenticator {
                        override suspend fun authenticate(title: String, subtitle: String) =
                            DeviceAuthenticationResult.Success

                        override fun openSecuritySettings() = Unit
                    },
                    quickEntryRequest = pendingRequest,
                    onQuickEntryConsumed = { consumedId ->
                        if (pendingRequest?.id == consumedId) {
                            pendingRequest = null
                        }
                    },
                )
            }
        }

        composeRule.waitUntil(5_000) {
            pendingRequest == null &&
                composeRule.onAllNodesWithText("Esselunga").fetchSemanticsNodes().isNotEmpty()
        }

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Esselunga").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.expense)).assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.amount))
            .assertTextContains("14.50")
        composeRule.onNodeWithText("Esselunga").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun warmDenaroAppAppliesPendingQuickEntryAcrossStateRestoration(): Unit = runBlocking {
        repository.createAccount(AccountInput("Cash", null, 0, "EUR"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = FinanceSession(
            id = 1,
            repository = repository,
            isDemo = true,
            initialDashboardMonth = YearMonth.now().toString(),
        )
        val financeSessionProvider = FakeFinanceSessionProvider(session)
        val preferencesRepository = AppPreferencesRepository(context)
        val securityPreferencesRepository = SecurityPreferencesRepository(context)
        val processUnlockSession = ProcessUnlockSession(appLockEnabledAtProcessStart = false)
        var pendingRequest by mutableStateOf<QuickEntryRequest?>(null)
        var injected = false
        val incomingRequest = QuickEntryRequest(
            id = 88L,
            action = QuickEntryAction.EXPENSE,
            prefill = QuickEntryPrefill(amount = "19.90", description = "Bakery"),
        )
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            DisposableEffect(Unit) {
                onDispose {
                    if (!injected) {
                        injected = true
                        pendingRequest = incomingRequest
                    }
                }
            }
            DenaroTheme {
                DenaroApp(
                    state = rememberDenaroAppState(session),
                    financeSessionProvider = financeSessionProvider,
                    preferencesRepository = preferencesRepository,
                    securityPreferencesRepository = securityPreferencesRepository,
                    processUnlockSession = processUnlockSession,
                    authenticator = object : DeviceAuthenticator {
                        override suspend fun authenticate(title: String, subtitle: String) =
                            DeviceAuthenticationResult.Success

                        override fun openSecuritySettings() = Unit
                    },
                    quickEntryRequest = pendingRequest,
                    onQuickEntryConsumed = { consumedId ->
                        if (pendingRequest?.id == consumedId) {
                            pendingRequest = null
                        }
                    },
                )
            }
        }

        composeRule.waitForIdle()
        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.waitUntil(5_000) {
            pendingRequest == null &&
                composeRule.onAllNodesWithText("Bakery").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.expense)).assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.amount))
            .assertTextContains("19.90")
        composeRule.onNodeWithText("Bakery").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun transferAndScheduledPrefillsPopulateAndSaveCorrectly() = runBlocking {
        repository.createAccount(AccountInput("EUR Main", null, 0, "EUR"))
        val usdCheckingId = repository.createAccount(AccountInput("USD Checking", null, 0, "USD"))
        val usdSavingsId = repository.createAccount(AccountInput("USD Savings", null, 0, "USD"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val completions = AtomicInteger()

        composeRule.setContent {
            DenaroTheme {
                ActivityEditorScreen(
                    repository = repository,
                    route = ActivityEditorRoute(
                        kind = ActivityKind.TRANSFER,
                        entryId = 101L,
                        prefill = QuickEntryPrefill(
                            amount = "50.00",
                            description = "Monthly save",
                            destinationAccountQuery = "USD Savings",
                        ),
                    ),
                    onFinished = { completions.incrementAndGet() },
                    onBack = {},
                    onMessage = {},
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("USD Checking").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("USD Savings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitUntil(5_000) { completions.get() == 1 }

        val savedTransfer = database.transferDao().observeAll().first().single()
        assertEquals(usdCheckingId, savedTransfer.fromAccountId)
        assertEquals(usdSavingsId, savedTransfer.toAccountId)
        assertEquals(5_000L, savedTransfer.amountMinor)
        assertEquals("Monthly save", savedTransfer.description)

        val scheduledDateMillis = LocalDate.of(2026, 12, 1)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                DenaroTheme {
                    ActivityEditorScreen(
                        repository = repository,
                        route = ActivityEditorRoute(
                            kind = ActivityKind.EXPENSE,
                            scheduled = true,
                            entryId = 102L,
                            prefill = QuickEntryPrefill(
                                amount = "9.99",
                                description = "Streaming",
                                accountQuery = "EUR Main",
                                occurredAtMillis = scheduledDateMillis,
                                scheduled = true,
                            ),
                        ),
                        onFinished = { completions.incrementAndGet() },
                        onBack = {},
                        onMessage = {},
                    )
                }
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("EUR Main").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Streaming").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.scheduled)).assertIsSelected()
        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitUntil(5_000) { completions.get() == 2 }

        val savedRule = database.recurringRuleDao().observeActive().first().single()
        assertEquals(999L, savedRule.amountMinor)
        assertEquals("Streaming", savedRule.description)
        assertEquals(scheduledDateMillis, savedRule.nextOccurrenceAt)
    }

    @Test
    fun settingsQuickSettingsTileRowInvokesRequesterAndShowsSnackbar() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = FinanceSession(
            id = 1,
            repository = repository,
            isDemo = false,
            initialDashboardMonth = YearMonth.now().toString(),
        )
        val financeSessionProvider = FakeFinanceSessionProvider(session)
        val preferencesRepository = AppPreferencesRepository(context)
        val securityPreferencesRepository = SecurityPreferencesRepository(context)
        val processUnlockSession = ProcessUnlockSession(appLockEnabledAtProcessStart = false)
        val requests = AtomicInteger()

        composeRule.setContent {
            DenaroTheme {
                SettingsScreen(
                    financeSessionProvider = financeSessionProvider,
                    preferencesRepository = preferencesRepository,
                    securityPreferencesRepository = securityPreferencesRepository,
                    processUnlockSession = processUnlockSession,
                    authenticator = object : DeviceAuthenticator {
                        override suspend fun authenticate(title: String, subtitle: String) =
                            DeviceAuthenticationResult.Success

                        override fun openSecuritySettings() = Unit
                    },
                    scrollState = rememberScrollState(),
                    onBack = {},
                    onCategories = {},
                    onCounterparties = {},
                    onExportStatement = {},
                    quickSettingsTileRequester = QuickSettingsTileRequester { onResult ->
                        requests.incrementAndGet()
                        onResult(QuickSettingsTileRequestResult.ADDED)
                    },
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.qs_tile_settings_title))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(context.getString(R.string.qs_tile_added))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, requests.get())
    }

    @Test
    fun usageRankingPublishesFiveDynamicShortcutsWithLeastUsedLast() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cashId = repository.createAccount(AccountInput("Cash", null, 0, "EUR"))
        val bankId = repository.createAccount(AccountInput("Bank", null, 0, "EUR"))
        val marcoId = repository.createCounterparty(CounterpartyInput("Marco", null))

        repeat(4) {
            repository.createTransaction(
                TransactionInput(cashId, 500, TransactionType.EXPENSE, 10, "Coffee", null),
            )
        }
        repeat(3) {
            repository.createDebt(
                DebtInput(marcoId, cashId, DebtDirection.LENT, 1_000, 10, null, "Tickets"),
            )
        }
        repeat(2) {
            repository.createDebt(
                DebtInput(marcoId, cashId, DebtDirection.BORROWED, 800, 10, null, "Dinner"),
            )
        }
        repository.createTransaction(
            TransactionInput(bankId, 2_000, TransactionType.INCOME, 10, "Bonus", null),
        )
        // Zero transfers -> TRANSFER should rank 5th (hidden on 4-slot launchers).

        val usage = repository.observeQuickEntryActionUsage().first()
        val ranked = QuickEntryShortcuts.rankActions(usage)
        assertEquals(
            listOf(
                QuickEntryAction.EXPENSE,
                QuickEntryAction.LEND,
                QuickEntryAction.BORROW,
                QuickEntryAction.INCOME,
                QuickEntryAction.TRANSFER,
            ),
            ranked,
        )

        QuickEntryShortcuts.publish(context, ranked)
        val published = ShortcutManagerCompat.getDynamicShortcuts(context)
            .sortedBy { it.rank }
            .map { it.id }
        val maxAllowed = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
        assertEquals(
            ranked.take(maxAllowed).map(QuickEntryShortcuts::shortcutId),
            published,
        )
    }

    private class FakeFinanceSessionProvider(
        session: FinanceSession,
    ) : FinanceSessionProvider {
        override val session: StateFlow<FinanceSession?> = MutableStateFlow(session)
        override suspend fun initialize(localeTag: String) = Unit
        override suspend fun setDemoMode(enabled: Boolean, localeTag: String) = Unit
        override fun clearRecurrenceStartupFailure(sessionId: Long) = Unit
    }
}

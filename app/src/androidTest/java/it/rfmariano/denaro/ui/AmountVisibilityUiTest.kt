package it.rfmariano.denaro.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.AccountInput
import it.rfmariano.denaro.data.finance.FinanceRepository
import it.rfmariano.denaro.data.finance.Money
import it.rfmariano.denaro.data.finance.TransactionInput
import it.rfmariano.denaro.data.local.DenaroDatabase
import it.rfmariano.denaro.data.local.TransactionType
import it.rfmariano.denaro.data.preferences.AmountVisibility
import it.rfmariano.denaro.data.preferences.DefaultHideMode
import it.rfmariano.denaro.ui.theme.DenaroTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AmountVisibilityUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: DenaroDatabase
    private lateinit var repository: FinanceRepository

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, DenaroDatabase::class.java).build()
        repository = FinanceRepository(database, clock = { 10_000L })
    }

    @After
    fun tearDown() {
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.setContent {}
        }
        composeRule.waitForIdle()
        database.close()
    }

    @Test
    fun visibilityActionShortTapAndLongPressFollowDefaultHideMode() {
        var visibility by mutableStateOf(AmountVisibility.VISIBLE)
        var defaultHideMode by mutableStateOf(DefaultHideMode.BALANCES_ONLY)
        composeRule.setContent {
            DenaroTheme {
                AmountVisibilityAction(
                    visibility = visibility,
                    defaultHideMode = defaultHideMode,
                    onPrimaryToggle = { visibility = visibility.togglePrimary(defaultHideMode) },
                    onSecondaryToggle = {
                        visibility = visibility.toggleSecondary(defaultHideMode)
                    },
                )
            }
        }

        // Default (BALANCES_ONLY): tap -> HIDE_BALANCES, hold -> DISCREET, tap -> VISIBLE
        composeRule.onNodeWithTag("amount_visibility_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(AmountVisibility.HIDE_BALANCES, visibility)

        composeRule.onNodeWithTag("amount_visibility_toggle").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(AmountVisibility.DISCREET, visibility)

        composeRule.onNodeWithTag("amount_visibility_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(AmountVisibility.VISIBLE, visibility)

        // Inverted (ALL_AMOUNTS): tap -> DISCREET, hold -> HIDE_BALANCES, tap -> VISIBLE
        defaultHideMode = DefaultHideMode.ALL_AMOUNTS
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("amount_visibility_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(AmountVisibility.DISCREET, visibility)

        composeRule.onNodeWithTag("amount_visibility_toggle").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(AmountVisibility.HIDE_BALANCES, visibility)

        composeRule.onNodeWithTag("amount_visibility_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(AmountVisibility.VISIBLE, visibility)
    }

    @Test
    fun hideBalancesMasksAccountsButKeepsActivityVisibleWhileDiscreetOrAllAmountsShowsActivityToggle() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val accountId = repository.createAccount(
                AccountInput("Checking", null, 250_00L, "EUR"),
            )
            repository.createTransaction(
                TransactionInput(
                    accountId = accountId,
                    amountMinor = 12_50L,
                    type = TransactionType.EXPENSE,
                    occurredAt = 1_700_000_000_000L,
                    description = "Coffee",
                    categoryId = null,
                ),
            )

            val accountsViewModel = AccountsViewModel(repository)
            var visibility by mutableStateOf(AmountVisibility.HIDE_BALANCES)
            var defaultHideMode by mutableStateOf(DefaultHideMode.BALANCES_ONLY)
            composeRule.setContent {
                DenaroTheme {
                    AccountsRouteContent(
                        viewModel = accountsViewModel,
                        amountVisibility = visibility,
                        defaultHideMode = defaultHideMode,
                        onPrimaryToggle = {
                            visibility = visibility.togglePrimary(defaultHideMode)
                        },
                        onSecondaryToggle = {
                            visibility = visibility.toggleSecondary(defaultHideMode)
                        },
                        onAccountClick = {},
                        onAddAccount = {},
                        onArchivedAccounts = {},
                    )
                }
            }

            composeRule.waitUntil {
                composeRule.onAllNodesWithText("Checking").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("amount_visibility_toggle").assertExists()
            composeRule.onNodeWithText(context.getString(R.string.amount_hidden)).assertExists()
            composeRule.onNodeWithText(Money.format(237_50L, "EUR", 2)).assertDoesNotExist()

            val activityViewModel = ActivityViewModel(repository)
            composeRule.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    DenaroTheme {
                        ActivityRouteContent(
                            viewModel = activityViewModel,
                            amountVisibility = visibility,
                            defaultHideMode = defaultHideMode,
                            onPrimaryToggle = {
                                visibility = visibility.togglePrimary(defaultHideMode)
                            },
                            onSecondaryToggle = {
                                visibility = visibility.toggleSecondary(defaultHideMode)
                            },
                            onAddActivity = {},
                            onActivityClick = {},
                        )
                    }
                }
            }

            composeRule.waitUntil {
                composeRule.onAllNodesWithText("Coffee").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("amount_visibility_toggle").assertDoesNotExist()
            composeRule.onNodeWithText(Money.format(-12_50L, "EUR", 2)).assertExists()

            defaultHideMode = DefaultHideMode.ALL_AMOUNTS
            visibility = AmountVisibility.VISIBLE
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("amount_visibility_toggle").assertExists()
            composeRule.onNodeWithText(Money.format(-12_50L, "EUR", 2)).assertExists()

            composeRule.onNodeWithTag("amount_visibility_toggle").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(Money.format(-12_50L, "EUR", 2)).assertDoesNotExist()
            composeRule.onNodeWithText(context.getString(R.string.amount_hidden)).assertExists()
        }
    }

    @Test
    fun balanceAdjustmentDetailMasksBalancesInHideBalancesAndKeepsDifferenceVisible() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val accountId = repository.createAccount(
                AccountInput("Cash", null, 100_00L, "EUR"),
            )
            val adjustmentId = repository.createBalanceAdjustment(accountId, 125_00L)
            val detailViewModel = BalanceAdjustmentDetailViewModel(repository, adjustmentId)
            var visibility by mutableStateOf(AmountVisibility.HIDE_BALANCES)

            composeRule.setContent {
                DenaroTheme {
                    BalanceAdjustmentDetailRouteContent(
                        viewModel = detailViewModel,
                        amountVisibility = visibility,
                        onBack = {},
                        onDeleted = {},
                        onMessage = {},
                    )
                }
            }

            composeRule.waitUntil {
                composeRule.onAllNodesWithText("Cash").fetchSemanticsNodes().isNotEmpty()
            }
            val hidden = context.getString(R.string.amount_hidden)
            composeRule.onNodeWithText(Money.format(25_00L, "EUR", 2)).assertExists()
            composeRule.onNodeWithText(
                "${context.getString(R.string.previous_balance)}: $hidden",
            ).assertExists()
            composeRule.onNodeWithText(
                "${context.getString(R.string.new_balance)}: $hidden",
            ).assertExists()

            visibility = AmountVisibility.DISCREET
            composeRule.waitForIdle()
            composeRule.onNodeWithText(Money.format(25_00L, "EUR", 2)).assertDoesNotExist()
        }
    }
}

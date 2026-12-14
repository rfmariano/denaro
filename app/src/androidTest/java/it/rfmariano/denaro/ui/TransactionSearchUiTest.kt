package it.rfmariano.denaro.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.AccountInput
import it.rfmariano.denaro.data.finance.ActivityItem
import it.rfmariano.denaro.data.finance.ActivityKind
import it.rfmariano.denaro.data.finance.CategoryInput
import it.rfmariano.denaro.data.finance.FinanceRepository
import it.rfmariano.denaro.data.finance.TransactionInput
import it.rfmariano.denaro.data.finance.TransferInput
import it.rfmariano.denaro.data.local.DenaroDatabase
import it.rfmariano.denaro.data.local.TransactionType
import it.rfmariano.denaro.data.preferences.AmountVisibility
import it.rfmariano.denaro.ui.theme.DenaroTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class TransactionSearchUiTest {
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
    fun fuzzySearchFindsSubsequenceAndTypoMatchesAndOpensClickedItem() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val checkingId = repository.createAccount(AccountInput("Checking", null, 500_00L, "EUR"))
        val savingsId = repository.createAccount(AccountInput("Savings", null, 1_000_00L, "EUR"))
        val foodId = repository.createCategory(
            CategoryInput(TransactionType.EXPENSE, null, "Food", "restaurant", 0),
        )
        val groceriesId = repository.createCategory(
            CategoryInput(TransactionType.EXPENSE, foodId, "Groceries", "shopping_basket", 0),
        )
        val starbucksId = repository.createTransaction(
            TransactionInput(
                accountId = checkingId,
                amountMinor = 6_50L,
                type = TransactionType.EXPENSE,
                occurredAt = 1_700_000_100_000L,
                description = "Starbucks Coffee",
                categoryId = groceriesId,
            ),
        )
        repository.createTransaction(
            TransactionInput(
                accountId = checkingId,
                amountMinor = 45_00L,
                type = TransactionType.EXPENSE,
                occurredAt = 1_700_000_200_000L,
                description = "Italian Restaurant",
                categoryId = foodId,
            ),
        )
        repository.createTransfer(
            TransferInput(
                fromAccountId = checkingId,
                toAccountId = savingsId,
                amountMinor = 100_00L,
                occurredAt = 1_700_000_300_000L,
                description = "Monthly save",
            ),
        )

        val kindLabels = mapOf(
            ActivityKind.INCOME to context.getString(R.string.income),
            ActivityKind.EXPENSE to context.getString(R.string.expense),
            ActivityKind.TRANSFER to context.getString(R.string.transfer),
            ActivityKind.ADJUSTMENT to context.getString(R.string.balance_adjustment),
            ActivityKind.DEBT to context.getString(R.string.debt),
        )
        val viewModel = TransactionSearchViewModel(repository, kindLabels, Locale.ENGLISH)
        var clickedItem: ActivityItem? = null

        composeRule.setContent {
            DenaroTheme {
                TransactionSearchRouteContent(
                    viewModel = viewModel,
                    amountVisibility = AmountVisibility.VISIBLE,
                    onBack = {},
                    onActivityClick = { clickedItem = it },
                )
            }
        }

        composeRule.waitUntil {
            composeRule.onAllNodesWithText("Starbucks Coffee").fetchSemanticsNodes().isNotEmpty()
        }

        // Typo query finds "Italian Restaurant"
        composeRule.onNodeWithTag("transaction_search_input").performTextInput("restuarant")
        composeRule.waitUntil {
            composeRule.onAllNodesWithText("Italian Restaurant").fetchSemanticsNodes()
                .isNotEmpty() &&
                    composeRule.onAllNodesWithText("Starbucks Coffee").fetchSemanticsNodes()
                        .isEmpty()
        }
        composeRule.onNodeWithText("Italian Restaurant").assertIsDisplayed()

        // Clear search and test fzf subsequence query
        composeRule.onNodeWithTag("transaction_search_clear").performClick()
        composeRule.onNodeWithTag("transaction_search_input").performTextInput("strbks")
        composeRule.waitUntil {
            composeRule.onAllNodesWithText("Starbucks Coffee").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Italian Restaurant").fetchSemanticsNodes()
                        .isEmpty()
        }
        composeRule.onNodeWithText("Starbucks Coffee").performClick()

        assertEquals(starbucksId, clickedItem?.id)
    }

    @Test
    fun fuzzySearchRespectsDiscreetModeAmountVisibility() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val accountId = repository.createAccount(AccountInput("Cash", null, 100_00L, "EUR"))
        repository.createTransaction(
            TransactionInput(
                accountId = accountId,
                amountMinor = 19_99L,
                type = TransactionType.EXPENSE,
                occurredAt = 1_700_000_000_000L,
                description = "Headphones",
                categoryId = null,
            ),
        )
        val kindLabels = mapOf(
            ActivityKind.INCOME to context.getString(R.string.income),
            ActivityKind.EXPENSE to context.getString(R.string.expense),
            ActivityKind.TRANSFER to context.getString(R.string.transfer),
            ActivityKind.ADJUSTMENT to context.getString(R.string.balance_adjustment),
            ActivityKind.DEBT to context.getString(R.string.debt),
        )
        val viewModel = TransactionSearchViewModel(repository, kindLabels, Locale.ENGLISH)

        composeRule.setContent {
            DenaroTheme {
                TransactionSearchRouteContent(
                    viewModel = viewModel,
                    amountVisibility = AmountVisibility.DISCREET,
                    onBack = {},
                    onActivityClick = {},
                )
            }
        }

        composeRule.waitUntil {
            composeRule.onAllNodesWithText("Headphones").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(context.getString(R.string.amount_hidden)).assertIsDisplayed()
    }
}

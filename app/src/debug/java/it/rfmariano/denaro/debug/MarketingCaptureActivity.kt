package it.rfmariano.denaro.debug

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import it.rfmariano.denaro.DenaroApplication
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.ActivityKind
import it.rfmariano.denaro.data.finance.DebugFinanceSessionProvider
import it.rfmariano.denaro.data.finance.FinanceSession
import it.rfmariano.denaro.data.preferences.AmountVisibility
import it.rfmariano.denaro.ui.AccountDetailRouteContent
import it.rfmariano.denaro.ui.AccountDetailViewModel
import it.rfmariano.denaro.ui.AccountsRouteContent
import it.rfmariano.denaro.ui.AccountsViewModel
import it.rfmariano.denaro.ui.ActivityRouteContent
import it.rfmariano.denaro.ui.ActivityViewModel
import it.rfmariano.denaro.ui.CategoryManagementScreen
import it.rfmariano.denaro.ui.DebtsRouteContent
import it.rfmariano.denaro.ui.DebtsViewModel
import it.rfmariano.denaro.ui.HomeRouteContent
import it.rfmariano.denaro.ui.HomeViewModel
import it.rfmariano.denaro.ui.TransactionSearchScreen
import it.rfmariano.denaro.ui.TransactionSearchViewModel
import it.rfmariano.denaro.ui.isHomeFullyDrawn
import it.rfmariano.denaro.ui.theme.DenaroTheme
import it.rfmariano.denaro.ui.viewModelFactory
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

class MarketingCaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val localeTag = intent?.getStringExtra(EXTRA_LOCALE) ?: "en"
        val locale = resolveCaptureLocale(localeTag)
        Locale.setDefault(locale)
        super.onCreate(savedInstanceState)

        val localizedContext = createConfigurationContext(
            Configuration(resources.configuration).apply {
                setLocale(locale)
            },
        )

        WindowCompat.getInsetsController(window, window.decorView).hide(
            WindowInsetsCompat.Type.systemBars(),
        )
        val scenario = CaptureScenario.from(intent?.getStringExtra(EXTRA_SCENARIO))
        val themeExtra = intent?.getStringExtra(EXTRA_THEME)
        val darkTheme = themeExtra == "dark" || themeExtra == "amoled"
        val amoledBlack = themeExtra == "amoled"
        val referenceDate = intent?.getStringExtra(EXTRA_REFERENCE_DATE)
            ?.let(LocalDate::parse)
            ?: LocalDate.now()
        val provider = (application as DenaroApplication).financeSessionProvider
                as DebugFinanceSessionProvider

        lifecycleScope.launch {
            val session = provider.prepareCapture(localeTag, referenceDate)
            setContent {
                CompositionLocalProvider(
                    LocalContext provides localizedContext,
                    LocalConfiguration provides localizedContext.resources.configuration,
                    LocalResources provides localizedContext.resources,
                ) {
                    DenaroTheme(darkTheme = darkTheme, amoledBlack = amoledBlack) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            CaptureContent(session, scenario)
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val EXTRA_SCENARIO = "scenario"
        const val EXTRA_THEME = "theme"
        const val EXTRA_LOCALE = "locale"
        const val EXTRA_REFERENCE_DATE = "reference_date"

        fun resolveCaptureLocale(tag: String?): Locale = when (tag?.lowercase(Locale.ROOT)) {
            "it", "it-it" -> Locale.forLanguageTag("it-IT")
            "es", "es-es" -> Locale.forLanguageTag("es-ES")
            null, "", "en", "en-us" -> Locale.forLanguageTag("en-US")
            else -> Locale.forLanguageTag(tag)
        }
    }
}

private enum class CaptureScenario {
    HOME,
    INSIGHTS,
    ACCOUNTS,
    ACCOUNT_DETAIL,
    ACTIVITY,
    SEARCH,
    DEBTS,
    CATEGORIES;

    companion object {
        fun from(value: String?): CaptureScenario = entries.firstOrNull {
            it.name.equals(value, ignoreCase = true)
        } ?: HOME
    }
}

private enum class CaptureDestination(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
) {
    HOME(R.string.home, R.drawable.ms_home, R.drawable.ms_home_filled),
    ACCOUNTS(
        R.string.accounts,
        R.drawable.ms_account_balance_wallet,
        R.drawable.ms_account_balance_wallet_filled,
    ),
    ACTIVITY(R.string.activity, R.drawable.ms_receipt_long, R.drawable.ms_receipt_long_filled),
    DEBTS(R.string.debts, R.drawable.ms_handshake, R.drawable.ms_handshake_filled),
}

@Composable
private fun CaptureContent(session: FinanceSession, scenario: CaptureScenario) {
    val repository = session.repository
    val appLocale = LocalConfiguration.current.locales[0]
    when (scenario) {
        CaptureScenario.HOME -> CaptureScaffold(CaptureDestination.HOME) {
            val home: HomeViewModel = viewModel(
                key = "capture-home-${session.id}",
                factory = viewModelFactory {
                    HomeViewModel(repository, session.initialDashboardMonth, appLocale)
                },
            )
            HomeRouteContent(
                viewModel = home,
                amountVisibility = AmountVisibility.VISIBLE,
                onPrimaryToggle = {},
                onSecondaryToggle = {},
                onAddAccount = {},
                onAddActivity = {},
                onAddDebt = {},
                onSettings = {},
                onCategoryClick = { _, _, _, _, _, _ -> },
            )
        }

        CaptureScenario.INSIGHTS -> CaptureScaffold(CaptureDestination.HOME) {
            val home: HomeViewModel = viewModel(
                key = "capture-insights-${session.id}",
                factory = viewModelFactory {
                    HomeViewModel(repository, session.initialDashboardMonth, appLocale)
                },
            )
            val homeState by home.uiState.collectAsStateWithLifecycle()
            val listState = rememberLazyListState()
            val ready = isHomeFullyDrawn(homeState)
            LaunchedEffect(ready, homeState.budgets.size) {
                if (ready) {
                    val hasBudgets = homeState.budgets.any {
                        it.budget.currency == homeState.dashboard?.filter?.currency
                    }
                    listState.scrollToItem(if (hasBudgets) 4 else 3)
                }
            }
            HomeRouteContent(
                viewModel = home,
                amountVisibility = AmountVisibility.VISIBLE,
                onPrimaryToggle = {},
                onSecondaryToggle = {},
                onAddAccount = {},
                onAddActivity = {},
                onAddDebt = {},
                onSettings = {},
                onCategoryClick = { _, _, _, _, _, _ -> },
                listState = listState,
            )
        }

        CaptureScenario.ACCOUNTS -> CaptureScaffold(CaptureDestination.ACCOUNTS) {
            val accounts: AccountsViewModel = viewModel(
                key = "capture-accounts-${session.id}",
                factory = viewModelFactory { AccountsViewModel(repository) },
            )
            AccountsRouteContent(
                viewModel = accounts,
                amountVisibility = AmountVisibility.VISIBLE,
                onPrimaryToggle = {},
                onSecondaryToggle = {},
                onAccountClick = {},
                onAddAccount = {},
                onArchivedAccounts = {},
            )
        }

        CaptureScenario.ACCOUNT_DETAIL -> {
            val detail: AccountDetailViewModel = viewModel(
                key = "capture-detail-${session.id}",
                factory = viewModelFactory {
                    AccountDetailViewModel(repository, "demo-account-checking")
                },
            )
            AccountDetailRouteContent(
                viewModel = detail,
                amountVisibility = AmountVisibility.VISIBLE,
                onBack = {},
                onEdit = {},
                onEditSchedule = {},
                onMessage = {},
            )
        }

        CaptureScenario.ACTIVITY -> CaptureScaffold(CaptureDestination.ACTIVITY) {
            val activity: ActivityViewModel = viewModel(
                key = "capture-activity-${session.id}",
                factory = viewModelFactory { ActivityViewModel(repository) },
            )
            ActivityRouteContent(
                viewModel = activity,
                amountVisibility = AmountVisibility.VISIBLE,
                onPrimaryToggle = {},
                onSecondaryToggle = {},
                onAddActivity = {},
                onActivityClick = {},
            )
        }

        CaptureScenario.SEARCH -> {
            val kindLabels = mapOf(
                ActivityKind.INCOME to stringResource(R.string.income),
                ActivityKind.EXPENSE to stringResource(R.string.expense),
                ActivityKind.TRANSFER to stringResource(R.string.transfer),
                ActivityKind.ADJUSTMENT to stringResource(R.string.balance_adjustment),
                ActivityKind.DEBT to stringResource(R.string.debt_or_credit),
            )
            val demoQuery = when (appLocale.language) {
                "it", "es" -> "alim"
                else -> "food"
            }
            val searchViewModel: TransactionSearchViewModel = viewModel(
                key = "capture-search-${session.id}-${appLocale.toLanguageTag()}",
                factory = viewModelFactory {
                    TransactionSearchViewModel(
                        repository = repository,
                        kindLabels = kindLabels,
                        locale = appLocale,
                    )
                },
            )
            LaunchedEffect(demoQuery) {
                searchViewModel.query.value = demoQuery
            }
            val searchState by searchViewModel.uiState.collectAsStateWithLifecycle()
            TransactionSearchScreen(
                query = demoQuery,
                selectedKind = null,
                state = searchState,
                amountsVisible = true,
                requestInitialFocus = false,
                onInitialFocusRequested = {},
                onQueryChange = {},
                onKindSelected = {},
                onBack = {},
                onActivityClick = {},
            )
        }

        CaptureScenario.DEBTS -> CaptureScaffold(CaptureDestination.DEBTS) {
            val debts: DebtsViewModel = viewModel(
                key = "capture-debts-${session.id}",
                factory = viewModelFactory { DebtsViewModel(repository) },
            )
            DebtsRouteContent(
                viewModel = debts,
                amountVisibility = AmountVisibility.VISIBLE,
                onPrimaryToggle = {},
                onSecondaryToggle = {},
                onAddDebt = {},
                onDebtClick = {},
                onCounterparties = {},
            )
        }

        CaptureScenario.CATEGORIES -> CategoryManagementScreen(
            repository = repository,
            onBack = {},
            onEdit = { _, _, _ -> },
        )
    }
}

@Composable
private fun CaptureScaffold(
    selected: CaptureDestination,
    content: @Composable () -> Unit,
) {
    NavigationSuiteScaffold(
        navigationItems = {
            CaptureDestination.entries.forEach { destination ->
                val isSelected = destination == selected
                NavigationSuiteItem(
                    selected = isSelected,
                    onClick = {},
                    icon = {
                        Icon(
                            painterResource(
                                if (isSelected) destination.selectedIcon else destination.icon,
                            ),
                            contentDescription = stringResource(destination.label),
                        )
                    },
                    label = { Text(stringResource(destination.label)) },
                )
            }
        },
        content = content,
    )
}

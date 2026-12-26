package it.rfmariano.denaro.data.preferences

import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import it.rfmariano.denaro.data.export.DEFAULT_STATEMENT_COLUMNS
import it.rfmariano.denaro.data.export.StatementColumn
import it.rfmariano.denaro.data.export.StatementDateRange
import it.rfmariano.denaro.data.export.StatementLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class LanguageOption(val languageTag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    ITALIAN("it"),
    SPANISH("es"),
}

enum class DefaultScreen {
    HOME,
    ACCOUNTS,
    ACTIVITY,
    DEBTS,
}

enum class DefaultHideMode {
    BALANCES_ONLY,
    ALL_AMOUNTS;

    val primaryHiddenVisibility: AmountVisibility
        get() = when (this) {
            BALANCES_ONLY -> AmountVisibility.HIDE_BALANCES
            ALL_AMOUNTS -> AmountVisibility.DISCREET
        }

    val secondaryHiddenVisibility: AmountVisibility
        get() = when (this) {
            BALANCES_ONLY -> AmountVisibility.DISCREET
            ALL_AMOUNTS -> AmountVisibility.HIDE_BALANCES
        }
}

enum class AmountVisibility {
    VISIBLE,
    HIDE_BALANCES,
    DISCREET;

    val balancesVisible: Boolean
        get() = this == VISIBLE

    val allAmountsVisible: Boolean
        get() = this != DISCREET

    fun togglePrimary(
        defaultHideMode: DefaultHideMode = DefaultHideMode.BALANCES_ONLY,
    ): AmountVisibility = when (this) {
        VISIBLE -> defaultHideMode.primaryHiddenVisibility
        HIDE_BALANCES, DISCREET -> VISIBLE
    }

    fun toggleSecondary(
        defaultHideMode: DefaultHideMode = DefaultHideMode.BALANCES_ONLY,
    ): AmountVisibility {
        val secondary = defaultHideMode.secondaryHiddenVisibility
        return if (this == secondary) VISIBLE else secondary
    }
}

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledBlack: Boolean = false,
    val dynamicColor: Boolean = false,
    val language: LanguageOption = LanguageOption.SYSTEM,
    val defaultScreen: DefaultScreen = DefaultScreen.HOME,
    val amountVisibility: AmountVisibility = AmountVisibility.VISIBLE,
    val defaultHideMode: DefaultHideMode = DefaultHideMode.BALANCES_ONLY,
    val showAllCurrencies: Boolean = false,
    val statementAccountIds: Set<String>? = null,
    val statementDateRange: StatementDateRange = StatementDateRange.THIS_YEAR,
    val statementFromDate: String? = null,
    val statementToDate: String? = null,
    val statementColumns: Set<StatementColumn> = DEFAULT_STATEMENT_COLUMNS,
    val statementLayout: StatementLayout = StatementLayout.GROUPED,
    val statementAccountColumn: Boolean = true,
    val onboardingDismissed: Boolean = false,
    val firstEntryHintDismissed: Boolean = false,
)

class AppPreferencesRepository(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val localPreferences =
        context.getSharedPreferences(LOCAL_PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(readPreferences())

    val state: StateFlow<AppPreferences> = _state.asStateFlow()

    fun setThemeMode(value: ThemeMode) = update {
        preferences.edit().putString(KEY_THEME, value.name).apply()
        copy(themeMode = value)
    }.also { applyTheme(value) }

    fun setAmoledBlack(value: Boolean) {
        update {
            preferences.edit().putBoolean(KEY_AMOLED_BLACK, value).apply()
            copy(amoledBlack = value)
        }
    }

    fun setDynamicColor(value: Boolean) {
        update {
            preferences.edit().putBoolean(KEY_DYNAMIC_COLOR, value).apply()
            copy(dynamicColor = value)
        }
    }

    fun setLanguage(value: LanguageOption) {
        update {
            preferences.edit().putString(KEY_LANGUAGE, value.name).apply()
            copy(language = value)
        }
        applyLanguage(value)
    }

    fun setDefaultScreen(value: DefaultScreen) {
        update {
            preferences.edit().putString(KEY_DEFAULT_SCREEN, value.name).apply()
            copy(defaultScreen = value)
        }
    }

    fun setAmountVisibility(value: AmountVisibility) {
        update {
            preferences.edit()
                .putString(KEY_AMOUNT_VISIBILITY, value.name)
                .remove(KEY_LEGACY_AMOUNTS_VISIBLE)
                .apply()
            copy(amountVisibility = value)
        }
    }

    fun setDefaultHideMode(value: DefaultHideMode) {
        update {
            val nextVisibility = when {
                amountVisibility == AmountVisibility.VISIBLE -> AmountVisibility.VISIBLE
                else -> value.primaryHiddenVisibility
            }
            preferences.edit()
                .putString(KEY_DEFAULT_HIDE_MODE, value.name)
                .putString(KEY_AMOUNT_VISIBILITY, nextVisibility.name)
                .remove(KEY_LEGACY_AMOUNTS_VISIBLE)
                .apply()
            copy(
                defaultHideMode = value,
                amountVisibility = nextVisibility,
            )
        }
    }

    fun setShowAllCurrencies(value: Boolean) {
        update {
            preferences.edit().putBoolean(KEY_SHOW_ALL_CURRENCIES, value).apply()
            copy(showAllCurrencies = value)
        }
    }

    fun setStatementAccountIds(value: Set<String>) {
        update {
            localPreferences.edit()
                .putString(KEY_STATEMENT_ACCOUNT_IDS, value.joinToString(","))
                .apply()
            copy(statementAccountIds = value)
        }
    }

    fun setStatementDateRange(value: StatementDateRange) {
        update {
            preferences.edit().putString(KEY_STATEMENT_DATE_RANGE, value.name).apply()
            copy(statementDateRange = value)
        }
    }

    fun setStatementCustomDates(from: String?, to: String?) {
        update {
            localPreferences.edit()
                .putString(KEY_STATEMENT_FROM_DATE, from)
                .putString(KEY_STATEMENT_TO_DATE, to)
                .apply()
            copy(statementFromDate = from, statementToDate = to)
        }
    }

    fun setStatementColumns(value: Set<StatementColumn>) {
        update {
            preferences.edit()
                .putString(KEY_STATEMENT_COLUMNS, value.joinToString(",") { it.name })
                .apply()
            copy(statementColumns = value)
        }
    }

    fun setStatementLayout(value: StatementLayout) {
        update {
            preferences.edit().putString(KEY_STATEMENT_LAYOUT, value.name).apply()
            copy(statementLayout = value)
        }
    }

    fun setStatementAccountColumn(value: Boolean) {
        update {
            preferences.edit().putBoolean(KEY_STATEMENT_ACCOUNT_COLUMN, value).apply()
            copy(statementAccountColumn = value)
        }
    }

    fun setOnboardingDismissed(value: Boolean) {
        update {
            localPreferences.edit().putBoolean(KEY_ONBOARDING_DISMISSED, value).apply()
            copy(onboardingDismissed = value)
        }
    }

    fun setFirstEntryHintDismissed(value: Boolean) {
        update {
            localPreferences.edit().putBoolean(KEY_FIRST_ENTRY_HINT_DISMISSED, value).apply()
            copy(firstEntryHintDismissed = value)
        }
    }

    fun applyStoredLanguage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val platformLocales = AppCompatDelegate.getApplicationLocales()
            val resolved = if (platformLocales.isEmpty) {
                LanguageOption.SYSTEM
            } else {
                LanguageOption.entries.firstOrNull { option ->
                    option.languageTag != null &&
                        platformLocales[0]?.language == option.languageTag
                } ?: LanguageOption.SYSTEM
            }
            if (_state.value.language != resolved) {
                update { copy(language = resolved) }
            }
            return
        }
        applyLanguage(_state.value.language)
    }

    fun applyStoredTheme() {
        applyTheme(_state.value.themeMode)
    }

    private fun update(block: AppPreferences.() -> AppPreferences) {
        _state.value = _state.value.block()
    }

    private fun readPreferences(): AppPreferences {
        if (preferences.contains(KEY_LEGACY_CURRENCY)) {
            preferences.edit().remove(KEY_LEGACY_CURRENCY).apply()
        }
        migrateLocalPreferencesIfNeeded()
        val theme = preferences.getString(KEY_THEME, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        val amoledBlack = preferences.getBoolean(KEY_AMOLED_BLACK, false)
        val dynamicColor = preferences.getBoolean(KEY_DYNAMIC_COLOR, false)
        val language = preferences.getString(KEY_LANGUAGE, null)
            ?.let { runCatching { LanguageOption.valueOf(it) }.getOrNull() }
            ?: LanguageOption.SYSTEM
        val defaultScreen = preferences.getString(KEY_DEFAULT_SCREEN, null)
            ?.let { runCatching { DefaultScreen.valueOf(it) }.getOrNull() }
            ?: DefaultScreen.HOME
        val amountVisibility = preferences.getString(KEY_AMOUNT_VISIBILITY, null)
            ?.let { runCatching { AmountVisibility.valueOf(it) }.getOrNull() }
            ?: if (preferences.getBoolean(KEY_LEGACY_AMOUNTS_VISIBLE, true)) {
                AmountVisibility.VISIBLE
            } else {
                AmountVisibility.HIDE_BALANCES
            }
        val defaultHideMode = preferences.getString(KEY_DEFAULT_HIDE_MODE, null)
            ?.let { runCatching { DefaultHideMode.valueOf(it) }.getOrNull() }
            ?: DefaultHideMode.BALANCES_ONLY
        val showAllCurrencies = preferences.getBoolean(KEY_SHOW_ALL_CURRENCIES, false)
        val statementAccountIds = localPreferences.getString(KEY_STATEMENT_ACCOUNT_IDS, null)
            ?.split(",")
            ?.filter(String::isNotBlank)
            ?.toSet()
        val statementDateRange = preferences.getString(KEY_STATEMENT_DATE_RANGE, null)
            ?.let { runCatching { StatementDateRange.valueOf(it) }.getOrNull() }
            ?: StatementDateRange.THIS_YEAR
        val statementFromDate = localPreferences.getString(KEY_STATEMENT_FROM_DATE, null)
        val statementToDate = localPreferences.getString(KEY_STATEMENT_TO_DATE, null)
        val statementColumns = preferences.getString(KEY_STATEMENT_COLUMNS, null)
            ?.split(",")
            ?.mapNotNull { runCatching { StatementColumn.valueOf(it) }.getOrNull() }
            ?.toSet()
            ?.takeIf(Set<StatementColumn>::isNotEmpty)
            ?: DEFAULT_STATEMENT_COLUMNS
        val statementLayout = preferences.getString(KEY_STATEMENT_LAYOUT, null)
            ?.let { runCatching { StatementLayout.valueOf(it) }.getOrNull() }
            ?: StatementLayout.GROUPED
        val statementAccountColumn = preferences.getBoolean(KEY_STATEMENT_ACCOUNT_COLUMN, true)
        val onboardingDismissed = localPreferences.getBoolean(KEY_ONBOARDING_DISMISSED, false)
        val firstEntryHintDismissed =
            localPreferences.getBoolean(KEY_FIRST_ENTRY_HINT_DISMISSED, false)
        return AppPreferences(
            themeMode = theme,
            amoledBlack = amoledBlack,
            dynamicColor = dynamicColor,
            language = language,
            defaultScreen = defaultScreen,
            amountVisibility = amountVisibility,
            defaultHideMode = defaultHideMode,
            showAllCurrencies = showAllCurrencies,
            statementAccountIds = statementAccountIds,
            statementDateRange = statementDateRange,
            statementFromDate = statementFromDate,
            statementToDate = statementToDate,
            statementColumns = statementColumns,
            statementLayout = statementLayout,
            statementAccountColumn = statementAccountColumn,
            onboardingDismissed = onboardingDismissed,
            firstEntryHintDismissed = firstEntryHintDismissed,
        )
    }

    private fun migrateLocalPreferencesIfNeeded() {
        val hasLegacyLocalKeys = preferences.contains(KEY_STATEMENT_ACCOUNT_IDS) ||
            preferences.contains(KEY_STATEMENT_FROM_DATE) ||
            preferences.contains(KEY_STATEMENT_TO_DATE) ||
            preferences.contains(KEY_ONBOARDING_DISMISSED) ||
            preferences.contains(KEY_FIRST_ENTRY_HINT_DISMISSED)
        if (!hasLegacyLocalKeys) return

        val localEditor = localPreferences.edit()
        val sharedEditor = preferences.edit()

        if (preferences.contains(KEY_STATEMENT_ACCOUNT_IDS)) {
            if (!localPreferences.contains(KEY_STATEMENT_ACCOUNT_IDS)) {
                localEditor.putString(
                    KEY_STATEMENT_ACCOUNT_IDS,
                    preferences.getString(KEY_STATEMENT_ACCOUNT_IDS, null),
                )
            }
            sharedEditor.remove(KEY_STATEMENT_ACCOUNT_IDS)
        }
        if (preferences.contains(KEY_STATEMENT_FROM_DATE)) {
            if (!localPreferences.contains(KEY_STATEMENT_FROM_DATE)) {
                localEditor.putString(
                    KEY_STATEMENT_FROM_DATE,
                    preferences.getString(KEY_STATEMENT_FROM_DATE, null),
                )
            }
            sharedEditor.remove(KEY_STATEMENT_FROM_DATE)
        }
        if (preferences.contains(KEY_STATEMENT_TO_DATE)) {
            if (!localPreferences.contains(KEY_STATEMENT_TO_DATE)) {
                localEditor.putString(
                    KEY_STATEMENT_TO_DATE,
                    preferences.getString(KEY_STATEMENT_TO_DATE, null),
                )
            }
            sharedEditor.remove(KEY_STATEMENT_TO_DATE)
        }
        if (preferences.contains(KEY_ONBOARDING_DISMISSED)) {
            if (!localPreferences.contains(KEY_ONBOARDING_DISMISSED)) {
                localEditor.putBoolean(
                    KEY_ONBOARDING_DISMISSED,
                    preferences.getBoolean(KEY_ONBOARDING_DISMISSED, false),
                )
            }
            sharedEditor.remove(KEY_ONBOARDING_DISMISSED)
        }
        if (preferences.contains(KEY_FIRST_ENTRY_HINT_DISMISSED)) {
            if (!localPreferences.contains(KEY_FIRST_ENTRY_HINT_DISMISSED)) {
                localEditor.putBoolean(
                    KEY_FIRST_ENTRY_HINT_DISMISSED,
                    preferences.getBoolean(KEY_FIRST_ENTRY_HINT_DISMISSED, false),
                )
            }
            sharedEditor.remove(KEY_FIRST_ENTRY_HINT_DISMISSED)
        }

        localEditor.apply()
        sharedEditor.apply()
    }

    private fun applyLanguage(value: LanguageOption) {
        val locales = value.languageTag
            ?.let(LocaleListCompat::forLanguageTags)
            ?: LocaleListCompat.getEmptyLocaleList()
        if (AppCompatDelegate.getApplicationLocales() != locales) {
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    private fun applyTheme(value: ThemeMode) {
        val mode = when (value) {
            ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
        }
        if (AppCompatDelegate.getDefaultNightMode() != mode) {
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "denaro_preferences"
        const val LOCAL_PREFERENCES_NAME = "denaro_local_preferences"
        const val KEY_THEME = "theme"
        const val KEY_AMOLED_BLACK = "amoled_black"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_LANGUAGE = "language"
        const val KEY_DEFAULT_SCREEN = "default_screen"
        const val KEY_AMOUNT_VISIBILITY = "amount_visibility"
        const val KEY_DEFAULT_HIDE_MODE = "default_hide_mode"
        const val KEY_LEGACY_AMOUNTS_VISIBLE = "amounts_visible"
        const val KEY_SHOW_ALL_CURRENCIES = "show_all_currencies"
        const val KEY_LEGACY_CURRENCY = "default_currency"
        const val KEY_STATEMENT_ACCOUNT_IDS = "statement_account_ids"
        const val KEY_STATEMENT_DATE_RANGE = "statement_date_range"
        const val KEY_STATEMENT_FROM_DATE = "statement_from_date"
        const val KEY_STATEMENT_TO_DATE = "statement_to_date"
        const val KEY_STATEMENT_COLUMNS = "statement_columns"
        const val KEY_STATEMENT_LAYOUT = "statement_layout"
        const val KEY_STATEMENT_ACCOUNT_COLUMN = "statement_account_column"
        const val KEY_ONBOARDING_DISMISSED = "onboarding_dismissed"
        const val KEY_FIRST_ENTRY_HINT_DISMISSED = "first_entry_hint_dismissed"
    }
}

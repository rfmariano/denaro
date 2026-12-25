package it.rfmariano.denaro.data.preferences

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppPreferencesRepositoryTest {
    private val context by lazy {
        object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("test_$name", mode)
        }
    }

    @Before
    fun setUp() {
        preferences().edit().clear().commit()
    }

    @After
    fun tearDown() {
        preferences().edit().clear().commit()
    }

    @Test
    fun amountVisibilityDefaultsToVisibleAndPersistsAllModes() {
        val repository = AppPreferencesRepository(context)
        assertEquals(AmountVisibility.VISIBLE, repository.state.value.amountVisibility)

        repository.setAmountVisibility(AmountVisibility.HIDE_BALANCES)
        assertEquals(
            AmountVisibility.HIDE_BALANCES,
            AppPreferencesRepository(context).state.value.amountVisibility,
        )

        repository.setAmountVisibility(AmountVisibility.DISCREET)
        assertEquals(
            AmountVisibility.DISCREET,
            AppPreferencesRepository(context).state.value.amountVisibility,
        )
    }

    @Test
    fun legacyHiddenAmountsPreferenceMigratesToHideBalances() {
        preferences().edit().putBoolean("amounts_visible", false).commit()

        assertEquals(
            AmountVisibility.HIDE_BALANCES,
            AppPreferencesRepository(context).state.value.amountVisibility,
        )
    }

    @Test
    fun legacyVisibleAmountsPreferenceMigratesToVisible() {
        preferences().edit().putBoolean("amounts_visible", true).commit()

        assertEquals(
            AmountVisibility.VISIBLE,
            AppPreferencesRepository(context).state.value.amountVisibility,
        )
    }

    @Test
    fun defaultHideModePersistsAndUpdatesActiveHiddenStateWithoutHidingWhenVisible() {
        val repository = AppPreferencesRepository(context)
        assertEquals(DefaultHideMode.BALANCES_ONLY, repository.state.value.defaultHideMode)
        assertEquals(AmountVisibility.VISIBLE, repository.state.value.amountVisibility)

        repository.setDefaultHideMode(DefaultHideMode.ALL_AMOUNTS)
        var reloaded = AppPreferencesRepository(context).state.value
        assertEquals(DefaultHideMode.ALL_AMOUNTS, reloaded.defaultHideMode)
        assertEquals(AmountVisibility.VISIBLE, reloaded.amountVisibility)

        repository.setAmountVisibility(AmountVisibility.DISCREET)
        repository.setDefaultHideMode(DefaultHideMode.BALANCES_ONLY)
        reloaded = AppPreferencesRepository(context).state.value
        assertEquals(DefaultHideMode.BALANCES_ONLY, reloaded.defaultHideMode)
        assertEquals(AmountVisibility.HIDE_BALANCES, reloaded.amountVisibility)

        repository.setDefaultHideMode(DefaultHideMode.ALL_AMOUNTS)
        reloaded = AppPreferencesRepository(context).state.value
        assertEquals(DefaultHideMode.ALL_AMOUNTS, reloaded.defaultHideMode)
        assertEquals(AmountVisibility.DISCREET, reloaded.amountVisibility)
    }

    @Test
    fun restoredPreferencesSurviveRepositoryRecreation() {
        val repository = AppPreferencesRepository(context)

        repository.restoreGeneralPreferences(
            AppPreferences(
                amoledBlack = true,
                showAllCurrencies = true,
                amountVisibility = AmountVisibility.DISCREET,
                defaultHideMode = DefaultHideMode.ALL_AMOUNTS,
            ),
        )

        val restored = AppPreferencesRepository(context).state.value
        assertTrue(restored.amoledBlack)
        assertTrue(restored.showAllCurrencies)
        assertEquals(AmountVisibility.DISCREET, restored.amountVisibility)
        assertEquals(DefaultHideMode.ALL_AMOUNTS, restored.defaultHideMode)
    }

    @Test
    fun amoledBlackPreferenceDefaultsOffAndSurvivesRepositoryRecreation() {
        val repository = AppPreferencesRepository(context)
        assertFalse(repository.state.value.amoledBlack)

        repository.setAmoledBlack(true)
        assertTrue(AppPreferencesRepository(context).state.value.amoledBlack)

        repository.setAmoledBlack(false)
        assertFalse(AppPreferencesRepository(context).state.value.amoledBlack)
    }

    @Test
    fun spanishLanguagePreferenceSurvivesRepositoryRecreation() {
        val repository = AppPreferencesRepository(context)

        repository.setLanguage(LanguageOption.SPANISH)

        assertEquals(
            LanguageOption.SPANISH,
            AppPreferencesRepository(context).state.value.language,
        )
    }

    private fun preferences() =
        context.getSharedPreferences("denaro_preferences", Context.MODE_PRIVATE)
}

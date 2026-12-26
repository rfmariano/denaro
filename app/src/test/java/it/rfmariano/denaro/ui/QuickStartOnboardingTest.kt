package it.rfmariano.denaro.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickStartOnboardingTest {
    @Test
    fun onboardingShowsOnlyOnFreshLoadedEmptyLedger() {
        assertTrue(
            shouldShowQuickStartOnboarding(
                isLoading = false,
                accountCount = 0,
                hasAnyActivity = false,
                onboardingDismissed = false,
            ),
        )
        assertFalse(
            shouldShowQuickStartOnboarding(
                isLoading = true,
                accountCount = 0,
                hasAnyActivity = false,
                onboardingDismissed = false,
            ),
        )
        assertFalse(
            shouldShowQuickStartOnboarding(
                isLoading = false,
                accountCount = 1,
                hasAnyActivity = false,
                onboardingDismissed = false,
            ),
        )
        assertFalse(
            shouldShowQuickStartOnboarding(
                isLoading = false,
                accountCount = 0,
                hasAnyActivity = true,
                onboardingDismissed = false,
            ),
        )
        assertFalse(
            shouldShowQuickStartOnboarding(
                isLoading = false,
                accountCount = 0,
                hasAnyActivity = false,
                onboardingDismissed = true,
            ),
        )
    }

    @Test
    fun firstEntryHintShowsOnlyWithAccountsAndZeroActivityUntilDismissed() {
        assertTrue(
            shouldShowFirstEntryHint(
                isLoading = false,
                accountCount = 1,
                hasAnyActivity = false,
                firstEntryHintDismissed = false,
            ),
        )
        assertFalse(
            shouldShowFirstEntryHint(
                isLoading = true,
                accountCount = 1,
                hasAnyActivity = false,
                firstEntryHintDismissed = false,
            ),
        )
        assertFalse(
            shouldShowFirstEntryHint(
                isLoading = false,
                accountCount = 0,
                hasAnyActivity = false,
                firstEntryHintDismissed = false,
            ),
        )
        assertFalse(
            shouldShowFirstEntryHint(
                isLoading = false,
                accountCount = 1,
                hasAnyActivity = true,
                firstEntryHintDismissed = false,
            ),
        )
        assertFalse(
            shouldShowFirstEntryHint(
                isLoading = false,
                accountCount = 1,
                hasAnyActivity = false,
                firstEntryHintDismissed = true,
            ),
        )
    }

    @Test
    fun homeUiStateDefaultsHasAnyActivityTrueWhileLoading() {
        val initial = HomeUiState()
        assertTrue(initial.hasAnyActivity)
        assertFalse(
            shouldShowFirstEntryHint(
                isLoading = initial.isLoading,
                accountCount = 1,
                hasAnyActivity = initial.hasAnyActivity,
                firstEntryHintDismissed = false,
            ),
        )
    }
}

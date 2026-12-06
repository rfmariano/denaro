package it.rfmariano.denaro.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmountVisibilityTest {
    @Test
    fun visibilityFlagsMatchEachPrivacyTier() {
        assertTrue(AmountVisibility.VISIBLE.balancesVisible)
        assertTrue(AmountVisibility.VISIBLE.allAmountsVisible)

        assertFalse(AmountVisibility.HIDE_BALANCES.balancesVisible)
        assertTrue(AmountVisibility.HIDE_BALANCES.allAmountsVisible)

        assertFalse(AmountVisibility.DISCREET.balancesVisible)
        assertFalse(AmountVisibility.DISCREET.allAmountsVisible)
    }

    @Test
    fun defaultBalancesOnlyModeTogglesBalancesOnTapAndDiscreetOnHold() {
        val mode = DefaultHideMode.BALANCES_ONLY

        assertEquals(AmountVisibility.HIDE_BALANCES, AmountVisibility.VISIBLE.togglePrimary(mode))
        assertEquals(AmountVisibility.VISIBLE, AmountVisibility.HIDE_BALANCES.togglePrimary(mode))
        assertEquals(AmountVisibility.VISIBLE, AmountVisibility.DISCREET.togglePrimary(mode))

        assertEquals(AmountVisibility.DISCREET, AmountVisibility.VISIBLE.toggleSecondary(mode))
        assertEquals(
            AmountVisibility.DISCREET,
            AmountVisibility.HIDE_BALANCES.toggleSecondary(mode)
        )
        assertEquals(AmountVisibility.VISIBLE, AmountVisibility.DISCREET.toggleSecondary(mode))
    }

    @Test
    fun allAmountsModeInvertsTapAndHold() {
        val mode = DefaultHideMode.ALL_AMOUNTS

        assertEquals(AmountVisibility.DISCREET, AmountVisibility.VISIBLE.togglePrimary(mode))
        assertEquals(AmountVisibility.VISIBLE, AmountVisibility.DISCREET.togglePrimary(mode))
        assertEquals(AmountVisibility.VISIBLE, AmountVisibility.HIDE_BALANCES.togglePrimary(mode))

        assertEquals(AmountVisibility.HIDE_BALANCES, AmountVisibility.VISIBLE.toggleSecondary(mode))
        assertEquals(
            AmountVisibility.HIDE_BALANCES,
            AmountVisibility.DISCREET.toggleSecondary(mode)
        )
        assertEquals(AmountVisibility.VISIBLE, AmountVisibility.HIDE_BALANCES.toggleSecondary(mode))
    }
}

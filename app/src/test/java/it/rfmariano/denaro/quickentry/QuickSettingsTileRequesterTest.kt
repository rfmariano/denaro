package it.rfmariano.denaro.quickentry

import android.app.StatusBarManager
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickSettingsTileRequesterTest {
    @Test
    fun mapsStatusBarResultCodes() {
        assertEquals(
            QuickSettingsTileRequestResult.ADDED,
            AndroidQuickSettingsTileRequester.mapStatusBarResult(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
            ),
        )
        assertEquals(
            QuickSettingsTileRequestResult.ALREADY_ADDED,
            AndroidQuickSettingsTileRequester.mapStatusBarResult(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED,
            ),
        )
        assertEquals(
            QuickSettingsTileRequestResult.DISMISSED,
            AndroidQuickSettingsTileRequester.mapStatusBarResult(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED,
            ),
        )
        assertEquals(
            QuickSettingsTileRequestResult.FAILED,
            AndroidQuickSettingsTileRequester.mapStatusBarResult(
                StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS,
            ),
        )
        assertEquals(
            QuickSettingsTileRequestResult.FAILED,
            AndroidQuickSettingsTileRequester.mapStatusBarResult(-999),
        )
    }
}

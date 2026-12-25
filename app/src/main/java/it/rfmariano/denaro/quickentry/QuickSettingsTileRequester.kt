package it.rfmariano.denaro.quickentry

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import it.rfmariano.denaro.R

enum class QuickSettingsTileRequestResult {
    ADDED,
    ALREADY_ADDED,
    DISMISSED,
    FAILED,
}

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
fun supportsRequestAddQuickSettingsTile(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

fun interface QuickSettingsTileRequester {
    fun requestAddTile(onResult: (QuickSettingsTileRequestResult) -> Unit)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class AndroidQuickSettingsTileRequester(
    private val context: Context,
) : QuickSettingsTileRequester {
    override fun requestAddTile(onResult: (QuickSettingsTileRequestResult) -> Unit) {
        val statusBarManager = context.getSystemService(StatusBarManager::class.java)
        if (statusBarManager == null) {
            onResult(QuickSettingsTileRequestResult.FAILED)
            return
        }
        runCatching {
            statusBarManager.requestAddTileService(
                ComponentName(context, QuickEntryTileService::class.java),
                context.getString(R.string.qs_tile_label),
                Icon.createWithResource(context, R.drawable.ic_qs_quick_entry),
                ContextCompat.getMainExecutor(context),
            ) { resultCode ->
                onResult(mapStatusBarResult(resultCode))
            }
        }.onFailure {
            onResult(QuickSettingsTileRequestResult.FAILED)
        }
    }

    internal companion object {
        fun mapStatusBarResult(resultCode: Int): QuickSettingsTileRequestResult = when (resultCode) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                QuickSettingsTileRequestResult.ADDED

            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                QuickSettingsTileRequestResult.ALREADY_ADDED

            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                QuickSettingsTileRequestResult.DISMISSED

            else -> QuickSettingsTileRequestResult.FAILED
        }
    }
}

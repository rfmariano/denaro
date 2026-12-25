package it.rfmariano.denaro.quickentry

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import it.rfmariano.denaro.R

class QuickEntryTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.qs_tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(R.string.app_name)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tile.contentDescription = getString(R.string.qs_tile_content_description)
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun(::launchQuickExpense)
        } else {
            launchQuickExpense()
        }
    }

    private fun launchQuickExpense() {
        val launchIntent = QuickEntryIntent.create(this, QuickEntryAction.EXPENSE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntentWrapper = PendingIntentActivityWrapper(
            this,
            REQUEST_CODE_QUICK_EXPENSE,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT,
            false,
        )
        TileServiceCompat.startActivityAndCollapse(this, pendingIntentWrapper)
    }

    private companion object {
        const val REQUEST_CODE_QUICK_EXPENSE = 1001
    }
}

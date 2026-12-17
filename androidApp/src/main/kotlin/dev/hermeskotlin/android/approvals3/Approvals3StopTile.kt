package dev.hermeskotlin.android.approvals3

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.approvals3.EmergencyStop
import dev.hermeskotlin.core.approvals3.EmergencyStopLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * The emergency stop's Quick Settings tile: one tap stops all agent work, from the shade or the lock screen (stopping
 * needs no unlock: it only takes power away). Resuming is done in the app, after a confirm: Settings › Approvals and
 * calls › Emergency stop.
 */
class Approvals3StopTile : TileService() {
    private val stop: EmergencyStop by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            stop.load()
            show()
        }
    }

    override fun onClick() {
        super.onClick()
        if (stop.state.value.level == EmergencyStopLevel.Everything) return show()
        scope.launch {
            stop.engage(EmergencyStopLevel.Everything)
            show()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show() {
        val tile = qsTile ?: return
        val engaged = stop.state.value.engaged
        tile.label = getString(R.string.approvals3_tile_label)
        tile.contentDescription = getString(if (engaged) R.string.approvals3_tile_on else R.string.approvals3_tile_off)
        if (android.os.Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(if (engaged) R.string.approvals3_tile_on else R.string.approvals3_tile_off)
        tile.state = if (engaged) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}

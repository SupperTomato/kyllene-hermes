package dev.hermeskotlin.android.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.net.toUri
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R

/**
 * The Quick Settings tile: Call Hermes in one tap from the notification shade, the lock screen's included (it asks to
 * unlock first, as the app does). It opens the launcher shortcut's `hermes://voice-chat` link, so the call goes to the
 * same place, with the same App lock, as Call Hermes anywhere else.
 */
class CallHermesTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.label = getString(R.string.shortcut_voice_chat)
        tile.contentDescription = getString(R.string.shortcut_voice_chat)
        // A button, not a switch: nothing stays on.
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::call) else call()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun call() {
        val intent = callHermesIntent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, REQUEST, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun callHermesIntent() = Intent(Intent.ACTION_VIEW, CALL_LINK.toUri(), this, HeraldActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private companion object {
        const val CALL_LINK = "hermes://voice-chat"

        /** Apart from the widgets' request codes. */
        const val REQUEST = 300
    }
}

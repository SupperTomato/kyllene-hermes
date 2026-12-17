package dev.hermeskotlin.android.phone

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile.Kind
import dev.hermeskotlin.core.phone.tools3.PhoneActionTiles
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.chat.AndroidPhoneTileRunner
import org.koin.core.context.GlobalContext

/**
 * A finished reply's notification with the phone actions the agent proposed in it (Settings › Phone tools › Actions in
 * replies): up to two buttons beside Reply, each opening the phone's own app filled in, after the phone is unlocked.
 * Links, searches and places aren't offered here: they open from the chat, where the phone-data guard can ask first.
 */
object Tools3TileActions {
    private val IN_NOTIFICATION = setOf(Kind.Dial, Kind.Sms, Kind.Email, Kind.Calendar, Kind.Alarm, Kind.Timer, Kind.Play, Kind.Open, Kind.Torch, Kind.Share)
    private const val MAX_BUTTONS = 2

    private fun on(): Boolean = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.phoneTools3?.actionTiles == true

    /** [reply] without its markers while tiles are on, for the notification's text. */
    fun text(reply: String): String = if (on()) PhoneActionTiles.find(reply).text else reply

    /** Adds [reply]'s tiles as buttons to [builder]. */
    fun add(context: Context, builder: NotificationCompat.Builder, reply: String, tag: String) {
        if (!on()) return
        val tiles = PhoneActionTiles.find(reply).tiles.filter { it.kind in IN_NOTIFICATION }.take(MAX_BUTTONS)
        tiles.forEachIndexed { i, tile ->
            val intent = Intent(context, Tools3TileActivity::class.java)
                .putExtra(EXTRA_KIND, tile.kind.token)
                .putExtra(EXTRA_ARGS, tile.args.toTypedArray())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pending = PendingIntent.getActivity(
                context, (tag + i + tile.hashCode()).hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(NotificationCompat.Action.Builder(0, label(context, tile), pending).setAuthenticationRequired(true).build())
        }
    }

    private fun label(context: Context, tile: PhoneActionTile): String {
        fun short(s: String) = if (s.length <= 24) s else s.take(23).trimEnd() + "…"
        return when (tile.kind) {
            Kind.Dial -> context.getString(R.string.pt3n_tile_dial, tile.primary)
            Kind.Sms -> context.getString(R.string.pt3n_tile_sms, tile.primary)
            Kind.Email -> context.getString(R.string.pt3n_tile_email, short(tile.primary))
            Kind.Calendar -> context.getString(R.string.pt3n_tile_calendar, short(tile.primary))
            Kind.Alarm -> context.getString(R.string.pt3n_tile_alarm, tile.primary)
            Kind.Timer -> context.getString(R.string.pt3n_tile_timer, tile.primary)
            Kind.Play -> context.getString(R.string.pt3n_tile_play, short(tile.primary))
            Kind.Open -> context.getString(R.string.pt3n_tile_open, short(tile.primary))
            Kind.Torch -> context.getString(if (tile.primary.lowercase() == "on") R.string.pt3n_tile_torch_on else R.string.pt3n_tile_torch_off)
            Kind.Share -> context.getString(R.string.pt3n_tile_share, short(tile.primary))
            else -> tile.kind.token
        }
    }

    internal const val EXTRA_KIND = "pt3_tile_kind"
    internal const val EXTRA_ARGS = "pt3_tile_args"
}

/** A notification's tile button: runs the tile from the user's tap, then closes. Draws nothing. */
class Tools3TileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = intent.getStringExtra(Tools3TileActions.EXTRA_KIND)
        val args = intent.getStringArrayExtra(Tools3TileActions.EXTRA_ARGS)?.toList()
        // Checked again as it runs: the intent is the app's own, but the tile must still be one the chat would show.
        val tile = if (kind != null && args != null) PhoneActionTile.parse((listOf(kind) + args).joinToString("|")) else null
        if (tile != null) AndroidPhoneTileRunner(this).run(tile)
        finish()
    }
}

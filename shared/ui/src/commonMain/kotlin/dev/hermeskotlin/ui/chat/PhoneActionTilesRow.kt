package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.CalendarPlus
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Flashlight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Music
import com.composables.icons.lucide.Navigation
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Timer
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile.Kind
import dev.hermeskotlin.core.phone.tools3.PhoneActionTiles
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Phone actions the agent proposed in a reply (`⟦kyllene:do|…⟧`), as tiles under it that run on a tap: the tap is the
 * consent. Only with Settings › Phone tools › Actions in replies on. Links, searches and places open through the chat's
 * link handler, so the phone-data guard asks first in a chat that read phone data; the rest go to the phone's own apps
 * filled in (the dialer, messages, mail, the clock, the calendar), where the user still presses Call, Send or Save.
 */

/** [reply] with its valid markers taken out while tiles are [on]; as it is otherwise. */
fun phoneTilesText(reply: String, on: Boolean): String = if (!on) reply else PhoneActionTiles.find(reply).text

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneActionTilesRow(reply: String, on: Boolean) {
    if (!on) return
    val tiles = remember(reply) { PhoneActionTiles.find(reply).tiles }
    if (tiles.isEmpty()) return
    val runner = rememberPhoneTileRunner()
    val uris = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val shown = tiles.filter { it.kind in COMMON || runner.supports(it.kind) }
    if (shown.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (tile in shown) {
            Button(
                tileLabel(tile),
                onClick = {
                    when (tile.kind) {
                        Kind.Url -> uris.openUri(tile.primary)
                        Kind.Search -> uris.openUri(searchUri(tile.primary))
                        Kind.Navigate -> uris.openUri(placeUri(tile.primary, runner.mapsByGeo))
                        Kind.Copy -> scope.launch { clipboard.setClipEntry(plainTextClipEntry(tile.primary)) }
                        else -> runner.run(tile)
                    }
                },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = tileIcon(tile.kind),
            )
        }
    }
}

/** Kinds every platform runs from common code. */
private val COMMON = setOf(Kind.Url, Kind.Search, Kind.Navigate, Kind.Copy)

internal fun searchUri(query: String): String = "https://www.google.com/search?q=" + encodeQuery(query)

/** A place: Android's geo: for the maps app, a maps search on the web elsewhere. */
internal fun placeUri(place: String, geo: Boolean): String =
    if (geo) "geo:0,0?q=" + encodeQuery(place) else "https://www.google.com/maps/search/?api=1&query=" + encodeQuery(place)

internal fun encodeQuery(text: String): String = buildString {
    for (b in text.encodeToByteArray()) {
        val c = b.toInt().toChar()
        if (c.isLetterOrDigit() && b >= 0 || c in "-_.~") append(c)
        else append('%').append(((b.toInt() and 0xff) or 0x100).toString(16).substring(1).uppercase())
    }
}

@Composable
private fun tileLabel(tile: PhoneActionTile): String = when (tile.kind) {
    Kind.Url -> stringResource(Res.string.pt3_tile_url, hostOf(tile.primary))
    Kind.Dial -> stringResource(Res.string.pt3_tile_dial, tile.primary)
    Kind.Sms -> stringResource(Res.string.pt3_tile_sms, tile.primary)
    Kind.Email -> stringResource(Res.string.pt3_tile_email, tile.primary)
    Kind.Calendar -> stringResource(Res.string.pt3_tile_calendar, short(tile.primary))
    Kind.Alarm -> stringResource(Res.string.pt3_tile_alarm, tile.primary + (tile.arg(1)?.let { " · $it" } ?: ""))
    Kind.Timer -> stringResource(Res.string.pt3_tile_timer, length(PhoneActionTile.timerSeconds(tile.primary) ?: 0) + (tile.arg(1)?.let { " · $it" } ?: ""))
    Kind.Navigate -> stringResource(Res.string.pt3_tile_navigate, short(tile.primary))
    Kind.Search -> stringResource(Res.string.pt3_tile_search, short(tile.primary))
    Kind.Play -> stringResource(Res.string.pt3_tile_play, short(tile.primary))
    Kind.Open -> stringResource(Res.string.pt3_tile_open, short(tile.primary))
    Kind.Copy -> stringResource(Res.string.pt3_tile_copy, short(tile.primary))
    Kind.Torch -> stringResource(if (tile.primary.lowercase() == "on") Res.string.pt3_tile_torch_on else Res.string.pt3_tile_torch_off)
    Kind.Share -> stringResource(Res.string.pt3_tile_share, short(tile.primary))
}

private fun tileIcon(kind: Kind) = when (kind) {
    Kind.Url -> Lucide.ExternalLink
    Kind.Dial -> Lucide.Phone
    Kind.Sms -> Lucide.MessageSquare
    Kind.Email -> Lucide.Mail
    Kind.Calendar -> Lucide.CalendarPlus
    Kind.Alarm -> Lucide.AlarmClock
    Kind.Timer -> Lucide.Timer
    Kind.Navigate -> Lucide.Navigation
    Kind.Search -> Lucide.Search
    Kind.Play -> Lucide.Music
    Kind.Open -> Lucide.AppWindow
    Kind.Copy -> Lucide.Copy
    Kind.Torch -> Lucide.Flashlight
    Kind.Share -> Lucide.Share2
}

/** `1 h 30 min`, `10 min`, `45 s`. */
private fun length(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return listOfNotNull("$h h".takeIf { h > 0 }, "$m min".takeIf { m > 0 }, "$s s".takeIf { s > 0 && h == 0 }).joinToString(" ")
}

private fun short(text: String, n: Int = 28): String = if (text.length <= n) text else text.take(n - 1).trimEnd() + "…"

internal fun hostOf(url: String): String {
    val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':')
    return host.removePrefix("www.").ifEmpty { short(url, 24) }
}

/** What runs a tile's intent on this platform: the phone's apps on Android; the desktop has none of them. */
interface PhoneTileRunner {
    fun supports(kind: Kind): Boolean

    fun run(tile: PhoneActionTile)

    /** Whether a place opens in the maps app through `geo:` (Android) rather than on the web. */
    val mapsByGeo: Boolean
}

@Composable
internal expect fun rememberPhoneTileRunner(): PhoneTileRunner

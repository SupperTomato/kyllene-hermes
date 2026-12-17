package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bluetooth
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MonitorSmartphone
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Wear3DeviceSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** A pendant found while looking for one: its Bluetooth [address] and the [name] it gives, if any. */
data class Wear3PendantFound(val address: String, val name: String?)

/** Who wrote down the last thing said into the pendant. */
enum class Wear3TranscribedBy { Phone, Gateway }

/** How the pendant stands, for Settings and its notification. */
data class Wear3PendantView(
    val connected: Boolean = false,
    val battery: Int? = null,
    val recording: Boolean = false,
    val scanning: Boolean = false,
    val found: List<Wear3PendantFound> = emptyList(),
    /** What the last thing said was heard as. */
    val heard: String? = null,
    /** Its engine: the gateway's means the recording went to the gateway to be written down. */
    val transcribedBy: Wear3TranscribedBy? = null,
    val reply: String? = null,
    val error: String? = null,
) {
    companion object {
        /** No Opus decoder on this phone. */
        const val ERROR_NO_OPUS = "no_opus"
        /** No Bluetooth on this phone, or it's off. */
        const val ERROR_NO_BLUETOOTH = "no_bluetooth"
    }
}

/** The phone's pendant (androidApp), for Settings: absent on the desktop and in tests without the app's graph. */
interface Wear3PendantControl {
    val state: StateFlow<Wear3PendantView>

    /** Looks for pendants nearby, for a short while. */
    fun scan()

    fun stopScan()

    /** [found] is the pendant to use. */
    fun pick(found: Wear3PendantFound)

    /** Starts a recording from the phone, or sends the one going. */
    fun talk()
}

/**
 * Settings › Connected devices › Voice pendant (R3-36-1): off until it's turned on, which asks for Bluetooth then.
 * While it's on the phone keeps a Bluetooth link to the pendant picked; it looks for one only when asked here.
 */
@Composable
internal fun Wear3PendantSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val control = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Wear3PendantControl>() }.getOrNull() }
    // Only the phone has one; elsewhere the section isn't shown.
    if (control == null) return
    val permissions = rememberWear3Permissions()
    val device = settings.wear3Device
    fun set(change: (Wear3DeviceSettings) -> Wear3DeviceSettings) = onUpdate { it.copy(wear3Device = change(it.wear3Device)) }
    var refused by remember { mutableStateOf(false) }
    val view by control.state.collectAsState()

    Section(stringResource(Res.string.wear3_pendant_section)) {
        SwitchRow(
            title = stringResource(Res.string.wear3_pendant),
            detail = stringResource(Res.string.wear3_pendant_detail),
            checked = device.pendant,
            onCheckedChange = { on ->
                if (!on) {
                    control.stopScan()
                    set { it.copy(pendant = false) }
                } else {
                    permissions.ask(Wear3Permission.Bluetooth) { granted ->
                        refused = !granted
                        if (granted) set { it.copy(pendant = true) }
                    }
                }
            },
            icon = Lucide.Bluetooth,
        )
        if (refused) Wear3Note(stringResource(Res.string.wear3_pendant_refused))
        if (device.pendant) {
            Divider()
            val name = device.pendantName ?: device.pendantAddress
            InfoRow(
                stringResource(Res.string.wear3_pendant_picked),
                when {
                    name == null -> stringResource(Res.string.wear3_pendant_none)
                    view.recording -> stringResource(Res.string.wear3_pendant_state_listening, name)
                    view.connected && view.battery != null -> stringResource(Res.string.wear3_pendant_state_battery, name, view.battery ?: 0)
                    view.connected -> stringResource(Res.string.wear3_pendant_state_connected, name)
                    else -> stringResource(Res.string.wear3_pendant_state_searching, name)
                },
            )
            Divider()
            if (view.scanning) {
                Wear3Note(stringResource(Res.string.wear3_pendant_scanning))
            } else {
                ActionRow(stringResource(Res.string.wear3_pendant_find), Lucide.Search) { control.scan() }
            }
            for (found in view.found) {
                ActionRow(found.name ?: found.address, Lucide.Bluetooth) { control.pick(found) }
            }
            if (device.pendantAddress != null && view.connected) {
                Divider()
                ActionRow(stringResource(if (view.recording) Res.string.wear3_pendant_send else Res.string.wear3_pendant_talk), Lucide.Mic) { control.talk() }
            }
            Divider()
            SwitchRow(
                title = stringResource(Res.string.wear3_pendant_replies),
                detail = stringResource(Res.string.wear3_pendant_replies_detail),
                checked = device.pendantReplies,
                onCheckedChange = { on -> set { it.copy(pendantReplies = on) } },
                icon = Lucide.MonitorSmartphone,
            )
            view.heard?.let { heard ->
                Divider()
                val by = when (view.transcribedBy) {
                    Wear3TranscribedBy.Gateway -> stringResource(Res.string.wear3_pendant_heard_gateway)
                    Wear3TranscribedBy.Phone -> stringResource(Res.string.wear3_pendant_heard_phone)
                    null -> null
                }
                Wear3Note(listOfNotNull(stringResource(Res.string.wear3_pendant_heard, heard), by).joinToString("\n"))
            }
            when (view.error) {
                null -> Unit
                Wear3PendantView.ERROR_NO_OPUS -> Wear3Note(stringResource(Res.string.wear3_pendant_no_opus))
                Wear3PendantView.ERROR_NO_BLUETOOTH -> Wear3Note(stringResource(Res.string.wear3_pendant_no_bluetooth))
                else -> Wear3Note(view.error.orEmpty())
            }
        }
    }
}

/** A line of small print under a row. */
@Composable
internal fun Wear3Note(line: String) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(line, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    }
}
